package com.blagoslov333.money.domain

import java.time.LocalDate
import java.time.YearMonth

enum class AccountKind {
    OPERATIONAL,
    CREDIT_CARD,
    RESERVE,
}

data class Account(
    val id: String,
    val name: String,
    val kind: AccountKind,
    val balanceCents: Long,
)

data class ScheduledObligation(
    val id: Long,
    val title: String,
    val category: Category,
    val amountCents: Long,
    val dueDay: Int,
    val accountId: String,
    val settledMonth: YearMonth? = null,
    val active: Boolean = true,
) {
    fun isUnpaidFor(yearMonth: YearMonth): Boolean =
        active && (settledMonth == null || settledMonth < yearMonth)
}

data class SavingsGoal(
    val id: Long,
    val title: String,
    val allocatedCents: Long,
    val targetCents: Long,
)

data class IncomeEntry(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val amountCents: Long,
    val accountId: String,
)

data class AccountTransfer(
    val fromAccountId: String,
    val toAccountId: String,
    val amountCents: Long,
    val date: LocalDate,
)

data class LedgerSnapshot(
    val accounts: List<Account>,
    val obligations: List<ScheduledObligation>,
    val goals: List<SavingsGoal>,
    val incomes: List<IncomeEntry> = emptyList(),
)

data class SafeToSpendSummary(
    val operationalTotalCents: Long,
    val creditCardUnpaidCents: Long,
    val reserveTotalCents: Long,
    val unpaidObligationsCents: Long,
    val goalsAllocatedCents: Long,
    val safeToSpendCents: Long,
    val deficitCents: Long,
    val remainingDaysInclusive: Int,
    val dailyPaceCents: Long,
)
