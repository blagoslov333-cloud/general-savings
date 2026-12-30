package com.blagoslov333.money.parser

import com.blagoslov333.money.domain.CurrencyConverter
import java.math.BigDecimal
import java.time.LocalDate
import java.util.regex.Pattern
import kotlin.math.abs

data class NraQrData(
    val raw: String,
    val fiscalMemoryNo: String,
    val receiptNo: String,
    val date: LocalDate,
    val time: String,
    val totalAmountRaw: BigDecimal,
    val defaultCurrency: String,
)

object NraQrParser {
    private val NRA_QR_RE = Pattern.compile(
        "^\\s*([A-Z0-9]{6,12})\\*([0-9]{4,12})\\*(\\d{4}-\\d{2}-\\d{2})\\*(\\d{2}:\\d{2}:\\d{2})\\*(\\d+[.,]\\d{2})\\s*$"
    )
    private val EURO_ADOPTION_DATE: LocalDate = LocalDate.of(2026, 1, 1)
    private val MONEY_NUM_RE = Pattern.compile("\\d{1,5}[.,]\\d{2}")

    fun parse(raw: String?): NraQrData? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val m = NRA_QR_RE.matcher(trimmed)
        if (!m.matches()) return null
        val fm = m.group(1)
        val receiptNo = m.group(2)
        val dateStr = m.group(3)
        val timeStr = m.group(4)
        val amtStr = m.group(5).replace(',', '.')
        val parsedDate = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return null
        val parsedAmt = runCatching { BigDecimal(amtStr) }.getOrNull() ?: return null
        val defaultCurrency = if (!parsedDate.isBefore(EURO_ADOPTION_DATE)) "EUR" else "BGN"
        return NraQrData(
            raw = trimmed,
            fiscalMemoryNo = fm,
            receiptNo = receiptNo,
            date = parsedDate,
            time = timeStr,
            totalAmountRaw = parsedAmt,
            defaultCurrency = defaultCurrency,
        )
    }

    /**
     * Resolve QR numeric total into canonical EUR integer cents.
     * Reconciles against OCR/PDF text currency markers within +/-0.02 when present,
     * falling back to EUR for dates >= 2026-01-01 and BGN for pre-2026 legacy receipts.
     */
    fun resolveTotalEurCents(qr: NraQrData, receiptLines: List<String>): Long {
        val qrVal = qr.totalAmountRaw.toDouble()
        var matchedEur = false
        var matchedBgn = false

        for (line in receiptLines) {
            val low = line.lowercase()
            val hasEurMarker = low.contains("eur") || low.contains("€") || low.contains("евро")
            val hasBgnMarker = low.contains("bgn") || low.contains("лв") || low.contains("лева")
            if (!hasEurMarker && !hasBgnMarker) continue

            val nm = MONEY_NUM_RE.matcher(line)
            while (nm.find()) {
                val num = nm.group().replace(',', '.').toDoubleOrNull() ?: continue
                if (abs(num - qrVal) <= 0.02) {
                    if (hasEurMarker && !hasBgnMarker) matchedEur = true
                    if (hasBgnMarker && !hasEurMarker) matchedBgn = true
                }
            }
        }

        val resolvedCurrency = when {
            matchedEur && !matchedBgn -> "EUR"
            matchedBgn && !matchedEur -> "BGN"
            else -> qr.defaultCurrency
        }

        return if (resolvedCurrency == "BGN") {
            CurrencyConverter.bgnToEurCents(qr.totalAmountRaw)
        } else {
            CurrencyConverter.eurDecimalToCents(qr.totalAmountRaw)
        }
    }
}
