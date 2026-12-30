package com.blagoslov333.money.capture

import com.blagoslov333.money.data.DuplicateResolution
import com.blagoslov333.money.data.IngestOutcome
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.parser.NraQrParser
import com.blagoslov333.money.parser.ParsedReceipt
import com.blagoslov333.money.parser.ReceiptParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

class CaptureCoordinator(
    private val repo: MoneyRepository,
    private val qrDecoder: QrDecoderAdapter,
    private val ocrEngine: OcrEngineAdapter,
    private val pdfTextAdapter: PdfTextAdapter,
    private val uriReader: UriReaderAdapter,
    private val onCancelOcrJob: ((Long) -> Unit)? = null,
) {
    private val activeOcrReceiptIds = ConcurrentHashMap.newKeySet<Long>()

    companion object {
        private val SUPPORTED_SHARE_MIMES = setOf(
            "application/pdf",
            "application/json",
            "text/json",
            "text/html",
            "text/csv",
            "text/comma-separated-values",
            "text/plain",
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
        )
    }

    /**
     * Hybrid paper receipt capture:
     * 1. Decodes NRA H-18 QR first (~1s) and immediately emits [CaptureProgress.QrLocked].
     * 2. Emits [CaptureProgress.BackgroundOcrRunning] and runs local quantized PaddleOCR.
     * 3. Reconciles via :receipt-parser + learned rules and persists atomically via :data-room.
     * 4. On any OCR/camera/decode failure with no usable data, falls back cleanly to 100% offline 3-tap manual entry.
     */
    fun capturePhoto(
        imageUri: String,
        accountId: String = "card_main",
        resolution: DuplicateResolution = DuplicateResolution.AUTO,
    ): Flow<CaptureProgress> = flow {
        val fileData = runCatching { uriReader.readUri(imageUri) }.getOrNull()
        if (fileData == null || fileData.bytes.isEmpty()) {
            emit(CaptureProgress.ManualFallbackRequired(imageUri, "Не успях да прочета снимката."))
            return@flow
        }

        val qrRaw = runCatching { qrDecoder.decodeQr(fileData.bytes) }.getOrNull()
        val qrParsed = NraQrParser.parse(qrRaw)
        if (qrParsed != null) {
            val fastTotalCents = NraQrParser.resolveTotalEurCents(qrParsed, emptyList())
            emit(
                CaptureProgress.QrLocked(
                    fiscalMemoryNo = qrParsed.fiscalMemoryNo,
                    receiptNo = qrParsed.receiptNo,
                    dateIso = qrParsed.date.toString(),
                    totalCents = fastTotalCents,
                    qrPayload = qrParsed.raw,
                )
            )
        }

        emit(CaptureProgress.BackgroundOcrRunning)

        val ocrRows = runCatching { ocrEngine.recognizeRows(fileData.bytes) }.getOrNull()
        if (ocrRows.isNullOrEmpty() && qrParsed == null) {
            emit(
                CaptureProgress.ManualFallbackRequired(
                    imageUri = imageUri,
                    reason = "Не успях да прочета бележката — въведи сумата за 5 сек.",
                )
            )
            return@flow
        }

        val learnedRules = runCatching { repo.getLearnedRulesMap() }.getOrDefault(emptyMap())
        val parsed: ParsedReceipt = if (!ocrRows.isNullOrEmpty()) {
            ReceiptParser.parseOcrRows(
                rows = ocrRows,
                qrPayload = qrParsed?.raw,
                sourceType = "photo_ocr",
                fileName = fileData.fileName.ifBlank { "receipt.jpg" },
                learnedRules = learnedRules,
            )
        } else {
            // QR succeeded even if photo text was blurry — still lock date & exact fiscal total cleanly
            ReceiptParser.parseOcrRows(
                rows = emptyList(),
                qrPayload = qrParsed!!.raw,
                sourceType = "photo_ocr",
                fileName = fileData.fileName.ifBlank { "receipt.jpg" },
                learnedRules = learnedRules,
            )
        }

        val outcome = repo.ingestReceipt(
            parsed = parsed,
            accountId = accountId,
            resolution = resolution,
            attachmentUri = imageUri,
            attachmentMimeType = fileData.mimeType,
            onCancelInFlightOcr = { id ->
                activeOcrReceiptIds.remove(id)
                onCancelOcrJob?.invoke(id)
            },
        )
        if (outcome is IngestOutcome.Created) {
            activeOcrReceiptIds.remove(outcome.receiptId)
        }
        emit(CaptureProgress.Completed(outcome))
    }

    /**
     * Android ACTION_SEND Share Sheet intake for Lidl Plus / Kaufland Card PDF/JSON/HTML/CSV or photo files.
     */
    suspend fun importSharedUri(
        uriString: String,
        mimeType: String,
        accountId: String = "card_main",
        resolution: DuplicateResolution = DuplicateResolution.AUTO,
    ): IngestOutcome {
        val normMime = mimeType.lowercase().substringBefore(';').trim()
        val ext = uriString.substringAfterLast('.', "").lowercase()
        val isSupportedByExt = ext in setOf("pdf", "json", "html", "htm", "csv", "txt", "jpg", "jpeg", "png", "webp")
        if (normMime !in SUPPORTED_SHARE_MIMES && !isSupportedByExt) {
            return IngestOutcome.UnsupportedShareInput("Неподдържан тип файл: $mimeType")
        }

        val fileData = runCatching { uriReader.readUri(uriString) }.getOrNull()
            ?: return IngestOutcome.UnreadableFallbackRequired(uriString)

        if (fileData.bytes.isEmpty()) {
            return IngestOutcome.UnreadableFallbackRequired(uriString)
        }

        val effectiveMime = fileData.mimeType.ifBlank { normMime }.lowercase()
        val effectiveName = fileData.fileName.ifBlank { "shared_receipt.$ext" }

        // Route shared receipt photos through hybrid QR + OCR capture
        if (effectiveMime.startsWith("image/")) {
            var finalOutcome: IngestOutcome = IngestOutcome.UnreadableFallbackRequired(uriString)
            capturePhoto(uriString, accountId, resolution).collect { progress ->
                when (progress) {
                    is CaptureProgress.Completed -> finalOutcome = progress.outcome
                    is CaptureProgress.ManualFallbackRequired ->
                        finalOutcome = IngestOutcome.UnreadableFallbackRequired(progress.imageUri)
                    else -> Unit
                }
            }
            return finalOutcome
        }

        val learnedRules = runCatching { repo.getLearnedRulesMap() }.getOrDefault(emptyMap())
        val parsed = runCatching {
            if (effectiveMime == "application/pdf" || effectiveName.endsWith(".pdf", ignoreCase = true)) {
                val lines = pdfTextAdapter.extractLines(fileData.bytes)
                if (lines.size >= 3) {
                    ReceiptParser.parseDigital(
                        bytes = lines.joinToString("\n").toByteArray(StandardCharsets.UTF_8),
                        mimeType = "text/plain",
                        fileName = effectiveName,
                        learnedRules = learnedRules,
                    )
                } else {
                    // Fallback when PDF has no extractable vector text
                    return IngestOutcome.UnreadableFallbackRequired(uriString)
                }
            } else {
                ReceiptParser.parseDigital(
                    bytes = fileData.bytes,
                    mimeType = effectiveMime,
                    fileName = effectiveName,
                    learnedRules = learnedRules,
                )
            }
        }.getOrElse {
            return IngestOutcome.UnreadableFallbackRequired(uriString)
        }

        return repo.ingestReceipt(
            parsed = parsed,
            accountId = accountId,
            resolution = resolution,
            attachmentUri = uriString,
            attachmentMimeType = effectiveMime,
            onCancelInFlightOcr = { id ->
                activeOcrReceiptIds.remove(id)
                onCancelOcrJob?.invoke(id)
            },
        )
    }

    /**
     * Gracefully rejects ACTION_SEND_MULTIPLE batches per PRD guardrail without crashing.
     */
    fun handleMultipleSharedUris(uris: List<String>): IngestOutcome =
        IngestOutcome.UnsupportedShareInput(
            "Споделяй по една бележка наведнъж (получени ${uris.size} файла)."
        )
}
