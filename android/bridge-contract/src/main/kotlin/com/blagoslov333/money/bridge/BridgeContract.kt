package com.blagoslov333.money.bridge

import com.blagoslov333.money.domain.CanonicalTaxonomy
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.PriceHistoryItem
import com.blagoslov333.money.domain.PriceRadarQuery
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth

object BridgeConstants {
    const val SCHEMA_VERSION: String = "blagoslov333.bridge.v1"
    const val INTEGRATION_STATUS: String = "designed_not_merged"
    const val EUR_TO_BGN: Double = 1.95583
    const val PRODUCER: String = "blagoslov333-money (android offline)"
    const val INTENDED_CONSUMER: String =
        "General Deals offers tracker (separate repo blagoslov333-cloud/general-deals, port 8788)"
    const val SCORING_FORMULA: String =
        "(personal_baseline_savings_pct * 0.45 + promo_discount_pct * 0.15) * budget_pressure_multiplier * restock_urgency * store_affinity"

    val OFFERS_CATEGORY_GROUPS: List<String> =
        CanonicalTaxonomy.OFFERS_CATEGORY_GROUPS.map { it.labelBg }
}

data class BudgetSummaryBridge(
    @SerializedName("total_limit_eur") val totalLimitEur: Double,
    @SerializedName("total_spent_eur") val totalSpentEur: Double,
    @SerializedName("total_remaining_eur") val totalRemainingEur: Double,
    @SerializedName("overall_burn_pct") val overallBurnPct: Double,
    @SerializedName("loyalty_discounts_realised_eur") val loyaltyDiscountsRealisedEur: Double,
)

data class CategoryBudgetBridge(
    @SerializedName("category_group") val categoryGroup: String,
    @SerializedName("limit_eur") val limitEur: Double,
    @SerializedName("spent_eur") val spentEur: Double,
    @SerializedName("remaining_eur") val remainingEur: Double,
    @SerializedName("burn_rate_pct") val burnRatePct: Double,
    @SerializedName("status") val status: String,
    @SerializedName("budget_pressure_multiplier") val budgetPressureMultiplier: Double,
)

data class PreferredShopBridge(
    @SerializedName("shop_slug") val shopSlug: String,
    @SerializedName("shop_name") val shopName: String,
    @SerializedName("items_bought") val itemsBought: Int,
    @SerializedName("spent_eur") val spentEur: Double,
)

data class OfferRankingDirectives(
    @SerializedName("priority_savings_categories") val prioritySavingsCategories: List<String>,
    @SerializedName("suppress_impulse_categories") val suppressImpulseCategories: List<String>,
    @SerializedName("loyalty_cards_held") val loyaltyCardsHeld: List<String>,
    @SerializedName("preferred_shops") val preferredShops: List<PreferredShopBridge>,
    @SerializedName("scoring_formula") val scoringFormula: String,
)

data class PersonalItemBaseline(
    @SerializedName("normalized_name") val normalizedName: String,
    @SerializedName("display_name") val displayName: String,
    @SerializedName("unit_label") val unitLabel: String,
    @SerializedName("median_unit_price_eur") val medianUnitPriceEur: Double,
    @SerializedName("last_unit_price_eur") val lastUnitPriceEur: Double,
    @SerializedName("purchase_count") val purchaseCount: Int,
    @SerializedName("last_bought_date") val lastBoughtDate: String,
    @SerializedName("stores_seen") val storesSeen: List<String>,
)

data class RealisedSavingsContract(
    @SerializedName("description") val description: String,
    @SerializedName("current_loyalty_receipt_savings_eur") val currentLoyaltyReceiptSavingsEur: Double,
)

data class BridgeV1Context(
    @SerializedName("schema_version") val schemaVersion: String,
    @SerializedName("integration_status") val integrationStatus: String,
    @SerializedName("producer") val producer: String,
    @SerializedName("intended_consumer") val intendedConsumer: String,
    @SerializedName("generated_at") val generatedAt: String,
    @SerializedName("month") val month: String,
    @SerializedName("currency") val currency: String,
    @SerializedName("eur_to_bgn") val eurToBgn: Double,
    @SerializedName("city") val city: String,
    @SerializedName("budget_summary") val budgetSummary: BudgetSummaryBridge,
    @SerializedName("category_budgets") val categoryBudgets: List<CategoryBudgetBridge>,
    @SerializedName("offer_ranking_directives") val offerRankingDirectives: OfferRankingDirectives,
    @SerializedName("personal_item_baselines") val personalItemBaselines: List<PersonalItemBaseline>,
    @SerializedName("realised_savings_contract") val realisedSavingsContract: RealisedSavingsContract,
)

interface BudgetBridgeProvider {
    fun exportBudgetContext(yearMonth: YearMonth): BridgeV1Context
}

class InMemoryBudgetBridgeProvider(
    private val categoryLimitsCents: Map<Category, Long> = emptyMap(),
    private val categorySpentCents: Map<Category, Long> = emptyMap(),
    private val loyaltyDiscountsRealisedCents: Long = 0L,
    private val priceHistory: List<PriceHistoryItem> = emptyList(),
    private val generatedAtIso: String = "2026-12-30T00:00:00",
    private val city: String = "Варна",
) : BudgetBridgeProvider {

    private fun centsToEur(cents: Long): Double =
        BigDecimal.valueOf(cents, 2).toDouble()

    private fun round1(value: Double): Double =
        BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()

    private fun computeBurnPct(spentCents: Long, limitCents: Long): Double =
        when {
            limitCents > 0L -> round1((spentCents.toDouble() / limitCents.toDouble()) * 100.0)
            spentCents > 0L -> 100.0
            else -> 0.0
        }

    private fun pressureTier(burnPct: Double): Pair<String, Double> =
        when {
            burnPct >= 100.0 -> "over_budget" to 1.85
            burnPct >= 75.0 -> "tight" to 1.45
            burnPct >= 40.0 -> "on_track" to 1.10
            else -> "comfortable" to 0.85
        }

    override fun exportBudgetContext(yearMonth: YearMonth): BridgeV1Context {
        val allLimitsCents = CanonicalTaxonomy.ALL_CATEGORIES.sumOf { cat ->
            categoryLimitsCents[cat] ?: cat.defaultMonthlyBudgetCents
        }
        val allSpentCents = CanonicalTaxonomy.ALL_CATEGORIES.sumOf { cat ->
            categorySpentCents[cat] ?: 0L
        }
        val allRemainingCents = allLimitsCents - allSpentCents

        val retailCategories = CanonicalTaxonomy.OFFERS_CATEGORY_GROUPS.map { cat ->
            val limitCents = categoryLimitsCents[cat] ?: cat.defaultMonthlyBudgetCents
            val spentCents = categorySpentCents[cat] ?: 0L
            val remainingCents = limitCents - spentCents
            val burnPct = computeBurnPct(spentCents, limitCents)
            val (status, multiplier) = pressureTier(burnPct)
            CategoryBudgetBridge(
                categoryGroup = cat.labelBg,
                limitEur = centsToEur(limitCents),
                spentEur = centsToEur(spentCents),
                remainingEur = centsToEur(remainingCents),
                burnRatePct = burnPct,
                status = status,
                budgetPressureMultiplier = multiplier,
            )
        }

        val prioritySave = retailCategories
            .filter { it.burnRatePct >= 60.0 }
            .map { it.categoryGroup }
            .ifEmpty {
                retailCategories
                    .filter { it.spentEur > 0.0 }
                    .sortedByDescending { it.spentEur }
                    .take(4)
                    .map { it.categoryGroup }
            }

        val suppressImpulse = retailCategories
            .filter {
                (it.categoryGroup == Category.ELECTRONICS_APPLIANCES.labelBg ||
                    it.categoryGroup == Category.SWEETS_SNACKS.labelBg) &&
                    it.burnRatePct >= 85.0
            }
            .map { it.categoryGroup }

        val loyaltyCards = sortedSetOf<String>()
        val shopMap = LinkedHashMap<String, Pair<Int, Long>>()
        for (item in priceHistory) {
            val combined = "${item.rawName} ${item.normalizedName} ${item.store}".lowercase()
            if (combined.contains("lidl plus") || combined.contains("lidl_plus")) {
                loyaltyCards.add("lidl_plus")
            }
            if (combined.contains("kaufland card") || combined.contains("kaufland_card") || combined.contains("k-card")) {
                loyaltyCards.add("kaufland_card")
            }
            if (combined.contains("billa card") || combined.contains("billa_card")) {
                loyaltyCards.add("billa_card")
            }
            if (!item.isRefundOrDiscount && item.store.isNotBlank() && item.lineTotalCents > 0L) {
                val prev = shopMap[item.store] ?: (0 to 0L)
                shopMap[item.store] = (prev.first + 1) to (prev.second + item.lineTotalCents)
            }
        }

        val preferredShops = shopMap.entries
            .sortedByDescending { it.value.second }
            .map { (name, stats) ->
                PreferredShopBridge(
                    shopSlug = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "other" },
                    shopName = name,
                    itemsBought = stats.first,
                    spentEur = centsToEur(stats.second),
                )
            }

        val baselines = PriceRadarQuery.lookup("", priceHistory, limit = 40).map { entry ->
            PersonalItemBaseline(
                normalizedName = entry.normalizedKey,
                displayName = entry.displayName,
                unitLabel = entry.unitLabel,
                medianUnitPriceEur = centsToEur(entry.medianUnitPriceCents),
                lastUnitPriceEur = centsToEur(entry.lastUnitPriceCents),
                purchaseCount = entry.purchaseCount,
                lastBoughtDate = entry.lastDate.toString(),
                storesSeen = entry.stores,
            )
        }

        return BridgeV1Context(
            schemaVersion = BridgeConstants.SCHEMA_VERSION,
            integrationStatus = BridgeConstants.INTEGRATION_STATUS,
            producer = BridgeConstants.PRODUCER,
            intendedConsumer = BridgeConstants.INTENDED_CONSUMER,
            generatedAt = generatedAtIso,
            month = yearMonth.toString(),
            currency = "EUR",
            eurToBgn = BridgeConstants.EUR_TO_BGN,
            city = city,
            budgetSummary = BudgetSummaryBridge(
                totalLimitEur = centsToEur(allLimitsCents),
                totalSpentEur = centsToEur(allSpentCents),
                totalRemainingEur = centsToEur(allRemainingCents),
                overallBurnPct = computeBurnPct(allSpentCents, allLimitsCents),
                loyaltyDiscountsRealisedEur = centsToEur(loyaltyDiscountsRealisedCents),
            ),
            categoryBudgets = retailCategories,
            offerRankingDirectives = OfferRankingDirectives(
                prioritySavingsCategories = prioritySave,
                suppressImpulseCategories = suppressImpulse,
                loyaltyCardsHeld = loyaltyCards.toList(),
                preferredShops = preferredShops,
                scoringFormula = BridgeConstants.SCORING_FORMULA,
            ),
            personalItemBaselines = baselines,
            realisedSavingsContract = RealisedSavingsContract(
                description = "When merged, newly scanned receipt items match active offers on receipt_date + personal 90-day median unit price to log verified realised_savings_eur.",
                currentLoyaltyReceiptSavingsEur = centsToEur(loyaltyDiscountsRealisedCents),
            ),
        )
    }
}

object BridgeV1Serializer {
    private val gson: Gson = GsonBuilder()
        .disableHtmlEscaping()
        .create()

    fun toJson(context: BridgeV1Context): String = gson.toJson(context)
}
