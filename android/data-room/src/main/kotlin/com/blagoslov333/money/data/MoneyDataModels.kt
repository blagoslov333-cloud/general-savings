package com.blagoslov333.money.data

import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.SafeToSpendSummary
import com.blagoslov333.money.domain.SavingsGoal
import com.blagoslov333.money.domain.ScheduledObligation
import com.blagoslov333.money.domain.SuperGroup
import java.time.LocalDate
import java.time.YearMonth

sealed class IngestOutcome {
    data class Created(val receiptId: Long) : IngestOutcome()
    data class UpgradedFromPhoto(val receiptId: Long, val deltaCents: Long) : IngestOutcome()
    data class DuplicateSkipped(val existingId: Long) : IngestOutcome()
    data class AmbiguousMatchNeedsChoice(val candidateIds: List<Long>) : IngestOutcome()
    data class UnreadableFallbackRequired(val imageUri: String) : IngestOutcome()
    data class UnsupportedShareInput(val reason: String) : IngestOutcome()
}

sealed class DuplicateResolution {
    data object AUTO : DuplicateResolution()
    data object KEEP_SEPARATE : DuplicateResolution()
    data class MERGE_INTO(val targetReceiptId: Long) : DuplicateResolution()
}

data class AccountRecord(
    val id: String,
    val name: String,
    val kind: AccountKind,
    val balanceCents: Long,
    val creditLimitCents: Long = 0L,
    val archived: Boolean = false,
    val isSample: Boolean = false,
) {
    /** Remaining usable credit on a credit card (`creditLimit - unpaidOwed`). */
    val availableCreditCents: Long
        get() = if (kind == AccountKind.CREDIT_CARD) {
            (creditLimitCents - balanceCents).coerceAtLeast(0L)
        } else {
            balanceCents
        }
}

data class ReceiptItemRecord(
    val id: Long,
    val receiptId: Long,
    val rawName: String,
    val normalizedName: String,
    val qty: Double,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val vatGroup: String,
    val category: Category,
    val categoryDetail: String,
    val confidence: Double,
    val isDiscount: Boolean,
    val isSyntheticAdjustment: Boolean,
    val manuallyCorrected: Boolean,
)

data class ReceiptSummaryRecord(
    val id: Long,
    val sourceType: String,
    val merchantName: String,
    val merchantSlug: String,
    val receiptDate: LocalDate,
    val receiptTime: String,
    val totalCents: Long,
    val sumReconciled: Boolean,
    val qrVerified: Boolean,
    val qrPayload: String?,
    val accountId: String,
    val isSample: Boolean,
    val items: List<ReceiptItemRecord> = emptyList(),
)

data class ManualExpenseRecord(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val category: Category,
    val amountCents: Long,
    val accountId: String,
    val accountName: String,
    val note: String,
    val photoUris: List<String> = emptyList(),
    val isSample: Boolean,
)

data class IncomeRecord(
    val id: Long,
    val date: LocalDate,
    val title: String,
    val amountCents: Long,
    val accountId: String,
    val accountName: String,
    val isSample: Boolean,
)

data class TransferRecord(
    val id: Long,
    val date: LocalDate,
    val fromAccountId: String,
    val fromAccountName: String,
    val toAccountId: String,
    val toAccountName: String,
    val amountCents: Long,
    val note: String,
    val isSample: Boolean,
)

sealed class UnifiedHistoryEntry {
    abstract val sortDate: LocalDate
    abstract val sortId: Long
    abstract val stableKey: String
    abstract val searchBlob: String

    data class ReceiptEntry(
        val receipt: ReceiptSummaryRecord,
        val accountName: String,
    ) : UnifiedHistoryEntry() {
        override val sortDate: LocalDate get() = receipt.receiptDate
        override val sortId: Long get() = receipt.id
        override val stableKey: String get() = "receipt_${receipt.id}"
        override val searchBlob: String
            get() = buildString {
                append(receipt.merchantName).append(' ')
                append(accountName).append(' ')
                receipt.items.forEach { append(it.normalizedName).append(' ').append(it.rawName).append(' ') }
            }.lowercase()
    }

    data class ExpenseEntry(val expense: ManualExpenseRecord) : UnifiedHistoryEntry() {
        override val sortDate: LocalDate get() = expense.date
        override val sortId: Long get() = expense.id
        override val stableKey: String get() = "manual_${expense.id}"
        override val searchBlob: String
            get() = "${expense.title} ${expense.category.labelBg} ${expense.accountName} ${expense.note}".lowercase()
    }

    data class IncomeEntry(val income: IncomeRecord) : UnifiedHistoryEntry() {
        override val sortDate: LocalDate get() = income.date
        override val sortId: Long get() = income.id
        override val stableKey: String get() = "income_${income.id}"
        override val searchBlob: String
            get() = "${income.title} ${income.accountName}".lowercase()
    }

    data class TransferEntry(val transfer: TransferRecord) : UnifiedHistoryEntry() {
        override val sortDate: LocalDate get() = transfer.date
        override val sortId: Long get() = transfer.id
        override val stableKey: String get() = "transfer_${transfer.id}"
        override val searchBlob: String
            get() = "${transfer.fromAccountName} ${transfer.toAccountName} ${transfer.note}".lowercase()
    }
}

data class MonthCashFlowSummary(
    val yearMonth: YearMonth,
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
) {
    val netFlowCents: Long get() = totalIncomeCents - totalExpenseCents
}

data class MerchantSpendSummary(
    val merchantName: String,
    val totalCents: Long,
    val receiptCount: Int,
)

enum class StatsPeriod(val labelBg: String) {
    WEEKLY("Седмично"),
    MONTHLY("Месечно"),
    YEARLY("Годишно"),
    ALL("Общо"),
}

data class ChartSliceRecord(
    val key: String,
    val label: String,
    val amountCents: Long,
    val sharePct: Double,
    val itemCount: Int,
    val category: Category? = null,
)

data class PeriodStatsState(
    val anchorMonth: YearMonth,
    val period: StatsPeriod,
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
    val incomeSlices: List<ChartSliceRecord>,
    val expenseSlices: List<ChartSliceRecord>,
)

data class MonthlyTrendPoint(
    val yearMonth: YearMonth,
    val endBalanceCents: Long,
    val incomeCents: Long,
    val expenseCents: Long,
) {
    val netCents: Long get() = incomeCents - expenseCents
}

data class WeeklyBucket(
    val weekIndex: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val incomeCents: Long,
    val expenseCents: Long,
    val entryCount: Int,
) {
    val netCents: Long get() = incomeCents - expenseCents
}

data class MonthlyBucket(
    val yearMonth: YearMonth,
    val incomeCents: Long,
    val expenseCents: Long,
    val entryCount: Int,
) {
    val netCents: Long get() = incomeCents - expenseCents
}

data class AccountFilterStat(
    val account: AccountRecord,
    val incomeCents: Long,
    val transferInCents: Long,
    val expenseCents: Long,
    val transferOutCents: Long,
)

data class ReinforcedFilterSummary(
    val yearMonth: YearMonth,
    val matchedIncomeCents: Long,
    val totalMonthIncomeCents: Long,
    val matchedExpenseCents: Long,
    val totalMonthExpenseCents: Long,
    val matchedTransferNetCents: Long,
    val accountStats: List<AccountFilterStat>,
) {
    val incomePct: Int
        get() = if (totalMonthIncomeCents > 0L) {
            ((matchedIncomeCents * 100L) / totalMonthIncomeCents).toInt().coerceIn(0, 100)
        } else 0

    val expensePct: Int
        get() = if (totalMonthExpenseCents > 0L) {
            ((matchedExpenseCents * 100L) / totalMonthExpenseCents).toInt().coerceIn(0, 100)
        } else 0

    val netTotalCents: Long get() = matchedIncomeCents - matchedExpenseCents
}

data class MonthlyAnalyticsState(
    val yearMonth: YearMonth,
    val cashFlow: MonthCashFlowSummary,
    val netWorthCents: Long,
    val operationalTotalCents: Long,
    val reserveTotalCents: Long,
    val creditCardOwedCents: Long,
    val creditCardLimitTotalCents: Long,
    val categoryBreakdown: List<CategorySpendRecord>,
    val topMerchants: List<MerchantSpendSummary>,
    val sixMonthTrend: List<MonthlyTrendPoint> = emptyList(),
)

data class CategorySpendRecord(
    val category: Category,
    val limitCents: Long,
    val spentCents: Long,
    val itemCount: Int,
    val loyaltyDiscountsCents: Long,
) {
    val hasLimit: Boolean get() = limitCents > 0L
    val remainingCents: Long get() = limitCents - spentCents
    val spentRatio: Double get() = if (limitCents > 0L) spentCents.toDouble() / limitCents.toDouble() else 0.0
}

data class SuperGroupSpendRecord(
    val superGroup: SuperGroup,
    val limitCents: Long,
    val spentCents: Long,
    val categories: List<CategorySpendRecord>,
) {
    val hasLimit: Boolean get() = limitCents > 0L
    val spentRatio: Double get() = if (limitCents > 0L) spentCents.toDouble() / limitCents.toDouble() else 0.0
}

data class TodayState(
    val yearMonth: YearMonth,
    val today: LocalDate,
    val summary: SafeToSpendSummary,
    val cashFlow: MonthCashFlowSummary,
    val accounts: List<AccountRecord>,
    val unpaidObligations: List<ScheduledObligation>,
    val monthPaceRatio: Double,
    val elapsedMonthRatio: Double,
    val pendingReviewCount: Int,
    val topSuperGroups: List<SuperGroupSpendRecord>,
    val recentReceipts: List<ReceiptSummaryRecord>,
    val recentActivity: List<UnifiedHistoryEntry>,
    val hasSampleData: Boolean,
)

data class BudgetState(
    val yearMonth: YearMonth,
    val totalLimitCents: Long,
    val totalSpentCents: Long,
    val obligationsSumCents: Long,
    val superGroups: List<SuperGroupSpendRecord>,
) {
    val hasAnyLimits: Boolean get() = totalLimitCents > 0L
}

data class MoreState(
    val accounts: List<AccountRecord>,
    val obligations: List<ScheduledObligation>,
    val goals: List<SavingsGoal>,
    val incomes: List<IncomeRecord>,
    val transfers: List<TransferRecord>,
    val biometricEnabled: Boolean,
    val expertModeEnabled: Boolean,
    val onboardingCompleted: Boolean,
    val hasSampleData: Boolean,
)

enum class ExportFormat {
    CSV,
    JSON,
    SQLITE,
}

sealed class RestoreResult {
    data class Success(val accountsCount: Int, val receiptsCount: Int) : RestoreResult()
    data class Failed(val reason: String) : RestoreResult()
}
