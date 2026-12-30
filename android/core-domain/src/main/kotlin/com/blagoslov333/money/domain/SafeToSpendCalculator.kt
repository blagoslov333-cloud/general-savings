package com.blagoslov333.money.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

object SafeToSpendCalculator {

    /**
     * Real-balance Safe-to-Spend (ADR-0002):
     *   SafeToSpend = OperationalBalances - CreditCardUnpaidBalances - UnpaidObligations - OperationalGoalAllocations
     * Reserve accounts are strictly excluded from Safe-to-Spend.
     */
    fun compute(
        snapshot: LedgerSnapshot,
        yearMonth: YearMonth,
        today: LocalDate,
    ): SafeToSpendSummary {
        var operationalTotal = 0L
        var creditCardUnpaid = 0L
        var reserveTotal = 0L
        for (acc in snapshot.accounts) {
            when (acc.kind) {
                AccountKind.OPERATIONAL -> operationalTotal += acc.balanceCents
                AccountKind.CREDIT_CARD -> creditCardUnpaid += acc.balanceCents
                AccountKind.RESERVE -> reserveTotal += acc.balanceCents
            }
        }

        val unpaidObligations = snapshot.obligations
            .filter { it.isUnpaidFor(yearMonth) }
            .sumOf { it.amountCents }

        val goalsAllocated = snapshot.goals
            .sumOf { it.allocatedCents.coerceAtLeast(0L) }

        val safeToSpend = operationalTotal - creditCardUnpaid - unpaidObligations - goalsAllocated
        val deficit = if (safeToSpend < 0L) -safeToSpend else 0L

        val remainingDays = when {
            YearMonth.from(today) == yearMonth -> (yearMonth.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)
            today.isBefore(yearMonth.atDay(1)) -> yearMonth.lengthOfMonth()
            else -> 1
        }
        val dailyPace = if (safeToSpend > 0L) safeToSpend / remainingDays else 0L

        return SafeToSpendSummary(
            operationalTotalCents = operationalTotal,
            creditCardUnpaidCents = creditCardUnpaid,
            reserveTotalCents = reserveTotal,
            unpaidObligationsCents = unpaidObligations,
            goalsAllocatedCents = goalsAllocated,
            safeToSpendCents = safeToSpend,
            deficitCents = deficit,
            remainingDaysInclusive = remainingDays,
            dailyPaceCents = dailyPace,
        )
    }
}

object LedgerTransitions {

    fun applyTransfer(
        snapshot: LedgerSnapshot,
        transfer: AccountTransfer,
    ): LedgerSnapshot {
        require(transfer.amountCents > 0L) { "Transfer amount must be positive" }
        require(transfer.fromAccountId != transfer.toAccountId) { "Transfer accounts must be distinct" }
        val fromAcc = snapshot.accounts.firstOrNull { it.id == transfer.fromAccountId }
            ?: throw IllegalArgumentException("Source account not found: ${transfer.fromAccountId}")
        val toAcc = snapshot.accounts.firstOrNull { it.id == transfer.toAccountId }
            ?: throw IllegalArgumentException("Destination account not found: ${transfer.toAccountId}")

        val updatedAccounts = snapshot.accounts.map { acc ->
            when (acc.id) {
                fromAcc.id -> when (acc.kind) {
                    AccountKind.CREDIT_CARD -> acc.copy(balanceCents = acc.balanceCents + transfer.amountCents)
                    AccountKind.OPERATIONAL, AccountKind.RESERVE -> acc.copy(balanceCents = acc.balanceCents - transfer.amountCents)
                }
                toAcc.id -> when (acc.kind) {
                    AccountKind.CREDIT_CARD -> acc.copy(balanceCents = (acc.balanceCents - transfer.amountCents).coerceAtLeast(0L))
                    AccountKind.OPERATIONAL, AccountKind.RESERVE -> acc.copy(balanceCents = acc.balanceCents + transfer.amountCents)
                }
                else -> acc
            }
        }
        return snapshot.copy(accounts = updatedAccounts)
    }

    /**
     * Manual "Отбележи платено": atomically debits the obligation's source account AND marks
     * the obligation settled for [yearMonth], preserving net Safe-to-Spend invariance (delta = 0).
     */
    fun settleObligationManually(
        snapshot: LedgerSnapshot,
        obligationId: Long,
        yearMonth: YearMonth,
    ): LedgerSnapshot {
        val target = snapshot.obligations.firstOrNull { it.id == obligationId }
            ?: throw IllegalArgumentException("Obligation not found: $obligationId")
        if (!target.isUnpaidFor(yearMonth)) {
            return snapshot
        }

        val updatedAccounts = snapshot.accounts.map { acc ->
            if (acc.id != target.accountId) acc
            else when (acc.kind) {
                AccountKind.CREDIT_CARD -> acc.copy(balanceCents = acc.balanceCents + target.amountCents)
                AccountKind.OPERATIONAL, AccountKind.RESERVE -> acc.copy(balanceCents = acc.balanceCents - target.amountCents)
            }
        }
        val updatedObligations = snapshot.obligations.map { obl ->
            if (obl.id == obligationId) obl.copy(settledMonth = yearMonth) else obl
        }
        return snapshot.copy(accounts = updatedAccounts, obligations = updatedObligations)
    }

    /**
     * Auto-match settlement when an expense/receipt already debited the account:
     * marks the obligation settled with ZERO additional account debit.
     */
    fun settleObligationByMatchedReceipt(
        snapshot: LedgerSnapshot,
        obligationId: Long,
        yearMonth: YearMonth,
    ): LedgerSnapshot {
        val updatedObligations = snapshot.obligations.map { obl ->
            if (obl.id == obligationId && obl.isUnpaidFor(yearMonth)) obl.copy(settledMonth = yearMonth) else obl
        }
        return snapshot.copy(obligations = updatedObligations)
    }

    fun recordIncome(
        snapshot: LedgerSnapshot,
        income: IncomeEntry,
    ): LedgerSnapshot {
        require(income.amountCents > 0L) { "Income must be positive" }
        val updatedAccounts = snapshot.accounts.map { acc ->
            if (acc.id != income.accountId) acc
            else when (acc.kind) {
                AccountKind.CREDIT_CARD -> acc.copy(balanceCents = (acc.balanceCents - income.amountCents).coerceAtLeast(0L))
                AccountKind.OPERATIONAL, AccountKind.RESERVE -> acc.copy(balanceCents = acc.balanceCents + income.amountCents)
            }
        }
        return snapshot.copy(accounts = updatedAccounts, incomes = snapshot.incomes + income)
    }

    fun recordExpense(
        snapshot: LedgerSnapshot,
        accountId: String,
        amountCents: Long,
    ): LedgerSnapshot {
        val updatedAccounts = snapshot.accounts.map { acc ->
            if (acc.id != accountId) acc
            else when (acc.kind) {
                AccountKind.CREDIT_CARD -> acc.copy(balanceCents = acc.balanceCents + amountCents)
                AccountKind.OPERATIONAL, AccountKind.RESERVE -> acc.copy(balanceCents = acc.balanceCents - amountCents)
            }
        }
        return snapshot.copy(accounts = updatedAccounts)
    }
}

object ObligationMatcher {

    fun effectiveDueDate(dueDay: Int, yearMonth: YearMonth): LocalDate =
        yearMonth.atDay(dueDay.coerceIn(1, yearMonth.lengthOfMonth()))

    fun matchExpense(
        category: Category,
        amountCents: Long,
        expenseDate: LocalDate,
        yearMonth: YearMonth,
        unpaidObligations: List<ScheduledObligation>,
    ): Long? {
        if (amountCents <= 0L) return null
        val candidates = unpaidObligations.filter { obl ->
            if (!obl.isUnpaidFor(yearMonth) || obl.category != category || obl.amountCents <= 0L) {
                return@filter false
            }
            val diffCents = abs(obl.amountCents - amountCents)
            val pctTolerance = (obl.amountCents * 15L) / 100L
            val amountMatches = diffCents <= maxOf(pctTolerance, 500L)
            val dueDate = effectiveDueDate(obl.dueDay, yearMonth)
            val daysDelta = abs(java.time.temporal.ChronoUnit.DAYS.between(dueDate, expenseDate))
            amountMatches && daysDelta <= 10L
        }
        return candidates
            .sortedWith(
                compareBy<ScheduledObligation>(
                    { effectiveDueDate(it.dueDay, yearMonth) },
                    { abs(it.amountCents - amountCents) },
                    { it.id },
                )
            )
            .firstOrNull()
            ?.id
    }
}
