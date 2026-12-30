package com.blagoslov333.money.domain

import java.time.LocalDate
import java.util.regex.Pattern
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class PriceHistoryItem(
    val rawName: String,
    val normalizedName: String,
    val qty: Double,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val store: String,
    val date: LocalDate,
    val isRefundOrDiscount: Boolean,
)

data class PriceRadarEntry(
    val normalizedKey: String,
    val displayName: String,
    val unitLabel: String,
    val medianUnitPriceCents: Long,
    val lastUnitPriceCents: Long,
    val purchaseCount: Int,
    val deltaPct: Int?,
    val stores: List<String>,
    val lastDate: LocalDate,
)

object PriceRadarQuery {

    private val MULTIPACK_RE = Pattern.compile(
        "(\\d+)\\s*[xх×]\\s*(\\d+(?:[.,]\\d+)?)\\s*(кг|kg|г|g|л|l|мл|ml)(?![\\p{L}])",
        Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.UNICODE_CHARACTER_CLASS,
    )

    private val SINGLE_PACK_RE = Pattern.compile(
        "(\\d+(?:[.,]\\d+)?)\\s*(кг|kg|г|g|л|l|мл|ml)(?![\\p{L}])",
        Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or Pattern.UNICODE_CHARACTER_CLASS,
    )

    private data class NormalizedPrice(
        val unitLabel: String,
        val normalizedUnitPriceCents: Long,
    )

    private fun normalizeUnitPrice(item: PriceHistoryItem): NormalizedPrice {
        val text = "${item.normalizedName} ${item.rawName}".lowercase()
        val multi = MULTIPACK_RE.matcher(text)
        if (multi.find()) {
            val count = multi.group(1).toDoubleOrNull() ?: 1.0
            val amount = multi.group(2).replace(',', '.').toDoubleOrNull() ?: 0.0
            val unit = multi.group(3).lowercase()
            val totalSize = count * amount
            if (totalSize > 0.0) {
                return scalePack(item.unitPriceCents, totalSize, unit)
            }
        }
        val single = SINGLE_PACK_RE.matcher(text)
        if (single.find()) {
            val amount = single.group(1).replace(',', '.').toDoubleOrNull() ?: 0.0
            val unit = single.group(2).lowercase()
            if (amount > 0.0) {
                return scalePack(item.unitPriceCents, amount, unit)
            }
        }
        return NormalizedPrice("€/бр", item.unitPriceCents)
    }

    private fun scalePack(unitPriceCents: Long, amount: Double, unit: String): NormalizedPrice =
        when (unit) {
            "г", "g" -> NormalizedPrice("€/кг", ((unitPriceCents * 1000.0) / amount).roundToLong())
            "кг", "kg" -> NormalizedPrice("€/кг", (unitPriceCents / amount).roundToLong())
            "мл", "ml" -> NormalizedPrice("€/л", ((unitPriceCents * 1000.0) / amount).roundToLong())
            "л", "l" -> NormalizedPrice("€/л", (unitPriceCents / amount).roundToLong())
            else -> NormalizedPrice("€/бр", unitPriceCents)
        }

    fun lookup(
        query: String,
        items: List<PriceHistoryItem>,
        limit: Int = 40,
    ): List<PriceRadarEntry> {
        val q = CategoryClassifier.toCyrillicCanonical(query).lowercase().trim()

        // Fast-path SIMD String.indexOf filter before grouping so 5,000+ rows scan in <5ms even on cold JVM
        val groups = LinkedHashMap<String, MutableList<PriceHistoryItem>>()
        val hasQuery = q.isNotEmpty()
        val qUpper = if (hasQuery) q.uppercase() else ""
        for (item in items) {
            if (item.isRefundOrDiscount || item.lineTotalCents <= 0L || item.unitPriceCents <= 0L) {
                continue
            }
            if (item.normalizedName.length < 2) continue
            if (hasQuery) {
                val matched = item.normalizedName.indexOf(q) >= 0 ||
                    item.rawName.indexOf(qUpper) >= 0 ||
                    item.rawName.indexOf(q) >= 0
                if (!matched) continue
            }
            val normKey = item.normalizedName.lowercase().trim()
            if (normKey.length < 2) continue
            groups.getOrPut(normKey) { ArrayList() }.add(item)
        }

        val results = ArrayList<PriceRadarEntry>(groups.size)
        for ((key, list) in groups) {
            // Sort newest-first so first() is the latest purchase
            list.sortWith(compareByDescending<PriceHistoryItem> { it.date })
            val latest = list.first()
            val normalizedList = list.map { normalizeUnitPrice(it) }
            val unitLabel = normalizedList.first().unitLabel
            val pricesSorted = normalizedList.map { it.normalizedUnitPriceCents }.sorted()
            val n = pricesSorted.size
            val medianCents = if (n % 2 == 1) {
                pricesSorted[n / 2]
            } else {
                ((pricesSorted[n / 2 - 1] + pricesSorted[n / 2]) / 2.0).roundToLong()
            }
            val lastCents = normalizedList.first().normalizedUnitPriceCents
            val deltaPct = if (n >= 2 && medianCents > 0L) {
                (((lastCents - medianCents) * 100.0) / medianCents.toDouble()).roundToInt()
            } else {
                null
            }
            val stores = list.map { it.store }.filter { it.isNotBlank() }.distinct().sorted()
            results.add(
                PriceRadarEntry(
                    normalizedKey = key,
                    displayName = latest.rawName,
                    unitLabel = unitLabel,
                    medianUnitPriceCents = medianCents,
                    lastUnitPriceCents = lastCents,
                    purchaseCount = n,
                    deltaPct = deltaPct,
                    stores = stores,
                    lastDate = latest.date,
                )
            )
        }

        results.sortWith(compareByDescending<PriceRadarEntry> { it.purchaseCount }.thenByDescending { it.lastDate }.thenBy { it.normalizedKey })
        return if (results.size > limit) results.subList(0, limit) else results
    }
}
