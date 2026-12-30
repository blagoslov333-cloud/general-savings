package com.blagoslov333.money.bridge

import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.PriceHistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BridgeContractSeamTest {

    @Test
    fun bridgeV1Exports14SharedCategoriesPressureMultipliersAndLoyaltyCards() {
        val provider = InMemoryBudgetBridgeProvider(
            categoryLimitsCents = mapOf(
                Category.FRUITS_AND_VEG to 6_500L,
                Category.HOME_AND_HYGIENE to 3_000L,
                Category.BILLS_AND_RENT to 22_000L, // household-only -> excluded
            ),
            categorySpentCents = mapOf(
                Category.FRUITS_AND_VEG to 1_766L,  // 27.2% -> comfortable / 0.85
                Category.HOME_AND_HYGIENE to 2_563L, // 85.4% -> tight / 1.45
                Category.BILLS_AND_RENT to 12_850L,
            ),
            loyaltyDiscountsRealisedCents = 805L,
            priceHistory = listOf(
                PriceHistoryItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", 1.0, 730L, 730L, "Lidl", LocalDate.of(2026, 12, 25), false),
                PriceHistoryItem("LIDL PLUS ОТСТЪПКА", "отстъпка lidl plus", 1.0, 120L, -120L, "Lidl", LocalDate.of(2026, 12, 25), true),
                PriceHistoryItem("KAUFLAND CARD КУПОН", "отстъпка kaufland card", 1.0, 200L, -200L, "Kaufland", LocalDate.of(2026, 12, 27), true),
            ),
        )

        val ctx = provider.exportBudgetContext(YearMonth.of(2026, 12))
        assertEquals("blagoslov333.bridge.v1", ctx.schemaVersion)
        assertEquals("designed_not_merged", ctx.integrationStatus)
        assertEquals(1.95583, ctx.eurToBgn, 0.000001)
        assertEquals(14, ctx.categoryBudgets.size)

        val hygiene = ctx.categoryBudgets.first { it.categoryGroup == "Дом и хигиена" }
        assertEquals("tight", hygiene.status)
        assertEquals(1.45, hygiene.budgetPressureMultiplier, 0.001)
        assertTrue(ctx.offerRankingDirectives.prioritySavingsCategories.contains("Дом и хигиена"))

        val produce = ctx.categoryBudgets.first { it.categoryGroup == "Плодове и зеленчуци" }
        assertEquals("comfortable", produce.status)
        assertEquals(0.85, produce.budgetPressureMultiplier, 0.001)

        assertEquals(listOf("kaufland_card", "lidl_plus"), ctx.offerRankingDirectives.loyaltyCardsHeld)

        val json = BridgeV1Serializer.toJson(ctx)
        assertTrue(json.contains("\"schema_version\":\"blagoslov333.bridge.v1\""))
        assertTrue(json.contains("\"integration_status\":\"designed_not_merged\""))
        assertTrue(json.contains("\"eur_to_bgn\":1.95583"))
        assertFalse("Must never contain shorthand F:\\blagoslov333", json.contains("F:\\\\blagoslov333"))
    }
}
