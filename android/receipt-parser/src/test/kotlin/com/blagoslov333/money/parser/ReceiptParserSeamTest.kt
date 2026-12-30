package com.blagoslov333.money.parser

import com.blagoslov333.money.domain.CanonicalTaxonomy
import com.blagoslov333.money.domain.Category
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import kotlin.math.abs

class ReceiptParserSeamTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun warmUpRegexSingletons() {
            // Ensure JVM static Pattern compilation completes once before per-receipt <50ms SLO checks
            ReceiptParser.parseOcrRows(listOf(RawOcrRow("ЛИДЛ", 1.0), RawOcrRow("ХЛЯБ 1.00 Б", 1.0)))
        }
    }

    @Test
    fun nraQrParserHandlesEur2026AndLegacyPre2026Bgn() {
        val qr2026 = NraQrParser.parse("50291482*0041928*2026-12-06*17:42:11*24.85")
        assertNotNull(qr2026)
        assertEquals("50291482", qr2026!!.fiscalMemoryNo)
        assertEquals("0041928", qr2026.receiptNo)
        assertEquals(LocalDate.of(2026, 12, 6), qr2026.date)
        assertEquals("17:42:11", qr2026.time)
        assertEquals(2485L, NraQrParser.resolveTotalEurCents(qr2026, listOf("ОБЩА СУМА EUR 24.85")))

        // Legacy pre-2026 BGN QR reconciles against BGN text marker -> 39.12 / 1.95583 = 2000 EUR cents
        val qr2025 = NraQrParser.parse("50291482*0011223*2025-11-10*14:05:00*39.12")
        assertNotNull(qr2025)
        assertEquals(2000L, NraQrParser.resolveTotalEurCents(qr2025!!, listOf("ОБЩА СУМА BGN 39.12")))

        assertNull(NraQrParser.parse("not-a-valid-qr"))
    }

    @Test
    fun missingOcrLineSynthesizesUnmatchedAdjustmentRowWithZeroConfidence() {
        val rows = listOf(
            RawOcrRow("ЛИДЛ БЪЛГАРИЯ ЕООД", 0.99),
            RawOcrRow("КИС.МЛ. ВЕРЕЯ 400Г 10.00 Б", 0.96),
            RawOcrRow("КР.СИР. ЕЛЕНА 10.00 Б", 0.95),
            RawOcrRow("ОБЩА СУМА EUR 24.85", 0.99),
        )
        val parsed = ReceiptParser.parseOcrRows(
            rows = rows,
            qrPayload = "50291482*0041928*2026-12-06*17:42:11*24.85",
        )
        assertEquals(2485L, parsed.totalCents)
        assertFalse("Raw items missed 4.85 EUR so sumReconciled must be false", parsed.sumReconciled)
        val synthetic = parsed.items.firstOrNull { it.isSyntheticAdjustment }
        assertNotNull("Expected synthetic 'Неразчетена разлика' row", synthetic)
        assertEquals("Неразчетена разлика", synthetic!!.rawName)
        assertEquals(485L, synthetic.lineTotalCents)
        assertEquals(0.0, synthetic.confidence, 0.0001)
        assertEquals(2485L, parsed.items.sumOf { it.lineTotalCents })
    }

    @Test
    fun digitalCsvAndHtmlFormatsParseCleanlyUnder50ms() {
        val csv = """
            merchant,date,item,qty,unit_price,total,currency
            Kaufland,2026-12-27,ПИЛ.ФИЛ. ОХЛ,1.0,7.20,7.20,EUR
            Kaufland,2026-12-27,KAUFLAND CARD ОТСТЪПКА,1.0,1.20,-1.20,EUR
        """.trimIndent()
        val t0 = System.nanoTime()
        val parsedCsv = ReceiptParser.parseDigital(
            bytes = csv.toByteArray(StandardCharsets.UTF_8),
            mimeType = "text/csv",
            fileName = "kaufland_items.csv",
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals("Kaufland", parsedCsv.merchantName)
        assertEquals(600L, parsedCsv.totalCents)
        assertEquals(2, parsedCsv.items.size)
        assertTrue(parsedCsv.items[1].isDiscount)
        assertEquals(-120L, parsedCsv.items[1].lineTotalCents)
        assertTrue("Digital CSV took ${elapsedMs}ms (>50ms)", elapsedMs <= 50.0)

        val html = """
            <div>
              <span id="l1" data-art-description="ХЛЯБ ДОБРУДЖА 650Г" data-art-quantity="1" data-unit-price="0.94" data-tax-type="Б">ХЛЯБ ДОБРУДЖА 650Г 0.94 Б</span>
              <span id="l2" data-art-description="КИС.МЛ. ВЕРЕЯ 400Г" data-art-quantity="2" data-unit-price="0.82" data-tax-type="Б">КИС.МЛ. ВЕРЕЯ 400Г 1.64 Б</span>
            </div>
        """.trimIndent()
        val parsedHtml = ReceiptParser.parseDigital(
            bytes = html.toByteArray(StandardCharsets.UTF_8),
            mimeType = "text/html",
            fileName = "lidl_plus.html",
        )
        assertEquals("Lidl", parsedHtml.merchantName)
        assertEquals(258L, parsedHtml.totalCents)
        assertEquals(2, parsedHtml.items.size)
        assertEquals(Category.BREAD_AND_BAKERY, parsedHtml.items[0].category)
        assertEquals(Category.DAIRY_AND_EGGS, parsedHtml.items[1].category)
    }

    private data class ExpectedItemFixture(
        val raw_name: String,
        val normalized_name: String,
        val qty: Double,
        val unit_price_eur: Double,
        val line_total_eur: Double,
        val vat_group: String,
        val category_group: String,
        val is_discount: Int,
    )

    private data class BenchmarkReceiptFixture(
        val id: Int,
        val source_type: String,
        val sample_cohort: String,
        val filename: String,
        val expected_merchant: String,
        val expected_date: String,
        val expected_currency: String,
        val expected_total_cents: Long,
        val expected_sum_reconciled: Boolean,
        val expected_qr_verified: Boolean,
        val qr_payload: String?,
        val raw_lines: List<String>,
        val raw_json: String?,
        val expected_items: List<ExpectedItemFixture>,
    )

    @Test
    fun benchmark12Receipts92ItemsMeetsPrdParityFloor() {
        val stream = javaClass.classLoader.getResourceAsStream("benchmark_12_receipts.json")
        assertNotNull("benchmark_12_receipts.json must exist in test resources", stream)
        val jsonText = stream!!.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        val listType = object : TypeToken<List<BenchmarkReceiptFixture>>() {}.type
        val fixtures: List<BenchmarkReceiptFixture> = Gson().fromJson(jsonText, listType)

        assertEquals(12, fixtures.size)
        val totalExpectedItems = fixtures.sumOf { it.expected_items.size }
        assertEquals(92, totalExpectedItems)

        var receiptsParsed = 0
        var sumsReconciled = 0
        var qrVerified = 0
        var matchedItemsAndPrices = 0
        var matchedCategories = 0

        for (fx in fixtures) {
            val t0 = System.nanoTime()
            val parsed = when (fx.source_type) {
                "lidl_plus_json" -> ReceiptParser.parseDigital(
                    bytes = fx.raw_json!!.toByteArray(StandardCharsets.UTF_8),
                    mimeType = "application/json",
                    fileName = fx.filename,
                )
                "lidl_plus_pdf", "kaufland_card_pdf" -> ReceiptParser.parseDigital(
                    bytes = fx.raw_lines.joinToString("\n").toByteArray(StandardCharsets.UTF_8),
                    mimeType = "text/plain",
                    fileName = fx.filename,
                )
                else -> ReceiptParser.parseOcrRows(
                    rows = fx.raw_lines.map { RawOcrRow(it, 0.95) },
                    qrPayload = fx.qr_payload,
                    sourceType = fx.source_type,
                    fileName = fx.filename,
                )
            }
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
            if (fx.source_type != "photo_ocr") {
                assertTrue("Digital ${fx.filename} took ${elapsedMs}ms (>50ms)", elapsedMs <= 50.0)
            }

            receiptsParsed++
            assertEquals("Merchant mismatch for ${fx.filename}", fx.expected_merchant, parsed.merchantName)
            assertEquals("Total mismatch for ${fx.filename}", fx.expected_total_cents, parsed.totalCents)
            if (parsed.sumReconciled) sumsReconciled++
            if (parsed.qrVerified) qrVerified++

            val actualNonSynthetic = parsed.items.filterNot { it.isSyntheticAdjustment }
            val used = BooleanArray(actualNonSynthetic.size)
            for (exp in fx.expected_items) {
                val expCents = Math.round(exp.line_total_eur * 100.0)
                val matchIdx = actualNonSynthetic.indices.firstOrNull { idx ->
                    !used[idx] && abs(actualNonSynthetic[idx].lineTotalCents - expCents) <= 2L
                }
                if (matchIdx != null) {
                    used[matchIdx] = true
                    matchedItemsAndPrices++
                    val expectedCat = CanonicalTaxonomy.fromLabelBg(exp.category_group)
                    if (actualNonSynthetic[matchIdx].category == expectedCat) {
                        matchedCategories++
                    }
                }
            }
        }

        println(
            "PARITY_RESULT: receipts=$receiptsParsed/12 items=$matchedItemsAndPrices/92 " +
                "categories=$matchedCategories/92 sums_reconciled=$sumsReconciled/12 qr_verified=$qrVerified/7"
        )

        // PRD hard regression floors: 12/12 receipts, >= 90/92 items, >= 88/92 categories, 12/12 sums, 7/7 QR
        assertEquals(12, receiptsParsed)
        assertEquals(12, sumsReconciled)
        assertEquals(7, qrVerified)
        assertTrue("Expected >= 90/92 items matched, got $matchedItemsAndPrices/92", matchedItemsAndPrices >= 90)
        assertTrue("Expected >= 88/92 categories matched, got $matchedCategories/92", matchedCategories >= 88)
    }
}
