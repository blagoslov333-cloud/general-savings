package com.blagoslov333.money.data

import com.blagoslov333.money.bridge.BridgeV1Context
import com.blagoslov333.money.bridge.BridgeV1Serializer
import com.blagoslov333.money.bridge.BudgetBridgeProvider
import com.blagoslov333.money.bridge.InMemoryBudgetBridgeProvider
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

fun interface DormantBridgeExporter {
    suspend fun exportJson(yearMonth: YearMonth): String
}

object DormantBridgeExporterFactory {
    fun create(repo: MoneyRepository): DormantBridgeExporter =
        RoomBudgetBridgeProvider(repo).asDormantExporter()
}

class RoomBudgetBridgeProvider(
    private val repo: MoneyRepository,
) : BudgetBridgeProvider {

    override fun exportBudgetContext(yearMonth: YearMonth): BridgeV1Context = runBlocking {
        exportBudgetContextSuspend(yearMonth)
    }

    suspend fun exportBridgeJsonSuspend(yearMonth: YearMonth): String =
        BridgeV1Serializer.toJson(exportBudgetContextSuspend(yearMonth))

    fun asDormantExporter(): DormantBridgeExporter = DormantBridgeExporter { ym ->
        exportBridgeJsonSuspend(ym)
    }

    suspend fun exportBudgetContextSuspend(yearMonth: YearMonth): BridgeV1Context {
        val budget = repo.computeBudgetState(yearMonth)
        val limits = budget.superGroups
            .flatMap { it.categories }
            .filter { it.limitCents > 0L }
            .associate { it.category to it.limitCents }
        val spent = budget.superGroups
            .flatMap { it.categories }
            .associate { it.category to it.spentCents }
        val discounts = budget.superGroups
            .flatMap { it.categories }
            .sumOf { it.loyaltyDiscountsCents }
        val history = repo.getPriceHistoryItems()

        return InMemoryBudgetBridgeProvider(
            categoryLimitsCents = limits,
            categorySpentCents = spent,
            loyaltyDiscountsRealisedCents = discounts,
            priceHistory = history,
            generatedAtIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).take(19),
        ).exportBudgetContext(yearMonth)
    }
}
