package com.blagoslov333.money.ui

import com.blagoslov333.money.capture.CaptureCoordinator
import com.blagoslov333.money.capture.CaptureProgress
import com.blagoslov333.money.data.AccountRecord
import com.blagoslov333.money.data.BackupManager
import com.blagoslov333.money.data.BudgetState
import com.blagoslov333.money.data.DormantBridgeExporter
import com.blagoslov333.money.data.DuplicateResolution
import com.blagoslov333.money.data.ExportFormat
import com.blagoslov333.money.data.IngestOutcome
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.data.MonthCashFlowSummary
import com.blagoslov333.money.data.MonthlyAnalyticsState
import com.blagoslov333.money.data.MonthlyBucket
import com.blagoslov333.money.data.MoreState
import com.blagoslov333.money.data.PeriodStatsState
import com.blagoslov333.money.data.ReceiptSummaryRecord
import com.blagoslov333.money.data.ReinforcedFilterSummary
import com.blagoslov333.money.data.RestoreResult
import com.blagoslov333.money.data.StatsPeriod
import com.blagoslov333.money.data.SuperGroupSpendRecord
import com.blagoslov333.money.data.UnifiedHistoryEntry
import com.blagoslov333.money.data.WeeklyBucket
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.PriceHistoryItem
import com.blagoslov333.money.domain.PriceRadarEntry
import com.blagoslov333.money.domain.PriceRadarQuery
import com.blagoslov333.money.domain.SafeToSpendSummary
import com.blagoslov333.money.domain.ScheduledObligation
import com.blagoslov333.money.domain.SuperGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

enum class PaceStatus {
    ON_TRACK,
    APPROACHING,
    OVER_PACE,
}

enum class LedgerViewMode(val labelBg: String) {
    DAILY("Дневно"),
    CALENDAR("Календар"),
    WEEKLY("Седмично"),
    MONTHLY("Месечно"),
    TOTAL("Общо"),
}

enum class HistoryFilter(val labelBg: String) {
    ALL("Всички"),
    RECEIPTS("Бележки"),
    EXPENSES("Разходи"),
    INCOMES("Приходи"),
    TRANSFERS("Преводи"),
}

data class TodayUiState(
    val yearMonth: YearMonth,
    val summary: SafeToSpendSummary,
    val cashFlow: MonthCashFlowSummary,
    val accounts: List<AccountRecord>,
    val unpaidObligations: List<ScheduledObligation>,
    val safeToSpendFormatted: String,
    val dailyPaceFormatted: String,
    val deficitFormatted: String?,
    val monthPaceRatio: Float,
    val paceStatus: PaceStatus,
    val pendingReviewCount: Int,
    val topSuperGroups: List<SuperGroupSpendRecord>,
    val recentReceipts: List<ReceiptSummaryRecord>,
    val recentActivity: List<UnifiedHistoryEntry>,
    val hasSampleData: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(
    private val repo: MoneyRepository,
    private val selectedMonth: MutableStateFlow<YearMonth>,
) {
    constructor(repo: MoneyRepository, yearMonth: YearMonth) : this(repo, MutableStateFlow(yearMonth))

    val currentMonth: StateFlow<YearMonth> = selectedMonth.asStateFlow()

    val state: Flow<TodayUiState> = selectedMonth.flatMapLatest { ym ->
        repo.observeTodayState(ym).map { raw ->
            val delta = raw.monthPaceRatio - raw.elapsedMonthRatio
            val status = when {
                raw.summary.safeToSpendCents <= 0L || raw.monthPaceRatio >= 1.0 || delta > 0.15 -> PaceStatus.OVER_PACE
                delta > 0.05 -> PaceStatus.APPROACHING
                else -> PaceStatus.ON_TRACK
            }
            TodayUiState(
                yearMonth = raw.yearMonth,
                summary = raw.summary,
                cashFlow = raw.cashFlow,
                accounts = raw.accounts,
                unpaidObligations = raw.unpaidObligations,
                safeToSpendFormatted = EurFormatter.formatEur(raw.summary.safeToSpendCents),
                dailyPaceFormatted = EurFormatter.formatDailyPace(raw.summary.dailyPaceCents),
                deficitFormatted = if (raw.summary.deficitCents > 0L) {
                    "Недостиг ${EurFormatter.formatEur(raw.summary.deficitCents)}"
                } else null,
                monthPaceRatio = raw.monthPaceRatio.toFloat(),
                paceStatus = status,
                pendingReviewCount = raw.pendingReviewCount,
                topSuperGroups = raw.topSuperGroups,
                recentReceipts = raw.recentReceipts,
                recentActivity = raw.recentActivity,
                hasSampleData = raw.hasSampleData,
            )
        }
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
    }

    suspend fun clearSampleData() {
        repo.clearSampleData()
    }

    suspend fun settleObligation(obligationId: Long, paidFromAccountId: String? = null) {
        repo.settleObligationManually(obligationId, selectedMonth.value, paidFromAccountId)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val repo: MoneyRepository,
    private val selectedMonth: MutableStateFlow<YearMonth>,
) {
    constructor(repo: MoneyRepository, yearMonth: YearMonth) : this(repo, MutableStateFlow(yearMonth))

    val currentMonth: StateFlow<YearMonth> = selectedMonth.asStateFlow()
    val state: Flow<BudgetState> = selectedMonth.flatMapLatest { ym ->
        repo.observeBudgetState(ym)
    }

    private val _expandedGroup = MutableStateFlow<SuperGroup?>(null)
    val expandedGroup: StateFlow<SuperGroup?> = _expandedGroup.asStateFlow()

    fun toggleSuperGroup(group: SuperGroup) {
        _expandedGroup.value = if (_expandedGroup.value == group) null else group
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
    }

    suspend fun updateCategoryLimit(category: Category, limitCents: Long) {
        repo.updateMonthlyBudget(selectedMonth.value, category, limitCents)
    }

    suspend fun syncBillsToObligations() {
        repo.syncBillsBudgetToObligations(selectedMonth.value)
    }

    suspend fun clearMonthLimits() {
        repo.clearMonthBudgetLimits(selectedMonth.value)
    }
}

data class OnboardingObligationDraft(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amountCents: Long,
    val dueDay: Int,
    val category: Category = Category.BILLS_AND_RENT,
)

class OnboardingViewModel(
    private val repo: MoneyRepository,
    private val yearMonth: YearMonth,
) {
    private val _step = MutableStateFlow(1)
    val step: StateFlow<Int> = _step.asStateFlow()

    fun nextStep() {
        _step.value = (_step.value + 1).coerceAtMost(3)
    }

    fun prevStep() {
        _step.value = (_step.value - 1).coerceAtLeast(1)
    }

    suspend fun completeWithRealData(
        cardBalanceCents: Long,
        cashBalanceCents: Long,
        reserveBalanceCents: Long,
        obligations: List<Triple<String, Long, Int>>,
        creditCardLimitCents: Long = 0L,
        creditCardOwedCents: Long = 0L,
        obligationCategories: Map<String, Category> = emptyMap(),
    ) {
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, cardBalanceCents)
        if (cashBalanceCents > 0L) {
            repo.addAccount("cash_wallet", "В брой", AccountKind.OPERATIONAL, cashBalanceCents)
        }
        if (reserveBalanceCents > 0L) {
            repo.addAccount("reserve_buf", "Резервен буфер", AccountKind.RESERVE, reserveBalanceCents)
        }
        if (creditCardLimitCents > 0L || creditCardOwedCents > 0L) {
            repo.addAccount(
                id = "cc_main",
                name = "Кредитна карта",
                kind = AccountKind.CREDIT_CARD,
                balanceCents = creditCardOwedCents.coerceAtLeast(0L),
                creditLimitCents = creditCardLimitCents.coerceAtLeast(0L),
            )
        }
        for ((title, cents, dueDay) in obligations) {
            if (title.isNotBlank() && cents > 0L) {
                val cat = obligationCategories[title] ?: Category.BILLS_AND_RENT
                repo.upsertObligation(0L, title, cat, cents, dueDay, "card_main")
            }
        }
        if (obligations.any { it.first.isNotBlank() && it.second > 0L }) {
            repo.syncBillsBudgetToObligations(yearMonth)
        }
        repo.setMetaFlag(MoneyRepository.META_BIOMETRIC_ENABLED, true)
        repo.setMetaFlag(MoneyRepository.META_ONBOARDING_DONE, true)
    }

    suspend fun completeWithSampleData() {
        repo.seedSampleData(yearMonth)
        repo.setMetaFlag(MoneyRepository.META_BIOMETRIC_ENABLED, true)
        repo.setMetaFlag(MoneyRepository.META_ONBOARDING_DONE, true)
    }
}

sealed class CaptureUiEvent {
    data class ToastMessage(val message: String) : CaptureUiEvent()
    data class OpenManualFallback(val imageUri: String, val reason: String) : CaptureUiEvent()
    data class AmbiguousMatchPrompt(val uriString: String, val mimeType: String, val candidateIds: List<Long>) : CaptureUiEvent()
}

class CaptureViewModel(
    private val repo: MoneyRepository,
    private val coordinator: CaptureCoordinator,
) {
    private val _fabExpanded = MutableStateFlow(false)
    val fabExpanded: StateFlow<Boolean> = _fabExpanded.asStateFlow()

    private val _quickExpenseOpen = MutableStateFlow(false)
    val quickExpenseOpen: StateFlow<Boolean> = _quickExpenseOpen.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _events = Channel<CaptureUiEvent>(Channel.BUFFERED)
    val events: Flow<CaptureUiEvent> = _events.receiveAsFlow()

    fun toggleFabDock() {
        _fabExpanded.value = !_fabExpanded.value
    }

    fun closeFabDock() {
        _fabExpanded.value = false
    }

    fun openQuickExpense() {
        _fabExpanded.value = false
        _quickExpenseOpen.value = true
    }

    fun closeQuickExpense() {
        _quickExpenseOpen.value = false
    }

    suspend fun recordQuickExpense(
        amountCents: Long,
        category: Category,
        accountId: String = "card_main",
        title: String = category.labelBg,
        note: String = "",
        date: LocalDate = LocalDate.now(),
        photoUris: List<String> = emptyList(),
    ) {
        val targetAcc = repo.getAccount(accountId)?.id
            ?: repo.getAllAccounts().firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
            ?: repo.getAllAccounts().firstOrNull()?.id
            ?: accountId
        repo.recordQuickExpense(
            amountCents = amountCents,
            category = category,
            title = title,
            accountId = targetAcc,
            date = date,
            note = note,
            photoUris = photoUris,
        )
        _fabExpanded.value = false
        _quickExpenseOpen.value = false
        _events.send(CaptureUiEvent.ToastMessage("Записан разход ${EurFormatter.formatEur(amountCents)}"))
    }

    suspend fun recordQuickIncome(
        title: String,
        amountCents: Long,
        accountId: String,
        date: LocalDate = LocalDate.now(),
    ) {
        repo.addIncome(
            title = title.ifBlank { "Приход" },
            amountCents = amountCents,
            accountId = accountId,
            date = date,
        )
        _fabExpanded.value = false
        _quickExpenseOpen.value = false
        _events.send(CaptureUiEvent.ToastMessage("Записан приход ${EurFormatter.formatEur(amountCents)}"))
    }

    suspend fun recordQuickTransfer(
        fromAccountId: String,
        toAccountId: String,
        amountCents: Long,
        note: String = "",
        date: LocalDate = LocalDate.now(),
    ) {
        repo.recordTransfer(fromAccountId, toAccountId, amountCents, date = date, note = note)
        _fabExpanded.value = false
        _quickExpenseOpen.value = false
        _events.send(CaptureUiEvent.ToastMessage("Преведени ${EurFormatter.formatEur(amountCents)}"))
    }

    suspend fun handleCapturedPhoto(imageUri: String, accountId: String = "card_main") {
        _fabExpanded.value = false
        val targetAcc = repo.getAccount(accountId)?.id
            ?: repo.getAllAccounts().firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
            ?: accountId
        coordinator.capturePhoto(imageUri, targetAcc).collect { progress ->
            when (progress) {
                is CaptureProgress.QrLocked ->
                    _statusBanner.value = "Разчетена сума ${EurFormatter.formatEur(progress.totalCents)} — дочитане на артикулите..."
                is CaptureProgress.BackgroundOcrRunning ->
                    if (_statusBanner.value == null) _statusBanner.value = "Разчитане на бележката..."
                is CaptureProgress.Completed -> {
                    _statusBanner.value = null
                    handleOutcome(progress.outcome, imageUri, "image/jpeg")
                }
                is CaptureProgress.ManualFallbackRequired -> {
                    _statusBanner.value = null
                    _events.send(CaptureUiEvent.OpenManualFallback(progress.imageUri, progress.reason))
                }
            }
        }
    }

    suspend fun handleSharedUri(
        uriString: String,
        mimeType: String,
        accountId: String = "card_main",
        resolution: DuplicateResolution = DuplicateResolution.AUTO,
    ) {
        _fabExpanded.value = false
        val targetAcc = repo.getAccount(accountId)?.id
            ?: repo.getAllAccounts().firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
            ?: accountId
        val outcome = coordinator.importSharedUri(uriString, mimeType, targetAcc, resolution)
        handleOutcome(outcome, uriString, mimeType)
    }

    suspend fun handleMultipleSharedUris(uris: List<String>) {
        val outcome = coordinator.handleMultipleSharedUris(uris)
        if (outcome is IngestOutcome.UnsupportedShareInput) {
            _events.send(CaptureUiEvent.ToastMessage(outcome.reason))
        }
    }

    private suspend fun handleOutcome(outcome: IngestOutcome, uriString: String, mimeType: String) {
        when (outcome) {
            is IngestOutcome.Created ->
                _events.send(CaptureUiEvent.ToastMessage("Бележката е добавена."))
            is IngestOutcome.UpgradedFromPhoto ->
                _events.send(CaptureUiEvent.ToastMessage("Бележката е обновена от дигитален документ (без дублиране)."))
            is IngestOutcome.DuplicateSkipped ->
                _events.send(CaptureUiEvent.ToastMessage("Тази бележка вече е записана."))
            is IngestOutcome.AmbiguousMatchNeedsChoice ->
                _events.send(CaptureUiEvent.AmbiguousMatchPrompt(uriString, mimeType, outcome.candidateIds))
            is IngestOutcome.UnreadableFallbackRequired ->
                _events.send(CaptureUiEvent.OpenManualFallback(outcome.imageUri, "Не успях да прочета файла — въведи сумата за 5 сек."))
            is IngestOutcome.UnsupportedShareInput ->
                _events.send(CaptureUiEvent.ToastMessage(outcome.reason))
        }
    }
}

data class HistoryUiState(
    val yearMonth: YearMonth,
    val ledgerMode: LedgerViewMode,
    val showAllMonths: Boolean,
    val filter: HistoryFilter,
    val searchQuery: String,
    val selectedAccountIds: Set<String>,
    val selectedCategories: Set<Category>,
    val selectedCalendarDay: LocalDate?,
    val entries: List<UnifiedHistoryEntry>,
    val allMonthEntries: List<UnifiedHistoryEntry>,
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
) {
    val hasReinforcedFilter: Boolean
        get() = selectedAccountIds.isNotEmpty() || selectedCategories.isNotEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiptsViewModel(
    private val repo: MoneyRepository,
    private val selectedMonth: MutableStateFlow<YearMonth>,
) {
    constructor(repo: MoneyRepository) : this(repo, MutableStateFlow(YearMonth.now()))

    val receipts: Flow<List<ReceiptSummaryRecord>> = repo.observeReceipts()
    val currentMonth: StateFlow<YearMonth> = selectedMonth.asStateFlow()

    private val _ledgerMode = MutableStateFlow(LedgerViewMode.DAILY)
    val ledgerMode: StateFlow<LedgerViewMode> = _ledgerMode.asStateFlow()

    private val _showAllMonths = MutableStateFlow(false)
    val showAllMonths: StateFlow<Boolean> = _showAllMonths.asStateFlow()

    private val _filter = MutableStateFlow(HistoryFilter.ALL)
    val filter: StateFlow<HistoryFilter> = _filter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedAccountIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedAccountIds: StateFlow<Set<String>> = _selectedAccountIds.asStateFlow()

    private val _selectedCategories = MutableStateFlow<Set<Category>>(emptySet())
    val selectedCategories: StateFlow<Set<Category>> = _selectedCategories.asStateFlow()

    private val _selectedCalendarDay = MutableStateFlow<LocalDate?>(null)
    val selectedCalendarDay: StateFlow<LocalDate?> = _selectedCalendarDay.asStateFlow()

    private val _expandedReceiptId = MutableStateFlow<Long?>(null)
    val expandedReceiptId: StateFlow<Long?> = _expandedReceiptId.asStateFlow()

    private val _showRawPosIds = MutableStateFlow<Set<Long>>(emptySet())
    val showRawPosIds: StateFlow<Set<Long>> = _showRawPosIds.asStateFlow()

    val weeklyBuckets: Flow<List<WeeklyBucket>> = selectedMonth.flatMapLatest { ym ->
        repo.observeWeeklyBuckets(ym)
    }

    val yearMonthlyBuckets: Flow<List<MonthlyBucket>> = selectedMonth
        .map { it.year }
        .flatMapLatest { year -> repo.observeYearMonthlyBuckets(year) }

    val reinforcedFilterSummary: Flow<ReinforcedFilterSummary> = combine(
        selectedMonth,
        _selectedAccountIds,
        _selectedCategories,
    ) { ym, accs, cats -> Triple(ym, accs, cats) }.flatMapLatest { (ym, accs, cats) ->
        repo.observeUnifiedHistory(ym).map {
            repo.computeReinforcedFilterSummary(
                yearMonth = ym,
                selectedAccountIds = accs.takeIf { it.isNotEmpty() },
                selectedExpenseCategories = cats.takeIf { it.isNotEmpty() },
            )
        }
    }

    private val filterInputs = combine(
        _ledgerMode,
        _filter,
        _searchQuery,
        _selectedAccountIds,
        _selectedCategories,
    ) { mode, typeFilter, q, accs, cats ->
        FilterParams(mode, typeFilter, q, accs, cats)
    }

    private data class FilterParams(
        val mode: LedgerViewMode,
        val filter: HistoryFilter,
        val query: String,
        val accountIds: Set<String>,
        val categories: Set<Category>,
    )

    val historyState: Flow<HistoryUiState> = combine(
        selectedMonth,
        _showAllMonths,
    ) { ym, all -> ym to all }.flatMapLatest { (ym, all) ->
        combine(
            repo.observeUnifiedHistory(if (all) null else ym),
            filterInputs,
            _selectedCalendarDay,
        ) { allEntries, params, calDay ->
            val q = params.query.trim().lowercase()
            val accs = params.accountIds
            val cats = params.categories
            val filtered = allEntries.filter { entry ->
                val matchesType = when (params.filter) {
                    HistoryFilter.ALL -> true
                    HistoryFilter.RECEIPTS -> entry is UnifiedHistoryEntry.ReceiptEntry
                    HistoryFilter.EXPENSES -> entry is UnifiedHistoryEntry.ReceiptEntry || entry is UnifiedHistoryEntry.ExpenseEntry
                    HistoryFilter.INCOMES -> entry is UnifiedHistoryEntry.IncomeEntry
                    HistoryFilter.TRANSFERS -> entry is UnifiedHistoryEntry.TransferEntry
                }
                val matchesAccount = accs.isEmpty() || when (entry) {
                    is UnifiedHistoryEntry.ReceiptEntry -> entry.receipt.accountId in accs
                    is UnifiedHistoryEntry.ExpenseEntry -> entry.expense.accountId in accs
                    is UnifiedHistoryEntry.IncomeEntry -> entry.income.accountId in accs
                    is UnifiedHistoryEntry.TransferEntry ->
                        entry.transfer.fromAccountId in accs || entry.transfer.toAccountId in accs
                }
                val matchesCategory = cats.isEmpty() || when (entry) {
                    is UnifiedHistoryEntry.ExpenseEntry -> entry.expense.category in cats
                    is UnifiedHistoryEntry.ReceiptEntry -> entry.receipt.items.any { it.category in cats }
                    else -> false
                }
                val matchesSearch = q.isEmpty() || entry.searchBlob.contains(q)
                matchesType && matchesAccount && matchesCategory && matchesSearch
            }
            val incSum = filtered.filterIsInstance<UnifiedHistoryEntry.IncomeEntry>().sumOf { it.income.amountCents }
            val expSum = filtered.sumOf {
                when (it) {
                    is UnifiedHistoryEntry.ReceiptEntry -> it.receipt.totalCents
                    is UnifiedHistoryEntry.ExpenseEntry -> it.expense.amountCents
                    else -> 0L
                }
            }
            HistoryUiState(
                yearMonth = ym,
                ledgerMode = params.mode,
                showAllMonths = all,
                filter = params.filter,
                searchQuery = params.query,
                selectedAccountIds = accs,
                selectedCategories = cats,
                selectedCalendarDay = calDay,
                entries = filtered,
                allMonthEntries = allEntries,
                totalIncomeCents = incSum,
                totalExpenseCents = expSum,
            )
        }
    }

    fun setLedgerMode(mode: LedgerViewMode) {
        _ledgerMode.value = mode
    }

    fun selectCalendarDay(day: LocalDate?) {
        _selectedCalendarDay.value = if (_selectedCalendarDay.value == day) null else day
    }

    fun jumpToMonth(ym: YearMonth) {
        selectedMonth.value = ym
        _showAllMonths.value = false
        _selectedCalendarDay.value = null
        _ledgerMode.value = LedgerViewMode.DAILY
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
        _selectedCalendarDay.value = null
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
        _selectedCalendarDay.value = null
    }

    fun toggleAllMonths() {
        _showAllMonths.value = !_showAllMonths.value
    }

    fun setFilter(filter: HistoryFilter) {
        _filter.value = filter
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun toggleFilterAccount(accountId: String) {
        val curr = _selectedAccountIds.value
        _selectedAccountIds.value = if (accountId in curr) curr - accountId else curr + accountId
    }

    fun toggleFilterCategory(category: Category) {
        val curr = _selectedCategories.value
        _selectedCategories.value = if (category in curr) curr - category else curr + category
    }

    fun setFilterCategories(categories: Set<Category>) {
        _selectedCategories.value = categories
    }

    fun clearReinforcedFilters() {
        _selectedAccountIds.value = emptySet()
        _selectedCategories.value = emptySet()
    }

    fun toggleReceipt(receiptId: Long) {
        _expandedReceiptId.value = if (_expandedReceiptId.value == receiptId) null else receiptId
    }

    fun toggleOriginalPosText(itemId: Long) {
        val current = _showRawPosIds.value
        _showRawPosIds.value = if (itemId in current) current - itemId else current + itemId
    }

    suspend fun fixItemCategory(itemId: Long, newCategory: Category) {
        repo.correctLineItem(itemId, newCategory, rememberRule = true)
    }

    suspend fun deleteReceipt(receiptId: Long) {
        repo.deleteReceipt(receiptId)
    }

    suspend fun changeReceiptAccount(receiptId: Long, newAccountId: String) {
        repo.changeReceiptAccount(receiptId, newAccountId)
    }

    suspend fun updateManualExpense(
        txId: Long,
        title: String,
        category: Category,
        amountCents: Long,
        accountId: String,
        note: String,
        date: LocalDate? = null,
        photoUris: List<String>? = null,
    ) {
        repo.updateManualTransaction(txId, title, category, amountCents, accountId, note, date, photoUris)
    }

    suspend fun deleteManualExpense(txId: Long) {
        repo.deleteManualTransaction(txId)
    }

    suspend fun updateIncome(incomeId: Long, title: String, amountCents: Long, accountId: String) {
        repo.updateIncome(incomeId, title, amountCents, accountId)
    }

    suspend fun deleteIncome(incomeId: Long) {
        repo.deleteIncome(incomeId)
    }

    suspend fun deleteTransfer(transferId: Long) {
        repo.deleteTransfer(transferId)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    private val repo: MoneyRepository,
    private val selectedMonth: MutableStateFlow<YearMonth>,
) {
    constructor(repo: MoneyRepository, yearMonth: YearMonth) : this(repo, MutableStateFlow(yearMonth))

    val currentMonth: StateFlow<YearMonth> = selectedMonth.asStateFlow()

    private val _period = MutableStateFlow(StatsPeriod.MONTHLY)
    val period: StateFlow<StatsPeriod> = _period.asStateFlow()

    val state: Flow<MonthlyAnalyticsState> = selectedMonth.flatMapLatest { ym ->
        repo.observeMonthlyAnalytics(ym)
    }

    val periodStats: Flow<PeriodStatsState> = combine(
        selectedMonth,
        _period,
    ) { ym, p -> ym to p }.flatMapLatest { (ym, p) ->
        repo.observePeriodStats(ym, p)
    }

    fun setPeriod(period: StatsPeriod) {
        _period.value = period
    }

    fun previousMonth() {
        selectedMonth.value = selectedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        selectedMonth.value = selectedMonth.value.plusMonths(1)
    }
}

class RadarViewModel(
    private val repo: MoneyRepository,
) {
    private var cachedHistory: List<PriceHistoryItem> = emptyList()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<List<PriceRadarEntry>>(emptyList())
    val results: StateFlow<List<PriceRadarEntry>> = _results.asStateFlow()

    suspend fun refreshHistory() {
        cachedHistory = repo.getPriceHistoryItems()
        _results.value = PriceRadarQuery.lookup(_query.value, cachedHistory)
    }

    fun updateQuery(newQuery: String) {
        _query.value = newQuery
        _results.value = PriceRadarQuery.lookup(newQuery, cachedHistory)
    }
}

class MoreViewModel(
    private val repo: MoneyRepository,
    private val backupManager: BackupManager,
    private val bridgeExporter: DormantBridgeExporter,
    private val selectedMonth: MutableStateFlow<YearMonth>,
) {
    constructor(
        repo: MoneyRepository,
        backupManager: BackupManager,
        bridgeExporter: DormantBridgeExporter,
        yearMonth: YearMonth,
    ) : this(repo, backupManager, bridgeExporter, MutableStateFlow(yearMonth))

    val currentMonth: StateFlow<YearMonth> = selectedMonth.asStateFlow()
    val state: Flow<MoreState> = repo.observeMoreState()

    private val _bridgeJsonPreview = MutableStateFlow<String?>(null)
    val bridgeJsonPreview: StateFlow<String?> = _bridgeJsonPreview.asStateFlow()

    suspend fun addAccount(
        name: String,
        kind: AccountKind,
        balanceCents: Long,
        creditLimitCents: Long = 0L,
    ): String {
        val id = "acc_${UUID.randomUUID().toString().take(8)}"
        repo.addAccount(id, name, kind, balanceCents, creditLimitCents)
        return id
    }

    suspend fun updateAccount(
        id: String,
        name: String,
        kind: AccountKind,
        balanceCents: Long,
        creditLimitCents: Long = 0L,
    ) = repo.updateAccount(id, name, kind, balanceCents, creditLimitCents)

    suspend fun renameAccount(id: String, name: String) = repo.renameAccount(id, name)

    suspend fun archiveAccount(id: String) = repo.archiveAccount(id)

    suspend fun addIncome(title: String, amountCents: Long, accountId: String) =
        repo.addIncome(title, amountCents, accountId)

    suspend fun updateIncome(incomeId: Long, title: String, amountCents: Long, accountId: String) =
        repo.updateIncome(incomeId, title, amountCents, accountId)

    suspend fun deleteIncome(incomeId: Long) = repo.deleteIncome(incomeId)

    suspend fun recordTransfer(fromId: String, toId: String, amountCents: Long, note: String = "") =
        repo.recordTransfer(fromId, toId, amountCents, note = note)

    suspend fun deleteTransfer(transferId: Long) = repo.deleteTransfer(transferId)

    suspend fun addObligation(
        title: String,
        category: Category,
        amountCents: Long,
        dueDay: Int,
        accountId: String,
    ) = repo.upsertObligation(0L, title, category, amountCents, dueDay, accountId)

    suspend fun updateObligation(
        id: Long,
        title: String,
        category: Category,
        amountCents: Long,
        dueDay: Int,
        accountId: String,
        settledMonth: YearMonth? = null,
    ) = repo.upsertObligation(id, title, category, amountCents, dueDay, accountId, settledMonth)

    suspend fun deleteObligation(obligationId: Long) = repo.deleteObligation(obligationId)

    suspend fun settleObligation(obligationId: Long, paidFromAccountId: String? = null) =
        repo.settleObligationManually(obligationId, selectedMonth.value, paidFromAccountId)

    suspend fun unsettleObligation(obligationId: Long) =
        repo.unsettleObligation(obligationId, selectedMonth.value)

    suspend fun upsertGoal(id: Long, title: String, allocatedCents: Long, targetCents: Long) =
        repo.upsertGoal(id, title, allocatedCents, targetCents)

    suspend fun contributeToGoal(goalId: Long, deltaCents: Long) =
        repo.contributeToGoal(goalId, deltaCents)

    suspend fun deleteGoal(goalId: Long) = repo.deleteGoal(goalId)

    suspend fun setBiometricEnabled(enabled: Boolean) =
        repo.setMetaFlag(MoneyRepository.META_BIOMETRIC_ENABLED, enabled)

    suspend fun setExpertModeEnabled(enabled: Boolean) =
        repo.setMetaFlag(MoneyRepository.META_EXPERT_MODE, enabled)

    suspend fun exportBackup(format: ExportFormat, targetFile: File): Result<File> =
        backupManager.exportToFile(format, targetFile)

    suspend fun restoreBackup(sourceFile: File): RestoreResult =
        backupManager.restoreFromFile(sourceFile)

    suspend fun loadHiddenBridgePreview() {
        _bridgeJsonPreview.value = bridgeExporter.exportJson(selectedMonth.value)
    }

    fun accountsSummary(accounts: List<AccountRecord>): Long =
        accounts.filter { it.kind == AccountKind.OPERATIONAL }.sumOf { it.balanceCents }
}

fun interface BiometricGate {
    fun authenticate(onSuccess: () -> Unit, onFailure: (String) -> Unit)
}

class BiometricLockController(
    initiallyLocked: Boolean,
    private val gate: BiometricGate,
) {
    private val _isLocked = MutableStateFlow(initiallyLocked)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _pendingShare = MutableStateFlow<Pair<String, String>?>(null)
    val pendingShare: StateFlow<Pair<String, String>?> = _pendingShare.asStateFlow()

    fun lock() {
        _isLocked.value = true
    }

    fun enqueueSharedUri(uriString: String, mimeType: String) {
        _pendingShare.value = uriString to mimeType
    }

    fun consumePendingShare(): Pair<String, String>? {
        val current = _pendingShare.value
        _pendingShare.value = null
        return current
    }

    fun requestUnlock() {
        gate.authenticate(
            onSuccess = {
                _errorMessage.value = null
                _isLocked.value = false
            },
            onFailure = { err ->
                _errorMessage.value = err
            },
        )
    }
}
