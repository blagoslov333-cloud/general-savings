package com.blagoslov333.money.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blagoslov333.money.data.AccountRecord
import com.blagoslov333.money.data.IncomeRecord
import com.blagoslov333.money.data.ManualExpenseRecord
import com.blagoslov333.money.data.TransferRecord
import com.blagoslov333.money.data.UnifiedHistoryEntry
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.CanonicalTaxonomy
import com.blagoslov333.money.domain.Category
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

private fun bgDayOfWeekShort(dow: DayOfWeek): String = when (dow) {
    DayOfWeek.MONDAY -> "Пн"
    DayOfWeek.TUESDAY -> "Вт"
    DayOfWeek.WEDNESDAY -> "Ср"
    DayOfWeek.THURSDAY -> "Чт"
    DayOfWeek.FRIDAY -> "Пт"
    DayOfWeek.SATURDAY -> "Сб"
    DayOfWeek.SUNDAY -> "Нд"
}

@Composable
fun ReceiptsScreen(
    viewModel: ReceiptsViewModel,
    accounts: List<AccountRecord>,
    pendingAmbiguous: CaptureUiEvent.AmbiguousMatchPrompt?,
    onResolveAmbiguous: (CaptureUiEvent.AmbiguousMatchPrompt, Boolean) -> Unit,
    onOpenReinforcedFilter: () -> Unit,
    onOpenStats: () -> Unit,
    onEditExpense: (ManualExpenseRecord) -> Unit,
    onEditIncome: (IncomeRecord) -> Unit,
    onOpenTransferDetail: (TransferRecord) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val history by viewModel.historyState.collectAsState(initial = null)
    val weeklyBuckets by viewModel.weeklyBuckets.collectAsState(initial = emptyList())
    val monthlyBuckets by viewModel.yearMonthlyBuckets.collectAsState(initial = emptyList())
    val expandedId by viewModel.expandedReceiptId.collectAsState()
    val showRawIds by viewModel.showRawPosIds.collectAsState()
    val scope = rememberCoroutineScope()

    var showSearchField by remember { mutableStateOf(false) }
    var deletingReceiptId by remember { mutableStateOf<Long?>(null) }
    var recategorizeItemId by remember { mutableStateOf<Long?>(null) }

    val ui = history ?: return

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Header: < Month > + Search + Reinforced Filter (Screenshot 2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                MonthSwitcherBar(
                    yearMonth = ui.yearMonth,
                    onPrevious = { viewModel.previousMonth() },
                    onNext = { viewModel.nextMonth() },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showSearchField = !showSearchField }) {
                    Icon(Icons.Outlined.Search, contentDescription = "Търси в историята")
                }
                IconButton(onClick = onOpenReinforcedFilter) {
                    if (ui.hasReinforcedFilter) {
                        BadgedBox(badge = { Badge() }) {
                            Icon(Icons.Outlined.FilterList, contentDescription = "Филтър")
                        }
                    } else {
                        Icon(Icons.Outlined.FilterList, contentDescription = "Филтър")
                    }
                }
            }
        }

        // 5-Tab Ledger Selector (Daily / Calendar / Weekly / Monthly / Total — Screenshot 2!)
        PrimaryScrollableTabRow(
            selectedTabIndex = LedgerViewMode.entries.indexOf(ui.ledgerMode),
            edgePadding = 12.dp,
        ) {
            LedgerViewMode.entries.forEach { mode ->
                Tab(
                    selected = ui.ledgerMode == mode,
                    onClick = { viewModel.setLedgerMode(mode) },
                    text = { Text(mode.labelBg, maxLines = 1, softWrap = false) },
                )
            }
        }

        // Sticky 3-Column Income / Expenses / Total strip (Screenshot 2)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.Start) {
                    Text("Приходи", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        EurFormatter.formatEur(ui.totalIncomeCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Разходи", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        EurFormatter.formatEur(ui.totalExpenseCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Нето", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        EurFormatter.formatSignedEur(ui.totalIncomeCents - ui.totalExpenseCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
        HorizontalDivider()

        // Optional Search bar & Active Reinforced Filter banner
        if (showSearchField || ui.searchQuery.isNotBlank()) {
            OutlinedTextField(
                value = ui.searchQuery,
                onValueChange = { viewModel.updateSearch(it) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (ui.searchQuery.isNotBlank()) {
                        IconButton(onClick = { viewModel.updateSearch("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Изчисти")
                        }
                    }
                },
                placeholder = { Text("Търси магазин, артикул, категория, бележка...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        if (ui.hasReinforcedFilter) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val accNames = accounts.filter { it.id in ui.selectedAccountIds }.map { it.name }
                    val catNames = ui.selectedCategories.map { it.labelBg }
                    Text(
                        text = (accNames + catNames).joinToString(", "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { viewModel.clearReinforcedFilters() }) {
                        Text("Изчисти")
                    }
                }
            }
        }

        // Main View Body by LedgerViewMode
        when (ui.ledgerMode) {
            LedgerViewMode.DAILY -> DailyLedgerBody(
                entries = ui.entries,
                activeFilter = ui.filter,
                pendingAmbiguous = pendingAmbiguous,
                expandedReceiptId = expandedId,
                showRawIds = showRawIds,
                onFilterChange = { viewModel.setFilter(it) },
                onResolveAmbiguous = onResolveAmbiguous,
                onToggleReceipt = { viewModel.toggleReceipt(it) },
                onToggleRaw = { viewModel.toggleOriginalPosText(it) },
                onQuickFixCategory = { itemId, cat -> scope.launch { viewModel.fixItemCategory(itemId, cat) } },
                onOpenRecategorize = { recategorizeItemId = it },
                onRequestDeleteReceipt = { deletingReceiptId = it },
                onEditExpense = onEditExpense,
                onEditIncome = onEditIncome,
                onOpenTransfer = onOpenTransferDetail,
            )

            LedgerViewMode.CALENDAR -> CalendarLedgerBody(
                yearMonth = ui.yearMonth,
                entries = ui.entries,
                selectedDay = ui.selectedCalendarDay,
                onSelectDay = { viewModel.selectCalendarDay(it) },
                onEditExpense = onEditExpense,
                onEditIncome = onEditIncome,
                onOpenTransfer = onOpenTransferDetail,
                onOpenReceipt = { id ->
                    viewModel.toggleReceipt(id)
                    viewModel.setLedgerMode(LedgerViewMode.DAILY)
                },
            )

            LedgerViewMode.WEEKLY -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(weeklyBuckets, key = { "week_${it.weekIndex}" }) { wb ->
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "Седмица ${wb.weekIndex} (${wb.startDate.dayOfMonth}.${wb.startDate.monthValue} – ${wb.endDate.dayOfMonth}.${wb.endDate.monthValue})",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    "${wb.entryCount} записа",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "+${EurFormatter.formatEur(wb.incomeCents)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "-${EurFormatter.formatEur(wb.expenseCents)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    EurFormatter.formatSignedEur(wb.netCents),
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }

            LedgerViewMode.MONTHLY -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Text(
                        "Година ${ui.yearMonth.year} • натисни месец за детайли",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(monthlyBuckets, key = { "mon_${it.yearMonth}" }) { mb ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.jumpToMonth(mb.yearMonth) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(EurFormatter.formatMonthBg(mb.yearMonth), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${mb.entryCount} движения",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "+${EurFormatter.formatEur(mb.incomeCents)}  •  -${EurFormatter.formatEur(mb.expenseCents)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                )
                                Text(
                                    "Нето: ${EurFormatter.formatSignedEur(mb.netCents)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = if (mb.netCents >= 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }

            LedgerViewMode.TOTAL -> {
                val opTotal = accounts.filter { it.kind == AccountKind.OPERATIONAL }.sumOf { it.balanceCents }
                val resTotal = accounts.filter { it.kind == AccountKind.RESERVE }.sumOf { it.balanceCents }
                val ccOwed = accounts.filter { it.kind == AccountKind.CREDIT_CARD }.sumOf { it.balanceCents }
                val ccLimit = accounts.filter { it.kind == AccountKind.CREDIT_CARD }.sumOf { it.creditLimitCents }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Обобщение (${EurFormatter.formatMonthBg(ui.yearMonth)})", style = MaterialTheme.typography.titleMedium)
                                SummaryPairRow("Приходи за месеца", EurFormatter.formatEur(ui.totalIncomeCents))
                                SummaryPairRow("Разходи за месеца", EurFormatter.formatEur(ui.totalExpenseCents))
                                SummaryPairRow("Нетен паричен поток", EurFormatter.formatSignedEur(ui.totalIncomeCents - ui.totalExpenseCents))
                                HorizontalDivider()
                                SummaryPairRow("Оперативни сметки", EurFormatter.formatEur(opTotal))
                                SummaryPairRow("Резервен буфер", EurFormatter.formatEur(resTotal))
                                SummaryPairRow("Кредитни карти (дължимо)", EurFormatter.formatEur(ccOwed))
                                if (ccLimit > 0L) {
                                    SummaryPairRow("Наличен кредитен лимит", EurFormatter.formatEur((ccLimit - ccOwed).coerceAtLeast(0L)))
                                }
                                HorizontalDivider()
                                SummaryPairRow("Общ баланс (Net Worth)", EurFormatter.formatEur(opTotal + resTotal - ccOwed), bold = true)
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onOpenStats, modifier = Modifier.weight(1f)) {
                                Text("Графики и активи")
                            }
                            OutlinedButton(onClick = onOpenReinforcedFilter, modifier = Modifier.weight(1f)) {
                                Text("Детайлен филтър")
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    // Dialogs for receipt delete & item recategorize
    deletingReceiptId?.let { rId ->
        AlertDialog(
            onDismissRequest = { deletingReceiptId = null },
            title = { Text("Изтриване на бележка") },
            text = { Text("Бележката ще бъде премахната и сумата ѝ ще се върне в сметката.") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            viewModel.deleteReceipt(rId)
                            onShowMessage("Бележката е изтрита.")
                        }
                        deletingReceiptId = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("Изтрий") }
            },
            dismissButton = { TextButton(onClick = { deletingReceiptId = null }) { Text("Отказ") } },
        )
    }

    recategorizeItemId?.let { itemId ->
        AlertDialog(
            onDismissRequest = { recategorizeItemId = null },
            title = { Text("Избери категория") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CanonicalTaxonomy.ALL_CATEGORIES.forEach { cat ->
                        TextButton(
                            onClick = {
                                scope.launch { viewModel.fixItemCategory(itemId, cat) }
                                recategorizeItemId = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(cat.labelBg, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { recategorizeItemId = null }) { Text("Отказ") } },
        )
    }
}

@Composable
private fun DailyLedgerBody(
    entries: List<UnifiedHistoryEntry>,
    activeFilter: HistoryFilter,
    pendingAmbiguous: CaptureUiEvent.AmbiguousMatchPrompt?,
    expandedReceiptId: Long?,
    showRawIds: Set<Long>,
    onFilterChange: (HistoryFilter) -> Unit,
    onResolveAmbiguous: (CaptureUiEvent.AmbiguousMatchPrompt, Boolean) -> Unit,
    onToggleReceipt: (Long) -> Unit,
    onToggleRaw: (Long) -> Unit,
    onQuickFixCategory: (Long, Category) -> Unit,
    onOpenRecategorize: (Long) -> Unit,
    onRequestDeleteReceipt: (Long) -> Unit,
    onEditExpense: (ManualExpenseRecord) -> Unit,
    onEditIncome: (IncomeRecord) -> Unit,
    onOpenTransfer: (TransferRecord) -> Unit,
) {
    val groupedByDay = remember(entries) { entries.groupBy { it.sortDate } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HistoryFilter.entries, key = { "hf_${it.name}" }) { f ->
                    FilterChip(
                        selected = activeFilter == f,
                        onClick = { onFilterChange(f) },
                        label = { Text(f.labelBg, maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        if (pendingAmbiguous != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Открита е сходна бележка от същия ден", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onResolveAmbiguous(pendingAmbiguous, true) }) { Text("Слей") }
                            OutlinedButton(onClick = { onResolveAmbiguous(pendingAmbiguous, false) }) { Text("Запази отделно") }
                        }
                    }
                }
            }
        }

        if (entries.isEmpty()) {
            item {
                Text(
                    "Няма движения за избрания период.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        // Day-grouped cards (Screenshot 2: Big Day Number + YYYY.MM + DayOfWeek pill + Daily Income/Expense!)
        groupedByDay.forEach { (date, dayEntries) ->
            val dayIncome = dayEntries.filterIsInstance<UnifiedHistoryEntry.IncomeEntry>().sumOf { it.income.amountCents }
            val dayExpense = dayEntries.sumOf {
                when (it) {
                    is UnifiedHistoryEntry.ReceiptEntry -> it.receipt.totalCents
                    is UnifiedHistoryEntry.ExpenseEntry -> it.expense.amountCents
                    else -> 0L
                }
            }

            item(key = "day_hdr_$date") {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        // Day Header Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "%02d".format(date.dayOfMonth),
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                                Column {
                                    Text(
                                        text = "${date.year}.${"%02d".format(date.monthValue)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(4.dp),
                                    ) {
                                        Text(
                                            text = bgDayOfWeekShort(date.dayOfWeek),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = EurFormatter.formatEur(dayIncome),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = EurFormatter.formatEur(dayExpense),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        dayEntries.forEach { entry ->
                            HorizontalDivider()
                            DayEntryRow(
                                entry = entry,
                                isReceiptExpanded = entry is UnifiedHistoryEntry.ReceiptEntry && expandedReceiptId == entry.receipt.id,
                                showRawIds = showRawIds,
                                onToggleReceipt = onToggleReceipt,
                                onToggleRaw = onToggleRaw,
                                onQuickFixCategory = onQuickFixCategory,
                                onOpenRecategorize = onOpenRecategorize,
                                onRequestDeleteReceipt = onRequestDeleteReceipt,
                                onEditExpense = onEditExpense,
                                onEditIncome = onEditIncome,
                                onOpenTransfer = onOpenTransfer,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun DayEntryRow(
    entry: UnifiedHistoryEntry,
    isReceiptExpanded: Boolean,
    showRawIds: Set<Long>,
    onToggleReceipt: (Long) -> Unit,
    onToggleRaw: (Long) -> Unit,
    onQuickFixCategory: (Long, Category) -> Unit,
    onOpenRecategorize: (Long) -> Unit,
    onRequestDeleteReceipt: (Long) -> Unit,
    onEditExpense: (ManualExpenseRecord) -> Unit,
    onEditIncome: (IncomeRecord) -> Unit,
    onOpenTransfer: (TransferRecord) -> Unit,
) {
    when (entry) {
        is UnifiedHistoryEntry.ReceiptEntry -> {
            val rec = entry.receipt
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleReceipt(rec.id) },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(0.34f)) {
                        Text("Касов бон", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${rec.items.size} арт.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(0.42f)) {
                        Text(rec.merchantName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.accountName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        EurFormatter.formatEur(rec.totalCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (isReceiptExpanded) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    rec.items.forEach { item ->
                        val needsReview = item.confidence < 0.75 && !item.manuallyCorrected
                        val showRaw = item.id in showRawIds
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = if (showRaw) item.rawName else item.normalizedName.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    EurFormatter.formatEur(item.lineTotalCents),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AssistChip(
                                    onClick = { onOpenRecategorize(item.id) },
                                    label = { Text(item.category.labelBg) },
                                )
                                TextButton(onClick = { onToggleRaw(item.id) }) {
                                    Text(if (showRaw) "Четим вид" else "Оригинал")
                                }
                            }
                            if (needsReview) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(CanonicalTaxonomy.OFFERS_CATEGORY_GROUPS.take(8), key = { it.name }) { cat ->
                                        AssistChip(
                                            onClick = { onQuickFixCategory(item.id, cat) },
                                            label = { Text(cat.labelBg) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = { onRequestDeleteReceipt(rec.id) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" Изтрий бележка")
                        }
                    }
                }
            }
        }

        is UnifiedHistoryEntry.ExpenseEntry -> {
            val exp = entry.expense
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEditExpense(exp) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(0.34f)) {
                    Text(
                        exp.category.labelBg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(Modifier.weight(0.42f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(exp.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (exp.photoUris.isNotEmpty()) {
                            Icon(Icons.Outlined.Photo, contentDescription = "Прикачена снимка", modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(exp.accountName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    EurFormatter.formatEur(exp.amountCents),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        is UnifiedHistoryEntry.IncomeEntry -> {
            val inc = entry.income
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEditIncome(inc) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Приход", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(0.34f))
                Column(Modifier.weight(0.42f)) {
                    Text(inc.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(inc.accountName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    EurFormatter.formatEur(inc.amountCents),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        is UnifiedHistoryEntry.TransferEntry -> {
            val tr = entry.transfer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenTransfer(tr) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Превод", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.34f))
                Column(Modifier.weight(0.42f)) {
                    Text(
                        tr.note.ifBlank { "${tr.fromAccountName} → ${tr.toAccountName}" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${tr.fromAccountName} → ${tr.toAccountName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    EurFormatter.formatEur(tr.amountCents),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun CalendarLedgerBody(
    yearMonth: YearMonth,
    entries: List<UnifiedHistoryEntry>,
    selectedDay: LocalDate?,
    onSelectDay: (LocalDate) -> Unit,
    onEditExpense: (ManualExpenseRecord) -> Unit,
    onEditIncome: (IncomeRecord) -> Unit,
    onOpenTransfer: (TransferRecord) -> Unit,
    onOpenReceipt: (Long) -> Unit,
) {
    val byDay = remember(entries) { entries.groupBy { it.sortDate } }
    val firstDay = yearMonth.atDay(1)
    val leadingBlanks = (firstDay.dayOfWeek.value - 1).coerceIn(0, 6) // Monday = 0
    val daysInMonth = yearMonth.lengthOfMonth()
    val totalCells = ((leadingBlanks + daysInMonth + 6) / 7) * 7
    val selectedEntries = selectedDay?.let { byDay[it].orEmpty() }.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Day of week header Mon..Sun
        item {
            Row(Modifier.fillMaxWidth()) {
                listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд").forEach { d ->
                    Text(
                        text = d,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Calendar grid rows
        val rows = totalCells / 7
        items(rows) { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (c in 0..6) {
                    val cellIdx = r * 7 + c
                    val dayNum = cellIdx - leadingBlanks + 1
                    if (dayNum in 1..daysInMonth) {
                        val date = yearMonth.atDay(dayNum)
                        val dayItems = byDay[date].orEmpty()
                        val inc = dayItems.filterIsInstance<UnifiedHistoryEntry.IncomeEntry>().sumOf { it.income.amountCents }
                        val exp = dayItems.sumOf {
                            when (it) {
                                is UnifiedHistoryEntry.ReceiptEntry -> it.receipt.totalCents
                                is UnifiedHistoryEntry.ExpenseEntry -> it.expense.amountCents
                                else -> 0L
                            }
                        }
                        val isSelected = selectedDay == date
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp)
                                .clickable { onSelectDay(date) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 0.5.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "$dayNum",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (inc > 0L) {
                                        Text(
                                            text = "+${(inc / 100)}€",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                        )
                                    }
                                    if (exp > 0L) {
                                        Text(
                                            text = "-${(exp / 100)}€",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f).height(62.dp))
                    }
                }
            }
        }

        if (selectedDay != null) {
            item {
                Text(
                    text = "Движения за $selectedDay (${selectedEntries.size} бр.)",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (selectedEntries.isEmpty()) {
                item {
                    Text(
                        "Няма записи за този ден.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(selectedEntries, key = { "cal_${it.stableKey}" }) { entry ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (entry) {
                                    is UnifiedHistoryEntry.ExpenseEntry -> onEditExpense(entry.expense)
                                    is UnifiedHistoryEntry.IncomeEntry -> onEditIncome(entry.income)
                                    is UnifiedHistoryEntry.TransferEntry -> onOpenTransfer(entry.transfer)
                                    is UnifiedHistoryEntry.ReceiptEntry -> onOpenReceipt(entry.receipt.id)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val title = when (entry) {
                                is UnifiedHistoryEntry.ReceiptEntry -> entry.receipt.merchantName
                                is UnifiedHistoryEntry.ExpenseEntry -> entry.expense.title
                                is UnifiedHistoryEntry.IncomeEntry -> entry.income.title
                                is UnifiedHistoryEntry.TransferEntry -> "${entry.transfer.fromAccountName} → ${entry.transfer.toAccountName}"
                            }
                            val amt = when (entry) {
                                is UnifiedHistoryEntry.ReceiptEntry -> "-${EurFormatter.formatEur(entry.receipt.totalCents)}"
                                is UnifiedHistoryEntry.ExpenseEntry -> "-${EurFormatter.formatEur(entry.expense.amountCents)}"
                                is UnifiedHistoryEntry.IncomeEntry -> "+${EurFormatter.formatEur(entry.income.amountCents)}"
                                is UnifiedHistoryEntry.TransferEntry -> EurFormatter.formatEur(entry.transfer.amountCents)
                            }
                            Text(title, style = MaterialTheme.typography.bodyMedium)
                            Text(amt, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

private enum class ReinforcedFilterTab(val labelBg: String) {
    INCOME("ПРИХОДИ"),
    EXPENSES("РАЗХОДИ"),
    ACCOUNT("СМЕТКИ"),
}

/**
 * Reinforced Multi-Facet Filter Screen (Screenshot 3):
 * Safe Android 15 edge-to-edge padding + live circular Income/Expense % rings + multi-checkbox Account & Category tabs.
 */
@Composable
fun ReinforcedFilterScreen(
    viewModel: ReceiptsViewModel,
    accounts: List<AccountRecord>,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val summary by viewModel.reinforcedFilterSummary.collectAsState(initial = null)
    val selectedAccs by viewModel.selectedAccountIds.collectAsState()
    val selectedCats by viewModel.selectedCategories.collectAsState()
    var activeTab by remember { mutableStateOf(ReinforcedFilterTab.ACCOUNT) }

    val ui = summary ?: return

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar with Month switcher & Close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    MonthSwitcherBar(
                        yearMonth = ui.yearMonth,
                        onPrevious = { viewModel.previousMonth() },
                        onNext = { viewModel.nextMonth() },
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "Затвори")
                }
            }

            // Active selection summary banner + Apply button (Screenshot 3)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val activeNames = buildList {
                        accounts.filter { it.id in selectedAccs }.forEach { add(it.name) }
                        selectedCats.forEach { add(it.labelBg) }
                    }
                    Text(
                        text = if (activeNames.isEmpty()) "Всички сметки и категории" else activeNames.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onClose) { Text("Филтрирай") }
                }
            }

            // Dual Circular Progress Rings + Total + Transfer (Screenshot 3!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DonutPercentRing(
                    title = "Приходи",
                    percent = ui.incomePct,
                    matchedCents = ui.matchedIncomeCents,
                    totalCents = ui.totalMonthIncomeCents,
                    ringColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                DonutPercentRing(
                    title = "Разходи",
                    percent = ui.expensePct,
                    matchedCents = ui.matchedExpenseCents,
                    totalCents = ui.totalMonthExpenseCents,
                    ringColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Общо", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        EurFormatter.formatSignedEur(ui.netTotalCents),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "Преводи: ${EurFormatter.formatSignedEur(ui.matchedTransferNetCents)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // 3 Tabs: INCOME | EXPENSES | ACCOUNT (Screenshot 3)
            PrimaryTabRow(selectedTabIndex = ReinforcedFilterTab.entries.indexOf(activeTab)) {
                ReinforcedFilterTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        text = { Text(tab.labelBg, maxLines = 1, softWrap = false) },
                    )
                }
            }

            // Filter Checklists
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    ReinforcedFilterTab.ACCOUNT -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.clearReinforcedFilters() }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = selectedAccs.isEmpty(),
                                        onCheckedChange = { viewModel.clearReinforcedFilters() },
                                    )
                                    Text("Всички сметки", style = MaterialTheme.typography.bodyLarge)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("Приход / Вх.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    Text("Разход / Изх.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            HorizontalDivider()
                        }
                        items(ui.accountStats, key = { "facc_${it.account.id}" }) { stat ->
                            val checked = selectedAccs.isEmpty() || stat.account.id in selectedAccs
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleFilterAccount(stat.account.id) }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { viewModel.toggleFilterAccount(stat.account.id) },
                                    )
                                    Column {
                                        Text(stat.account.name, style = MaterialTheme.typography.bodyLarge)
                                        val kindLabel = when (stat.account.kind) {
                                            AccountKind.OPERATIONAL -> "Оперативна"
                                            AccountKind.CREDIT_CARD -> "Кредитна карта"
                                            AccountKind.RESERVE -> "Резерв"
                                        }
                                        Text(kindLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(EurFormatter.formatEur(stat.incomeCents), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.primary)
                                        Text(EurFormatter.formatEur(stat.transferInCents), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(EurFormatter.formatEur(stat.expenseCents), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.error)
                                        Text(EurFormatter.formatEur(stat.transferOutCents), style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }

                    ReinforcedFilterTab.EXPENSES -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setFilterCategories(emptySet()) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = selectedCats.isEmpty(),
                                    onCheckedChange = { viewModel.setFilterCategories(emptySet()) },
                                )
                                Text("Всички категории разходи", style = MaterialTheme.typography.bodyLarge)
                            }
                            HorizontalDivider()
                        }
                        items(CanonicalTaxonomy.ALL_CATEGORIES, key = { "fcat_${it.name}" }) { cat ->
                            val checked = selectedCats.isEmpty() || cat in selectedCats
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleFilterCategory(cat) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { viewModel.toggleFilterCategory(cat) },
                                )
                                Column {
                                    Text(cat.labelBg, style = MaterialTheme.typography.bodyLarge)
                                    Text(cat.superGroup.labelBg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    ReinforcedFilterTab.INCOME -> {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Приходи за ${EurFormatter.formatMonthBg(ui.yearMonth)}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Показани: ${EurFormatter.formatEur(ui.matchedIncomeCents)} от общо ${EurFormatter.formatEur(ui.totalMonthIncomeCents)} (${ui.incomePct}%)",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        "Филтрирай приходите по конкретни сметки от таб „СМЕТКИ“.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom action bar cleanly above navigation bar
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.clearReinforcedFilters() },
                    modifier = Modifier.weight(1f),
                ) { Text("Изчисти") }
                Button(
                    onClick = onClose,
                    modifier = Modifier.weight(1f),
                ) { Text("Приложи") }
            }
        }
    }
}

@Composable
private fun SummaryPairRow(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = (if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                .copy(fontFeatureSettings = "tnum"),
        )
    }
}
