package com.blagoslov333.money.capture

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.blagoslov333.money.data.IngestOutcome
import com.blagoslov333.money.data.MoneyDatabase
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.parser.RawOcrRow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptureCoordinatorSeamTest {

    private lateinit var db: MoneyDatabase
    private lateinit var repo: MoneyRepository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, MoneyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MoneyRepository(db, clockDate = { LocalDate.of(2026, 12, 25) })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun capturePhotoLocksNraQrFirstThenCompletesBackgroundOcrWithLowConfReviewFlag() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)

        val fakeQr = QrDecoderAdapter { "50291482*0041928*2026-12-06*17:42:11*24.85" }
        val fakeOcr = OcrEngineAdapter {
            listOf(
                RawOcrRow("ЛИДЛ БЪЛГАРИЯ ЕООД", 0.99),
                RawOcrRow("КИС.МЛ. ВЕРЕЯ 400Г 0.82 Б", 0.95),
                RawOcrRow("НЕЯСЕН КОД XYZ 24.03 Б", 0.55),
                RawOcrRow("ОБЩА СУМА EUR 24.85", 0.99),
            )
        }
        val fakePdf = PdfTextAdapter { emptyList() }
        val fakeUri = UriReaderAdapter {
            ReadUriResult(byteArrayOf(1, 2, 3), "image/jpeg", "photo.jpg")
        }

        val coordinator = CaptureCoordinator(repo, fakeQr, fakeOcr, fakePdf, fakeUri)
        val events = coordinator.capturePhoto("content://photos/1", "card_main").toList()

        assertTrue("Expected QrLocked first, got $events", events.first() is CaptureProgress.QrLocked)
        assertEquals(2485L, (events.first() as CaptureProgress.QrLocked).totalCents)
        assertTrue(events.any { it is CaptureProgress.BackgroundOcrRunning })
        val completed = events.last() as CaptureProgress.Completed
        assertTrue(completed.outcome is IngestOutcome.Created)

        val receiptId = (completed.outcome as IngestOutcome.Created).receiptId
        val items = repo.getReceiptItems(receiptId)
        assertTrue("Expected low-confidence item (<0.75) flagged for review", items.any { it.confidence < 0.75 })
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
    }

    @Test
    fun sharePdfUpgradesPriorQrPhotoAndCancelsPendingOcrUnder1Second() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)
        val qrString = "50291482*0041928*2026-12-06*17:42:11*24.85"

        val fakeQr = QrDecoderAdapter { qrString }
        val fakeOcr = OcrEngineAdapter {
            listOf(
                RawOcrRow("ЛИДЛ БЪЛГАРИЯ ЕООД", 0.99),
                RawOcrRow("КИС.МЛ. ВЕРЕЯ 400Г 24.85 Б", 0.95),
                RawOcrRow("ОБЩА СУМА EUR 24.85", 0.99),
            )
        }
        val lidlPdfText = listOf(
            "LIDL БЪЛГАРИЯ ЕООД",
            "КИС.МЛ. ВЕРЕЯ 3.6% 400Г 24.85 Б",
            "ОБЩА СУМА EUR 24.85 EUR",
            "06-12-2026 17:42:11 ФИСКАЛЕН БОН",
        )
        val fakePdf = PdfTextAdapter { lidlPdfText }
        val fakeUri = UriReaderAdapter { uri ->
            if (uri.endsWith(".pdf")) {
                ReadUriResult("%PDF-1.4 fake".toByteArray(StandardCharsets.UTF_8), "application/pdf", "lidl_plus_varna_ereceipt.pdf")
            } else {
                ReadUriResult(byteArrayOf(1, 2, 3), "image/jpeg", "lidl_photo.jpg")
            }
        }

        val cancelledIds = mutableListOf<Long>()
        val coordinator = CaptureCoordinator(
            repo = repo,
            qrDecoder = fakeQr,
            ocrEngine = fakeOcr,
            pdfTextAdapter = fakePdf,
            uriReader = fakeUri,
            onCancelOcrJob = { cancelledIds.add(it) },
        )

        // 1. Capture photo first
        val photoEvents = coordinator.capturePhoto("content://photos/lidl.jpg", "card_main").toList()
        val createdId = ((photoEvents.last() as CaptureProgress.Completed).outcome as IngestOutcome.Created).receiptId

        // 2. Share Lidl Plus PDF -> upgrades prior photo in < 1s, cancels OCR job, 0 extra debit!
        val t0 = System.nanoTime()
        val pdfOutcome = coordinator.importSharedUri(
            uriString = "content://downloads/lidl_plus_varna_ereceipt.pdf",
            mimeType = "application/pdf",
            accountId = "card_main",
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("Digital PDF share took ${elapsedMs}ms (>1000ms)", elapsedMs <= 1000.0)
        assertTrue("Expected UpgradedFromPhoto, got $pdfOutcome", pdfOutcome is IngestOutcome.UpgradedFromPhoto)
        assertEquals(createdId, (pdfOutcome as IngestOutcome.UpgradedFromPhoto).receiptId)
        assertEquals(0L, pdfOutcome.deltaCents)
        assertTrue(cancelledIds.contains(createdId))
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
    }

    @Test
    fun ocrFailureWithoutQrEmitsManualFallbackAndUnsupportedMimeRejectedGracefully() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)

        val brokenCoordinator = CaptureCoordinator(
            repo = repo,
            qrDecoder = QrDecoderAdapter { null },
            ocrEngine = OcrEngineAdapter { throw IllegalStateException("ONNX runtime OOM") },
            pdfTextAdapter = PdfTextAdapter { emptyList() },
            uriReader = UriReaderAdapter { ReadUriResult(byteArrayOf(9, 9), "image/jpeg", "blurry.jpg") },
        )

        val events = brokenCoordinator.capturePhoto("content://photos/blurry.jpg", "card_main").toList()
        assertTrue("Expected ManualFallbackRequired, got $events", events.last() is CaptureProgress.ManualFallbackRequired)
        assertEquals("content://photos/blurry.jpg", (events.last() as CaptureProgress.ManualFallbackRequired).imageUri)

        // Unsupported MIME type rejected gracefully
        val badMime = brokenCoordinator.importSharedUri("content://videos/clip.mp4", "video/mp4", "card_main")
        assertTrue(badMime is IngestOutcome.UnsupportedShareInput)

        // ACTION_SEND_MULTIPLE rejected gracefully
        val multi = brokenCoordinator.handleMultipleSharedUris(listOf("content://a.pdf", "content://b.pdf"))
        assertTrue(multi is IngestOutcome.UnsupportedShareInput)
    }
}
