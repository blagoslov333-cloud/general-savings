package com.blagoslov333.money.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class CoreDomainSeamTest {

    @Test
    fun currencyConverterMatchesStatutoryRateExactly() {
        assertEquals(1000L, CurrencyConverter.bgnToEurCents(BigDecimal("19.56")))
        assertEquals(2000L, CurrencyConverter.bgnToEurCents(BigDecimal("39.12")))
        assertEquals(1271L, CurrencyConverter.bgnToEurCents(BigDecimal("24.85")))
        assertEquals(0L, CurrencyConverter.bgnToEurCents(BigDecimal.ZERO))
    }

    @Test
    fun canonicalTaxonomyPreserves18Categories4SuperGroupsAnd14BridgeCategories() {
        assertEquals(18, CanonicalTaxonomy.ALL_CATEGORIES.size)
        assertEquals(14, CanonicalTaxonomy.OFFERS_CATEGORY_GROUPS.size)
        assertEquals(4, SuperGroup.entries.size)

        val rollupCounts = SuperGroup.entries.associateWith { sg ->
            CanonicalTaxonomy.categoriesIn(sg).size
        }
        assertEquals(8, rollupCounts[SuperGroup.FOOD_AND_HOME])
        assertEquals(6, rollupCounts[SuperGroup.PERSONAL_HEALTH_HOME])
        assertEquals(3, rollupCounts[SuperGroup.BILLS_AND_TRANSIT])
        assertEquals(1, rollupCounts[SuperGroup.DINING_AND_LEISURE])
        assertEquals(18, rollupCounts.values.sum())
    }

    @Test
    fun safeToSpendExcludesReserveSubtractsCreditObligationsAndGoals() {
        val snapshot = LedgerSnapshot(
            accounts = listOf(
                Account("card_main", "Основна карта", AccountKind.OPERATIONAL, 145_000L),
                Account("cash", "В брой", AccountKind.OPERATIONAL, 18_000L),
                Account("cc_1", "Кредитна карта", AccountKind.CREDIT_CARD, 8_500L),
                Account("reserve", "Резервен буфер", AccountKind.RESERVE, 250_000L),
            ),
            obligations = listOf(
                ScheduledObligation(1L, "Вода", Category.BILLS_AND_RENT, 1_950L, dueDay = 20, accountId = "card_main", settledMonth = null),
                ScheduledObligation(2L, "Наем", Category.BILLS_AND_RENT, 13_710L, dueDay = 31, accountId = "card_main", settledMonth = null),
                ScheduledObligation(3L, "Ток", Category.BILLS_AND_RENT, 7_800L, dueDay = 15, accountId = "card_main", settledMonth = YearMonth.of(2026, 12)),
            ),
            goals = listOf(
                SavingsGoal(1L, "Застраховка", allocatedCents = 18_000L, targetCents = 40_000L),
                SavingsGoal(2L, "Почивка", allocatedCents = 12_000L, targetCents = 80_000L),
            ),
        )

        val summary = SafeToSpendCalculator.compute(
            snapshot = snapshot,
            yearMonth = YearMonth.of(2026, 12),
            today = LocalDate.of(2026, 12, 22),
        )

        // 145000 + 18000 - 8500 - (1950 + 13710) - (18000 + 12000) = 108840 cents
        assertEquals(163_000L, summary.operationalTotalCents)
        assertEquals(8_500L, summary.creditCardUnpaidCents)
        assertEquals(250_000L, summary.reserveTotalCents)
        assertEquals(15_660L, summary.unpaidObligationsCents)
        assertEquals(30_000L, summary.goalsAllocatedCents)
        assertEquals(108_840L, summary.safeToSpendCents)
        assertEquals(0L, summary.deficitCents)
        // Dec 22..31 inclusive = 10 days -> 108840 / 10 = 10884 cents/day
        assertEquals(10, summary.remainingDaysInclusive)
        assertEquals(10_884L, summary.dailyPaceCents)
    }

    @Test
    fun creditCardRepaymentAndManualObligationSettlementPreserveSafeToSpend() {
        val base = LedgerSnapshot(
            accounts = listOf(
                Account("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L),
                Account("cc_1", "Кредитна", AccountKind.CREDIT_CARD, 8_500L),
                Account("reserve", "Буфер", AccountKind.RESERVE, 250_000L),
            ),
            obligations = listOf(
                ScheduledObligation(1L, "Вода", Category.BILLS_AND_RENT, 1_950L, dueDay = 20, accountId = "card_main", settledMonth = null),
            ),
            goals = listOf(SavingsGoal(1L, "Цел", allocatedCents = 10_000L, targetCents = 50_000L)),
        )
        val ym = YearMonth.of(2026, 12)
        val today = LocalDate.of(2026, 12, 20)
        val before = SafeToSpendCalculator.compute(base, ym, today)
        assertEquals(79_550L, before.safeToSpendCents)

        // 1. Repay credit card 8500 from operational -> net Safe-to-Spend change = 0
        val afterCcRepay = LedgerTransitions.applyTransfer(
            base,
            AccountTransfer("card_main", "cc_1", 8_500L, today),
        )
        val ccSummary = SafeToSpendCalculator.compute(afterCcRepay, ym, today)
        assertEquals(91_500L, ccSummary.operationalTotalCents)
        assertEquals(0L, ccSummary.creditCardUnpaidCents)
        assertEquals(before.safeToSpendCents, ccSummary.safeToSpendCents)

        // 2. Manual "Отбележи платено" on obligation 1950 -> Operational -1950 & Unpaid -1950 -> net delta = 0
        val afterManualSettle = LedgerTransitions.settleObligationManually(afterCcRepay, 1L, ym)
        val settledSummary = SafeToSpendCalculator.compute(afterManualSettle, ym, today)
        assertEquals(89_550L, settledSummary.operationalTotalCents)
        assertEquals(0L, settledSummary.unpaidObligationsCents)
        assertEquals(before.safeToSpendCents, settledSummary.safeToSpendCents)

        // 3. Transfer to Reserve 20000 -> Operational -20000, Reserve +20000, SafeToSpend -20000 (zero goal double-subtraction)
        val afterReserveTransfer = LedgerTransitions.applyTransfer(
            afterManualSettle,
            AccountTransfer("card_main", "reserve", 20_000L, today),
        )
        val reserveSummary = SafeToSpendCalculator.compute(afterReserveTransfer, ym, today)
        assertEquals(69_550L, reserveSummary.operationalTotalCents)
        assertEquals(270_000L, reserveSummary.reserveTotalCents)
        assertEquals(before.safeToSpendCents - 20_000L, reserveSummary.safeToSpendCents)
    }

    @Test
    fun obligationDueDayClampsInFebruaryAndNegativeSafeToSpendClampsDailyPace() {
        assertEquals(LocalDate.of(2026, 2, 28), ObligationMatcher.effectiveDueDate(31, YearMonth.of(2026, 2)))
        assertEquals(LocalDate.of(2024, 2, 29), ObligationMatcher.effectiveDueDate(31, YearMonth.of(2024, 2)))

        val deficitSnap = LedgerSnapshot(
            accounts = listOf(Account("card_main", "Карта", AccountKind.OPERATIONAL, 10_000L)),
            obligations = listOf(ScheduledObligation(1L, "Наем", Category.BILLS_AND_RENT, 11_200L, 31, "card_main", null)),
            goals = emptyList(),
        )
        val res = SafeToSpendCalculator.compute(deficitSnap, YearMonth.of(2026, 12), LocalDate.of(2026, 12, 31))
        assertEquals(-1_200L, res.safeToSpendCents)
        assertEquals(1_200L, res.deficitCents)
        assertEquals(0L, res.dailyPaceCents)
        assertEquals(1, res.remainingDaysInclusive)
    }

    @Test
    fun obligationAutoMatchPicksEarliestDueDayThenClosestAmountWithoutExtraDebit() {
        val obligations = listOf(
            ScheduledObligation(10L, "Вода", Category.BILLS_AND_RENT, 2_000L, dueDay = 20, accountId = "card_main", settledMonth = null),
            ScheduledObligation(11L, "Ток", Category.BILLS_AND_RENT, 2_050L, dueDay = 18, accountId = "card_main", settledMonth = null),
        )
        val matched = ObligationMatcher.matchExpense(
            category = Category.BILLS_AND_RENT,
            amountCents = 2_020L,
            expenseDate = LocalDate.of(2026, 12, 19),
            yearMonth = YearMonth.of(2026, 12),
            unpaidObligations = obligations,
        )
        assertEquals(11L, matched)
    }

    @Test
    fun bulgarianAbbreviationsHomoglyphsAndLearnedRulesClassifyAccurately() {
        val cases = listOf(
            "КИС.МЛ. ВЕРЕЯ 3.6% 400Г" to Category.DAIRY_AND_EGGS,
            "СB.ПЛЕШ. ОХЛ" to Category.MEAT_AND_FISH,
            "ДОМ.РО3" to Category.FRUITS_AND_VEG,
            "ОЛ.СЛЬНЧ. 1Л" to Category.PANTRY_STAPLES,
            "РАRОDОNТАХ ПАСТА 3.ЗЪБИ 75MЛ" to Category.COSMETICS_DRUGSTORE,
            "ШОК. МИLКА 10ОГ" to Category.SWEETS_SNACKS,
            "НУРОФЕН ФОРТЕ 400МГ ТАБЛ." to Category.PHARMACY_HEALTH,
        )
        for ((raw, expected) in cases) {
            val res = CategoryClassifier.classify(raw)
            assertEquals("Failed for '$raw'", expected, res.category)
            assertTrue("Expected high confidence for '$raw'", res.confidence >= 0.75)
        }

        // Learned rule overrides default with 0.99 confidence
        val overridden = CategoryClassifier.classify(
            rawName = "БАН.",
            learnedRules = mapOf("бан." to Category.FRUITS_AND_VEG),
        )
        assertEquals(Category.FRUITS_AND_VEG, overridden.category)
        assertEquals(0.99, overridden.confidence, 0.001)
    }

    @Test
    fun priceRadarNormalizesUnitsExcludesRefundsAndMeets50msLatencySlo() {
        val items = listOf(
            PriceHistoryItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", qty = 1.0, unitPriceCents = 740L, lineTotalCents = 740L, store = "Lidl", date = LocalDate.of(2026, 12, 10), isRefundOrDiscount = false),
            PriceHistoryItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", qty = 1.0, unitPriceCents = 720L, lineTotalCents = 720L, store = "Kaufland", date = LocalDate.of(2026, 12, 27), isRefundOrDiscount = false),
            PriceHistoryItem("ОТСТЪПКА ПИЛ.ФИЛ.", "отстъпка пилешко филе охладено", qty = 1.0, unitPriceCents = 100L, lineTotalCents = -100L, store = "Kaufland", date = LocalDate.of(2026, 12, 27), isRefundOrDiscount = true),
            PriceHistoryItem("КАФЕ BELLAROM 500Г", "кафе на зърна bellarom 500г", qty = 1.0, unitPriceCents = 629L, lineTotalCents = 629L, store = "Lidl", date = LocalDate.of(2026, 12, 25), isRefundOrDiscount = false),
        )

        val chicken = PriceRadarQuery.lookup("пиле", items)
        assertEquals(1, chicken.size)
        assertEquals(730L, chicken[0].medianUnitPriceCents)
        assertEquals(720L, chicken[0].lastUnitPriceCents)
        assertEquals(2, chicken[0].purchaseCount)
        assertEquals(-1, chicken[0].deltaPct)
        assertEquals(listOf("Kaufland", "Lidl"), chicken[0].stores)

        val coffee = PriceRadarQuery.lookup("кафе", items)
        assertEquals(1, coffee.size)
        assertEquals(1, coffee[0].purchaseCount)
        assertNull(coffee[0].deltaPct) // N < 2 -> "Първа покупка"
        assertEquals("€/кг", coffee[0].unitLabel) // 500г normalized to €/кг
        assertEquals(1258L, coffee[0].medianUnitPriceCents)

        // Latency SLO: <= 50 ms across 5,000 items
        val large = (1..5_000).map { i ->
            PriceHistoryItem("ПРОДУКТ $i 500Г", "продукт $i 500г", 1.0, 200L + (i % 50), 200L + (i % 50), "Lidl", LocalDate.of(2026, 12, (i % 28) + 1), false)
        }
        val t0 = System.nanoTime()
        val found = PriceRadarQuery.lookup("продукт 499", large)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertFalse(found.isEmpty())
        assertTrue("PriceRadar lookup took ${elapsedMs}ms (>50ms)", elapsedMs <= 50.0)
    }
}
