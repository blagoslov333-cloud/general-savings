package com.blagoslov333.money.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blagoslov333.money.data.AccountRecord
import com.blagoslov333.money.data.BudgetState
import com.blagoslov333.money.data.CategorySpendRecord
import com.blagoslov333.money.data.DuplicateResolution
import com.blagoslov333.money.data.ExportFormat
import com.blagoslov333.money.data.IncomeRecord
import com.blagoslov333.money.data.ManualExpenseRecord
import com.blagoslov333.money.data.MoreState
import com.blagoslov333.money.data.TransferRecord
import com.blagoslov333.money.data.UnifiedHistoryEntry
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.ObligationMatcher
import com.blagoslov333.money.domain.SavingsGoal
import com.blagoslov333.money.domain.ScheduledObligation
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth

enum class AppTab(val labelBg: String) {
    TODAY("Днес"),
    BUDGET("Бюджет"),
    RECEIPTS("Бележки"),
    MORE("Още"),
}

const val DESC_FAB_MAIN = "Добави разход или бележка"
const val DESC_ACTION_CAMERA = "Снимай касов бон"
const val DESC_ACTION_ATTACH = "Прикачи PDF или файл"
const val DESC_ACTION_ROCKET = "Бърз разход без бележка"

@Composable
fun MonthSwitcherBar(
    yearMonth: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "Предишен месец")
            }
            Text(
                text = EurFormatter.formatMonthBg(yearMonth),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = onNext) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Следващ месец")
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun BiometricLockScreen(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Заключено",
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "General Savings е заключено",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Отключи с биометрия или ПИН на телефона.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onUnlockClick) {
                Text("Отключи")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onFinished: () -> Unit,
) {
    val step by viewModel.step.collectAsState()
    val scope = rememberCoroutineScope()

    var cardInput by remember { mutableStateOf("") }
    var cashInput by remember { mutableStateOf("") }
    var reserveInput by remember { mutableStateOf("") }
    var includeCreditCard by remember { mutableStateOf(false) }
    var ccLimitInput by remember { mutableStateOf("") }
    var ccOwedInput by remember { mutableStateOf("0.00") }

    val draftObligations = remember { mutableStateListOf<OnboardingObligationDraft>() }
    var billTitle by remember { mutableStateOf("") }
    var billAmount by remember { mutableStateOf("") }
    var billDueDay by remember { mutableStateOf("15") }
    var billCategory by remember { mutableStateOf(Category.BILLS_AND_RENT) }

    val billPresets = listOf(
        "Наем" to Category.BILLS_AND_RENT,
        "Ток" to Category.BILLS_AND_RENT,
        "Вода" to Category.BILLS_AND_RENT,
        "Интернет" to Category.SUBSCRIPTIONS_SERVICES,
        "Телефон" to Category.SUBSCRIPTIONS_SERVICES,
        "Кредит" to Category.BILLS_AND_RENT,
        "Застраховка" to Category.BILLS_AND_RENT,
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "General Savings • Стъпка $step от 3",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            when (step) {
                1 -> {
                    Text("Твоите сметки (EUR)", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Въведи реалните си наличности. Всичко може да се редактира, добавя или трие по всяко време.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = cardInput,
                        onValueChange = { cardInput = it },
                        label = { Text("Основна дебитна карта (€)") },
                        placeholder = { Text("напр. 1200.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cashInput,
                        onValueChange = { cashInput = it },
                        label = { Text("В брой (€) — по избор") },
                        placeholder = { Text("напр. 150.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = reserveInput,
                        onValueChange = { reserveInput = it },
                        label = { Text("Резервен буфер (€) — по избор") },
                        placeholder = { Text("напр. 2000.00") },
                        supportingText = { Text("Пази се отделно и не влиза в сумата за харчене.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Имам кредитна карта", style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = includeCreditCard, onCheckedChange = { includeCreditCard = it })
                    }
                    if (includeCreditCard) {
                        OutlinedTextField(
                            value = ccLimitInput,
                            onValueChange = { ccLimitInput = it },
                            label = { Text("Кредитен лимит (€)") },
                            placeholder = { Text("напр. 1500.00") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = ccOwedInput,
                            onValueChange = { ccOwedInput = it },
                            label = { Text("Изхарчено / Дължимо сега (€)") },
                            supportingText = { Text("Остави 0.00, ако картата е пълна и не дължиш нищо.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { viewModel.nextStep() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Напред")
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                viewModel.completeWithSampleData()
                                onFinished()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Разгледай с примерни данни")
                    }
                }

                2 -> {
                    Text("Месечни постоянни сметки", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Добави само реалните си сметки (наем, ток, вода, телефон, кредит и др.). Неплатените за месеца се заделят автоматично.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        billPresets.forEach { (presetTitle, presetCat) ->
                            AssistChip(
                                onClick = {
                                    billTitle = presetTitle
                                    billCategory = presetCat
                                },
                                label = { Text("+ $presetTitle", maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = billTitle,
                                onValueChange = { billTitle = it },
                                label = { Text("Име на сметката") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = billAmount,
                                    onValueChange = { billAmount = it },
                                    label = { Text("Сума (€)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f),
                                )
                                OutlinedTextField(
                                    value = billDueDay,
                                    onValueChange = { billDueDay = it.filter { c -> c.isDigit() }.take(2) },
                                    label = { Text("Ден") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(0.9f),
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    val cents = EurFormatter.parseEurInputToCents(billAmount)
                                    val day = (billDueDay.toIntOrNull() ?: 15).coerceIn(1, 31)
                                    if (billTitle.isNotBlank() && cents != null && cents > 0L) {
                                        draftObligations.add(
                                            OnboardingObligationDraft(
                                                title = billTitle.trim(),
                                                amountCents = cents,
                                                dueDay = day,
                                                category = billCategory,
                                            ),
                                        )
                                        billTitle = ""
                                        billAmount = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Добави към списъка") }
                        }
                    }
                    if (draftObligations.isNotEmpty()) {
                        draftObligations.forEach { item ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            "${EurFormatter.formatEur(item.amountCents)} • падеж ${item.dueDay}-о число",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { draftObligations.remove(item) }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Премахни")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { viewModel.prevStep() }, modifier = Modifier.weight(1f)) {
                            Text("Назад")
                        }
                        Button(onClick = { viewModel.nextStep() }, modifier = Modifier.weight(1f)) {
                            Text("Напред")
                        }
                    }
                }

                else -> {
                    val cardC = EurFormatter.parseSignedEurInputToCents(cardInput) ?: 0L
                    val cashC = EurFormatter.parseEurInputToCents(cashInput) ?: 0L
                    val resC = EurFormatter.parseEurInputToCents(reserveInput) ?: 0L
                    val ccLimC = if (includeCreditCard) EurFormatter.parseEurInputToCents(ccLimitInput) ?: 0L else 0L
                    val ccOwedC = if (includeCreditCard) EurFormatter.parseEurInputToCents(ccOwedInput) ?: 0L else 0L
                    val billsC = draftObligations.sumOf { it.amountCents }
                    val previewSafe = cardC + cashC - ccOwedC - billsC

                    Text("Готов за старт", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Всичко остава 100% локално на телефона ти — без интернет права и без измислени бюджети.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Преглед на сметката", style = MaterialTheme.typography.titleMedium)
                            LedgerLineRow("Оперативни (Карта + В брой)", cardC + cashC, signed = false)
                            if (includeCreditCard) {
                                LedgerLineRow("Дължимо по кредитна карта", -ccOwedC, signed = true)
                                Text(
                                    "Наличен кредитен лимит: ${EurFormatter.formatEur((ccLimC - ccOwedC).coerceAtLeast(0L))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (billsC > 0L) {
                                LedgerLineRow("Предстоящи сметки (${draftObligations.size} бр.)", -billsC, signed = true)
                            }
                            HorizontalDivider()
                            LedgerLineRow("Свободни за харчене", previewSafe, signed = false, bold = true)
                            if (resC > 0L) {
                                Text(
                                    "Отделен резервен буфер: ${EurFormatter.formatEur(resC)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { viewModel.prevStep() }, modifier = Modifier.weight(1f)) {
                            Text("Назад")
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    viewModel.completeWithRealData(
                                        cardBalanceCents = cardC,
                                        cashBalanceCents = cashC,
                                        reserveBalanceCents = resC,
                                        obligations = draftObligations.map { Triple(it.title, it.amountCents, it.dueDay) },
                                        creditCardLimitCents = ccLimC,
                                        creditCardOwedCents = ccOwedC,
                                        obligationCategories = draftObligations.associate { it.title to it.category },
                                    )
                                    onFinished()
                                }
                            },
                            modifier = Modifier.weight(1.5f),
                        ) {
                            Text("Започни с моите данни")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerLineRow(
    label: String,
    cents: Long,
    signed: Boolean,
    bold: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (signed) EurFormatter.formatSignedEur(cents) else EurFormatter.formatEur(cents),
            style = (if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                .copy(fontFeatureSettings = "tnum"),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyAppScaffold(
    todayVm: TodayViewModel,
    budgetVm: BudgetViewModel,
    receiptsVm: ReceiptsViewModel,
    radarVm: RadarViewModel,
    analyticsVm: AnalyticsViewModel,
    moreVm: MoreViewModel,
    captureVm: CaptureViewModel,
    exportDir: File,
    onRequestCameraCapture: () -> Unit,
    onRequestFilePicker: () -> Unit,
    onRequestPhotoForTransaction: ((String) -> Unit) -> Unit = {},
    onRequestRestoreBackup: () -> Unit = {},
    onBiometricToggleChanged: (Boolean) -> Unit,
) {
    var activeTab by remember { mutableStateOf(AppTab.TODAY) }
    var showRadarScreen by remember { mutableStateOf(false) }
    var showStatsScreen by remember { mutableStateOf(false) }
    var showReinforcedFilter by remember { mutableStateOf(false) }
    var showIntegrationsScreen by remember { mutableStateOf(false) }
    var pendingAmbiguous by remember { mutableStateOf<CaptureUiEvent.AmbiguousMatchPrompt?>(null) }

    var editingAccount by remember { mutableStateOf<AccountRecord?>(null) }
    var showAddAccountGlobal by remember { mutableStateOf(false) }
    var transferInitialFromId by remember { mutableStateOf<String?>(null) }
    var showTransferGlobal by remember { mutableStateOf(false) }
    var settlingObligation by remember { mutableStateOf<ScheduledObligation?>(null) }
    var showAddObligationGlobal by remember { mutableStateOf(false) }
    var editingObligationGlobal by remember { mutableStateOf<ScheduledObligation?>(null) }
    var showAddIncomeGlobal by remember { mutableStateOf(false) }
    var editingIncomeGlobal by remember { mutableStateOf<IncomeRecord?>(null) }
    var showAddGoalGlobal by remember { mutableStateOf(false) }
    var editingGoalGlobal by remember { mutableStateOf<SavingsGoal?>(null) }
    var editingExpenseGlobal by remember { mutableStateOf<ManualExpenseRecord?>(null) }
    var selectedTransferGlobal by remember { mutableStateOf<TransferRecord?>(null) }

    val moreState by moreVm.state.collectAsState(initial = null)
    val allAccounts = moreState?.accounts ?: emptyList()

    val fabExpanded by captureVm.fabExpanded.collectAsState()
    val quickExpenseOpen by captureVm.quickExpenseOpen.collectAsState()
    val statusBanner by captureVm.statusBanner.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(captureVm) {
        captureVm.events.collect { event ->
            when (event) {
                is CaptureUiEvent.ToastMessage -> snackbarHostState.showSnackbar(event.message)
                is CaptureUiEvent.OpenManualFallback -> {
                    captureVm.openQuickExpense()
                    snackbarHostState.showSnackbar(event.reason)
                }
                is CaptureUiEvent.AmbiguousMatchPrompt -> pendingAmbiguous = event
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = activeTab == AppTab.TODAY && !showRadarScreen && !showStatsScreen && !showIntegrationsScreen,
                        onClick = { showRadarScreen = false; showStatsScreen = false; showIntegrationsScreen = false; activeTab = AppTab.TODAY },
                        icon = { Icon(Icons.Outlined.Home, contentDescription = AppTab.TODAY.labelBg) },
                        label = { Text(AppTab.TODAY.labelBg) },
                    )
                    NavigationBarItem(
                        selected = activeTab == AppTab.BUDGET && !showRadarScreen && !showStatsScreen && !showIntegrationsScreen,
                        onClick = { showRadarScreen = false; showStatsScreen = false; showIntegrationsScreen = false; activeTab = AppTab.BUDGET },
                        icon = { Icon(Icons.Outlined.PieChart, contentDescription = AppTab.BUDGET.labelBg) },
                        label = { Text(AppTab.BUDGET.labelBg) },
                    )
                    NavigationBarItem(
                        selected = activeTab == AppTab.RECEIPTS && !showRadarScreen && !showStatsScreen && !showIntegrationsScreen,
                        onClick = { showRadarScreen = false; showStatsScreen = false; showIntegrationsScreen = false; activeTab = AppTab.RECEIPTS },
                        icon = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = AppTab.RECEIPTS.labelBg) },
                        label = { Text(AppTab.RECEIPTS.labelBg) },
                    )
                    NavigationBarItem(
                        selected = activeTab == AppTab.MORE || showRadarScreen || showStatsScreen || showIntegrationsScreen,
                        onClick = { showRadarScreen = false; showStatsScreen = false; showIntegrationsScreen = false; activeTab = AppTab.MORE },
                        icon = { Icon(Icons.Outlined.MoreHoriz, contentDescription = AppTab.MORE.labelBg) },
                        label = { Text(AppTab.MORE.labelBg) },
                    )
                }
            },
            floatingActionButton = {
                // Minimal 3-Icon '+' FAB Dock — strictly 3 stock Material Icons with ZERO body text!
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (fabExpanded) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            FilledTonalIconButton(
                                onClick = { captureVm.closeFabDock(); onRequestCameraCapture() },
                                modifier = Modifier
                                    .size(52.dp)
                                    .semantics { contentDescription = DESC_ACTION_CAMERA },
                            ) {
                                Icon(Icons.Outlined.PhotoCamera, contentDescription = DESC_ACTION_CAMERA)
                            }
                            FilledTonalIconButton(
                                onClick = { captureVm.closeFabDock(); onRequestFilePicker() },
                                modifier = Modifier
                                    .size(52.dp)
                                    .semantics { contentDescription = DESC_ACTION_ATTACH },
                            ) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = DESC_ACTION_ATTACH)
                            }
                            FilledTonalIconButton(
                                onClick = { captureVm.openQuickExpense() },
                                modifier = Modifier
                                    .size(52.dp)
                                    .semantics { contentDescription = DESC_ACTION_ROCKET },
                            ) {
                                Icon(Icons.Outlined.RocketLaunch, contentDescription = DESC_ACTION_ROCKET)
                            }
                        }
                    }
                    FloatingActionButton(
                        onClick = { captureVm.toggleFabDock() },
                        modifier = Modifier.semantics { contentDescription = DESC_FAB_MAIN },
                    ) {
                        Icon(
                            imageVector = if (fabExpanded) Icons.Outlined.Close else Icons.Outlined.Add,
                            contentDescription = DESC_FAB_MAIN,
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Column(Modifier.fillMaxSize()) {
                    if (!statusBanner.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = statusBanner!!,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    when {
                        showRadarScreen -> RadarScreen(
                            viewModel = radarVm,
                            onBack = { showRadarScreen = false },
                        )
                        showStatsScreen -> StatsScreen(
                            viewModel = analyticsVm,
                            onCategoryClick = { cat ->
                                receiptsVm.setFilterCategories(setOf(cat))
                                receiptsVm.setLedgerMode(LedgerViewMode.DAILY)
                                showStatsScreen = false
                                activeTab = AppTab.RECEIPTS
                            },
                            onBack = { showStatsScreen = false },
                        )
                        showIntegrationsScreen -> HiddenBridgeScreen(
                            viewModel = moreVm,
                            onBack = { showIntegrationsScreen = false },
                        )
                        activeTab == AppTab.TODAY -> TodayScreen(
                            viewModel = todayVm,
                            onOpenReview = { activeTab = AppTab.RECEIPTS },
                            onOpenHistory = { activeTab = AppTab.RECEIPTS },
                            onOpenStats = { showStatsScreen = true },
                            onOpenReceipt = { id ->
                                receiptsVm.toggleReceipt(id)
                                activeTab = AppTab.RECEIPTS
                            },
                            onEditAccount = { acc -> editingAccount = acc },
                            onAddAccount = { showAddAccountGlobal = true },
                            onPayObligation = { obl -> settlingObligation = obl },
                        )
                        activeTab == AppTab.BUDGET -> BudgetScreen(
                            viewModel = budgetVm,
                            onOpenStats = { showStatsScreen = true },
                        )
                        activeTab == AppTab.RECEIPTS -> ReceiptsScreen(
                            viewModel = receiptsVm,
                            accounts = allAccounts,
                            pendingAmbiguous = pendingAmbiguous,
                            onResolveAmbiguous = { prompt, merge ->
                                pendingAmbiguous = null
                                scope.launch {
                                    val res = if (merge && prompt.candidateIds.isNotEmpty()) {
                                        DuplicateResolution.MERGE_INTO(prompt.candidateIds.first())
                                    } else {
                                        DuplicateResolution.KEEP_SEPARATE
                                    }
                                    captureVm.handleSharedUri(prompt.uriString, prompt.mimeType, resolution = res)
                                }
                            },
                            onOpenReinforcedFilter = { showReinforcedFilter = true },
                            onOpenStats = { showStatsScreen = true },
                            onEditExpense = { editingExpenseGlobal = it },
                            onEditIncome = { editingIncomeGlobal = it },
                            onOpenTransferDetail = { selectedTransferGlobal = it },
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                        activeTab == AppTab.MORE -> MoreScreen(
                            viewModel = moreVm,
                            exportDir = exportDir,
                            onOpenRadar = { showRadarScreen = true },
                            onOpenAnalytics = { showStatsScreen = true },
                            onOpenHiddenIntegrations = { showIntegrationsScreen = true },
                            onEditAccount = { acc -> editingAccount = acc },
                            onAddAccount = { showAddAccountGlobal = true },
                            onOpenTransfer = { fromId ->
                                transferInitialFromId = fromId
                                showTransferGlobal = true
                            },
                            onPayObligation = { obl -> settlingObligation = obl },
                            onAddObligation = { showAddObligationGlobal = true },
                            onEditObligation = { editingObligationGlobal = it },
                            onAddIncome = { showAddIncomeGlobal = true },
                            onEditIncome = { editingIncomeGlobal = it },
                            onAddGoal = { showAddGoalGlobal = true },
                            onEditGoal = { editingGoalGlobal = it },
                            onRequestRestoreBackup = onRequestRestoreBackup,
                            onBiometricToggleChanged = onBiometricToggleChanged,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                    }
                }
            }
        }

        // Full-Screen Edge-to-Edge Safe Overlays rendered cleanly on top of Scaffold
        if (showReinforcedFilter) {
            ReinforcedFilterScreen(
                viewModel = receiptsVm,
                accounts = allAccounts,
                onClose = { showReinforcedFilter = false },
            )
        }

        if (quickExpenseOpen) {
            QuickEntrySheetContent(
                accounts = allAccounts,
                onRequestAttachPhoto = onRequestPhotoForTransaction,
                onConfirmExpense = { cents, category, accId, title, note, date, photos ->
                    scope.launch { captureVm.recordQuickExpense(cents, category, accId, title, note, date, photos) }
                },
                onConfirmIncome = { title, cents, accId, date ->
                    scope.launch { captureVm.recordQuickIncome(title, cents, accId, date) }
                },
                onConfirmTransfer = { fromId, toId, cents, note, date ->
                    scope.launch { captureVm.recordQuickTransfer(fromId, toId, cents, note, date) }
                },
                onCancel = { captureVm.closeQuickExpense() },
            )
        }

        if (showAddAccountGlobal) {
            AccountFormDialog(
                existing = null,
                onSave = { name, kind, balCents, limitCents ->
                    scope.launch {
                        moreVm.addAccount(name, kind, balCents, limitCents)
                        snackbarHostState.showSnackbar("Сметката „$name“ е добавена.")
                    }
                    showAddAccountGlobal = false
                },
                onDismiss = { showAddAccountGlobal = false },
            )
        }

        editingAccount?.let { acc ->
            AccountFormDialog(
                existing = acc,
                onSave = { name, kind, balCents, limitCents ->
                    scope.launch {
                        moreVm.updateAccount(acc.id, name, kind, balCents, limitCents)
                        snackbarHostState.showSnackbar("Сметката „$name“ е обновена.")
                    }
                    editingAccount = null
                },
                onDelete = { accId ->
                    scope.launch {
                        moreVm.archiveAccount(accId)
                        snackbarHostState.showSnackbar("Сметката „${acc.name}“ е премахната.")
                    }
                    editingAccount = null
                },
                onStartTransferFrom = { accId ->
                    editingAccount = null
                    transferInitialFromId = accId
                    showTransferGlobal = true
                },
                onDismiss = { editingAccount = null },
            )
        }

        if (showTransferGlobal) {
            TransferDialog(
                accounts = allAccounts,
                initialFromId = transferInitialFromId,
                onConfirm = { fromId, toId, cents, note ->
                    scope.launch {
                        moreVm.recordTransfer(fromId, toId, cents, note)
                        snackbarHostState.showSnackbar("Преведени ${EurFormatter.formatEur(cents)}.")
                    }
                    showTransferGlobal = false
                },
                onDismiss = { showTransferGlobal = false },
            )
        }

        settlingObligation?.let { obl ->
            SettleObligationDialog(
                obligation = obl,
                accounts = allAccounts,
                onConfirm = { paidFromId ->
                    scope.launch {
                        moreVm.settleObligation(obl.id, paidFromId)
                        snackbarHostState.showSnackbar("„${obl.title}“ е отбелязана като платена.")
                    }
                    settlingObligation = null
                },
                onDismiss = { settlingObligation = null },
            )
        }

        if (showAddObligationGlobal) {
            ObligationFormDialog(
                accounts = allAccounts,
                existing = null,
                onSave = { title, cat, cents, day, accId ->
                    scope.launch {
                        moreVm.addObligation(title, cat, cents, day, accId)
                        snackbarHostState.showSnackbar("Добавена постоянна сметка „$title“.")
                    }
                    showAddObligationGlobal = false
                },
                onDismiss = { showAddObligationGlobal = false },
            )
        }

        editingObligationGlobal?.let { obl ->
            ObligationFormDialog(
                accounts = allAccounts,
                existing = obl,
                onSave = { title, cat, cents, day, accId ->
                    scope.launch {
                        moreVm.updateObligation(obl.id, title, cat, cents, day, accId, obl.settledMonth)
                        snackbarHostState.showSnackbar("Постоянната сметка е обновена.")
                    }
                    editingObligationGlobal = null
                },
                onDelete = { id ->
                    scope.launch {
                        moreVm.deleteObligation(id)
                        snackbarHostState.showSnackbar("Постоянната сметка е изтрита.")
                    }
                    editingObligationGlobal = null
                },
                onDismiss = { editingObligationGlobal = null },
            )
        }

        if (showAddIncomeGlobal) {
            IncomeFormDialog(
                accounts = allAccounts,
                existing = null,
                onSave = { title, cents, accId ->
                    scope.launch {
                        moreVm.addIncome(title, cents, accId)
                        snackbarHostState.showSnackbar("Приходът „$title“ е добавен.")
                    }
                    showAddIncomeGlobal = false
                },
                onDismiss = { showAddIncomeGlobal = false },
            )
        }

        editingIncomeGlobal?.let { inc ->
            IncomeFormDialog(
                accounts = allAccounts,
                existing = inc,
                onSave = { title, cents, accId ->
                    scope.launch {
                        moreVm.updateIncome(inc.id, title, cents, accId)
                        snackbarHostState.showSnackbar("Приходът е обновен.")
                    }
                    editingIncomeGlobal = null
                },
                onDelete = { id ->
                    scope.launch {
                        moreVm.deleteIncome(id)
                        snackbarHostState.showSnackbar("Приходът е изтрит.")
                    }
                    editingIncomeGlobal = null
                },
                onDismiss = { editingIncomeGlobal = null },
            )
        }

        if (showAddGoalGlobal) {
            GoalFormDialog(
                existing = null,
                onSave = { _, title, alloc, target ->
                    scope.launch {
                        moreVm.upsertGoal(0L, title, alloc, target)
                        snackbarHostState.showSnackbar("Създадена е цел „$title“.")
                    }
                    showAddGoalGlobal = false
                },
                onDismiss = { showAddGoalGlobal = false },
            )
        }

        editingGoalGlobal?.let { goal ->
            GoalFormDialog(
                existing = goal,
                onSave = { id, title, alloc, target ->
                    scope.launch {
                        moreVm.upsertGoal(id, title, alloc, target)
                        snackbarHostState.showSnackbar("Целта е обновена.")
                    }
                    editingGoalGlobal = null
                },
                onContribute = { gId, delta ->
                    scope.launch {
                        moreVm.contributeToGoal(gId, delta)
                        snackbarHostState.showSnackbar("Заделената сума по целта е обновена.")
                    }
                    editingGoalGlobal = null
                },
                onDelete = { gId ->
                    scope.launch {
                        moreVm.deleteGoal(gId)
                        snackbarHostState.showSnackbar("Целта е изтрита.")
                    }
                    editingGoalGlobal = null
                },
                onDismiss = { editingGoalGlobal = null },
            )
        }

        editingExpenseGlobal?.let { exp ->
            EditManualExpenseDialog(
                expense = exp,
                accounts = allAccounts,
                onRequestAttachPhoto = onRequestPhotoForTransaction,
                onSave = { title, cat, cents, accId, note, date, photos ->
                    scope.launch {
                        receiptsVm.updateManualExpense(exp.id, title, cat, cents, accId, note, date, photos)
                        snackbarHostState.showSnackbar("Разходът е обновен.")
                    }
                    editingExpenseGlobal = null
                },
                onDelete = {
                    scope.launch {
                        receiptsVm.deleteManualExpense(exp.id)
                        snackbarHostState.showSnackbar("Разходът е изтрит и сумата е върната.")
                    }
                    editingExpenseGlobal = null
                },
                onDismiss = { editingExpenseGlobal = null },
            )
        }

        selectedTransferGlobal?.let { tr ->
            TransferDetailDialog(
                transfer = tr,
                onDelete = {
                    scope.launch {
                        receiptsVm.deleteTransfer(tr.id)
                        snackbarHostState.showSnackbar("Преводът е отменен и балансите са възстановени.")
                    }
                    selectedTransferGlobal = null
                },
                onDismiss = { selectedTransferGlobal = null },
            )
        }
    }
}

@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenReview: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenReceipt: (Long) -> Unit,
    onEditAccount: (AccountRecord) -> Unit,
    onAddAccount: () -> Unit,
    onPayObligation: (ScheduledObligation) -> Unit,
) {
    val state by viewModel.state.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var showFormulaBreakdown by remember { mutableStateOf(false) }
    val ui = state ?: return

    val totalCreditLimit = ui.accounts
        .filter { it.kind == AccountKind.CREDIT_CARD }
        .sumOf { it.creditLimitCents }
    val totalCreditAvailable = ui.accounts
        .filter { it.kind == AccountKind.CREDIT_CARD }
        .sumOf { it.availableCreditCents }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            MonthSwitcherBar(
                yearMonth = ui.yearMonth,
                onPrevious = { viewModel.previousMonth() },
                onNext = { viewModel.nextMonth() },
                trailing = {
                    IconButton(onClick = onOpenStats) {
                        Icon(Icons.Outlined.BarChart, contentDescription = "Графики и статистика")
                    }
                },
            )
        }

        if (ui.hasSampleData) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Примерни данни", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { scope.launch { viewModel.clearSampleData() } }) {
                            Text("Изчисти примерните")
                        }
                    }
                }
            }
        }

        // Centered Safe-to-Spend EUR-only hero with tap-to-inspect transparent accounting formula
        item {
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showFormulaBreakdown = !showFormulaBreakdown },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Свободни за харчене",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = ui.safeToSpendFormatted,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${ui.dailyPaceFormatted} • за оставащите ${ui.summary.remainingDaysInclusive} дни от месеца",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (ui.deficitFormatted != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(
                                text = ui.deficitFormatted,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    val barColor = when (ui.paceStatus) {
                        PaceStatus.ON_TRACK -> MaterialTheme.colorScheme.primary
                        PaceStatus.APPROACHING -> MaterialTheme.colorScheme.tertiary
                        PaceStatus.OVER_PACE -> MaterialTheme.colorScheme.error
                    }
                    LinearProgressIndicator(
                        progress = { ui.monthPaceRatio.coerceIn(0f, 1f) },
                        color = barColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (showFormulaBreakdown) "Скрий сметката" else "Как е изчислено?",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = if (showFormulaBreakdown) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (showFormulaBreakdown) {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LedgerLineRow("Налични (Карти и в брой)", ui.summary.operationalTotalCents, signed = false)
                            if (ui.summary.creditCardUnpaidCents > 0L || totalCreditLimit > 0L) {
                                LedgerLineRow("Дължимо по кредитни карти", -ui.summary.creditCardUnpaidCents, signed = true)
                                if (totalCreditLimit > 0L) {
                                    Text(
                                        "Наличен кредитен лимит: ${EurFormatter.formatEur(totalCreditAvailable)} от ${EurFormatter.formatEur(totalCreditLimit)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            LedgerLineRow("Неплатени сметки за месеца", -ui.summary.unpaidObligationsCents, signed = true)
                            LedgerLineRow("Заделени за цели", -ui.summary.goalsAllocatedCents, signed = true)
                            HorizontalDivider()
                            LedgerLineRow("= Свободни за харчене", ui.summary.safeToSpendCents, signed = false, bold = true)
                            if (ui.summary.reserveTotalCents > 0L) {
                                Text(
                                    "Отделен резервен буфер: ${EurFormatter.formatEur(ui.summary.reserveTotalCents)} (не влиза в сумата за харчене)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Monthly Cash-Flow summary (tap opens Pie & Asset Charts!)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenStats() },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text("Приходи", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            EurFormatter.formatEur(ui.cashFlow.totalIncomeCents),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Разходи", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            EurFormatter.formatEur(ui.cashFlow.totalExpenseCents),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Нето • Графики ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(
                            EurFormatter.formatSignedEur(ui.cashFlow.netFlowCents),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = if (ui.cashFlow.netFlowCents >= 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        // Interactive Accounts Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Сметки", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onAddAccount) { Text("+ Сметка") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ui.accounts, key = { "today_acc_${it.id}" }) { acc ->
                    ElevatedCard(
                        modifier = Modifier
                            .widthIn(min = 152.dp, max = 210.dp)
                            .clickable { onEditAccount(acc) },
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = acc.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            when (acc.kind) {
                                AccountKind.CREDIT_CARD -> {
                                    Text(
                                        text = if (acc.creditLimitCents > 0L) {
                                            "Налични: ${EurFormatter.formatEur(acc.availableCreditCents)}"
                                        } else {
                                            "Кредитна карта"
                                        },
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Дължимо: ${EurFormatter.formatEur(acc.balanceCents)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = if (acc.balanceCents > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                AccountKind.RESERVE -> {
                                    Text(
                                        text = EurFormatter.formatEur(acc.balanceCents),
                                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        text = "Резервен буфер",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                AccountKind.OPERATIONAL -> {
                                    Text(
                                        text = EurFormatter.formatEur(acc.balanceCents),
                                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        text = "Оперативна",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Conditional 1-tap Review card
        if (ui.pendingReviewCount > 0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenReview() },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${ui.pendingReviewCount} артикул(а) за бърз преглед",
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Прегледай",
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        // Upcoming Unpaid Bills right on Today
        if (ui.unpaidObligations.isNotEmpty()) {
            item {
                Text("Предстоящи сметки този месец", style = MaterialTheme.typography.titleMedium)
            }
            items(ui.unpaidObligations.take(3), key = { "today_obl_${it.id}" }) { obl ->
                val due = ObligationMatcher.effectiveDueDate(obl.dueDay, ui.yearMonth)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(obl.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Падеж $due • ${EurFormatter.formatEur(obl.amountCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(onClick = { onPayObligation(obl) }) {
                            Text("Плати")
                        }
                    }
                }
            }
        }

        // Real Spending Rhythm
        if (ui.topSuperGroups.isNotEmpty()) {
            item {
                Text("Ритъм на разходите", style = MaterialTheme.typography.titleMedium)
            }
            items(ui.topSuperGroups, key = { "today_sg_${it.superGroup.name}" }) { sg ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(sg.superGroup.labelBg, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = if (sg.hasLimit) {
                                    "${EurFormatter.formatEur(sg.spentCents)} / ${EurFormatter.formatEur(sg.limitCents)}"
                                } else {
                                    EurFormatter.formatEur(sg.spentCents)
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        if (sg.hasLimit) {
                            LinearProgressIndicator(
                                progress = { sg.spentRatio.toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        // Last 5 Movements
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Последни движения", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenHistory) { Text("Виж всички") }
            }
        }
        if (ui.recentActivity.isEmpty()) {
            item {
                Text(
                    "Още нямаш записани движения — натисни + долу вдясно за бележка, PDF, разход, приход или превод.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(ui.recentActivity, key = { "recent_${it.stableKey}" }) { entry ->
                CompactActivityRow(
                    entry = entry,
                    onClick = {
                        if (entry is UnifiedHistoryEntry.ReceiptEntry) {
                            onOpenReceipt(entry.receipt.id)
                        } else {
                            onOpenHistory()
                        }
                    },
                )
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun CompactActivityRow(
    entry: UnifiedHistoryEntry,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (entry) {
                is UnifiedHistoryEntry.ReceiptEntry -> {
                    Column(Modifier.weight(1f)) {
                        Text(entry.receipt.merchantName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${entry.receipt.receiptDate} • Касов бон • ${entry.accountName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "-${EurFormatter.formatEur(entry.receipt.totalCents)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                is UnifiedHistoryEntry.ExpenseEntry -> {
                    Column(Modifier.weight(1f)) {
                        Text(entry.expense.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${entry.expense.date} • ${entry.expense.category.labelBg} • ${entry.expense.accountName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "-${EurFormatter.formatEur(entry.expense.amountCents)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                is UnifiedHistoryEntry.IncomeEntry -> {
                    Column(Modifier.weight(1f)) {
                        Text(entry.income.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${entry.income.date} • Приход • ${entry.income.accountName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "+${EurFormatter.formatEur(entry.income.amountCents)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                is UnifiedHistoryEntry.TransferEntry -> {
                    Column(Modifier.weight(1f)) {
                        Text("${entry.transfer.fromAccountName} → ${entry.transfer.toAccountName}", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${entry.transfer.date} • Превод",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        EurFormatter.formatEur(entry.transfer.amountCents),
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetScreen(
    viewModel: BudgetViewModel,
    onOpenStats: () -> Unit,
) {
    val state by viewModel.state.collectAsState(initial = null)
    val expanded by viewModel.expandedGroup.collectAsState()
    val scope = rememberCoroutineScope()
    var editingCategory by remember { mutableStateOf<CategorySpendRecord?>(null) }
    var limitInput by remember { mutableStateOf("") }

    val budget: BudgetState = state ?: return

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MonthSwitcherBar(
                yearMonth = budget.yearMonth,
                onPrevious = { viewModel.previousMonth() },
                onNext = { viewModel.nextMonth() },
                trailing = {
                    TextButton(onClick = onOpenStats) { Text("Графики ›") }
                },
            )
        }
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Месечен бюджет", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (budget.hasAnyLimits) {
                            "Похарчено ${EurFormatter.formatEur(budget.totalSpentCents)} от зададен лимит ${EurFormatter.formatEur(budget.totalLimitCents)}"
                        } else {
                            "Похарчено ${EurFormatter.formatEur(budget.totalSpentCents)} • Нямаш зададени лимити — натисни категория, за да сложиш свой лимит."
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (budget.hasAnyLimits) {
                        val ratio = (budget.totalSpentCents.toFloat() / budget.totalLimitCents.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (budget.obligationsSumCents > 0L) {
                            AssistChip(
                                onClick = { scope.launch { viewModel.syncBillsToObligations() } },
                                label = { Text("Синхр. сметки (${EurFormatter.formatEur(budget.obligationsSumCents)})") },
                            )
                        }
                        if (budget.hasAnyLimits) {
                            AssistChip(
                                onClick = { scope.launch { viewModel.clearMonthLimits() } },
                                label = { Text("Изчисти лимитите") },
                            )
                        }
                    }
                }
            }
        }

        items(budget.superGroups, key = { "budget_sg_${it.superGroup.name}" }) { sg ->
            val isOpen = expanded == sg.superGroup
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleSuperGroup(sg.superGroup) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(sg.superGroup.labelBg, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (sg.hasLimit) {
                                    "${EurFormatter.formatEur(sg.spentCents)} / ${EurFormatter.formatEur(sg.limitCents)}"
                                } else {
                                    "${EurFormatter.formatEur(sg.spentCents)} • без зададен лимит"
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (isOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isOpen) "Свий" else "Разгъни",
                        )
                    }
                    if (sg.hasLimit) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { sg.spentRatio.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (isOpen) {
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider()
                        sg.categories.forEach { cat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingCategory = cat
                                        limitInput = if (cat.limitCents > 0L) EurFormatter.formatInputAmount(cat.limitCents) else ""
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(cat.category.labelBg, style = MaterialTheme.typography.bodyMedium)
                                    if (cat.itemCount > 0) {
                                        Text(
                                            "${cat.itemCount} позиции",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    text = if (cat.hasLimit) {
                                        "${EurFormatter.formatEur(cat.spentCents)} / ${EurFormatter.formatEur(cat.limitCents)}"
                                    } else {
                                        "${EurFormatter.formatEur(cat.spentCents)} · Задай лимит"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (cat.hasLimit) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    editingCategory?.let { target ->
        AlertDialog(
            onDismissRequest = { editingCategory = null },
            title = { Text("Месечен лимит: ${target.category.labelBg}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it },
                        label = { Text("Лимит (€) — 0 за без лимит") },
                        placeholder = { Text("напр. 150.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (target.hasLimit) {
                        TextButton(onClick = {
                            scope.launch { viewModel.updateCategoryLimit(target.category, 0L) }
                            editingCategory = null
                        }) { Text("Премахни лимита (без лимит)") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cents = EurFormatter.parseEurInputToCents(limitInput) ?: 0L
                    scope.launch { viewModel.updateCategoryLimit(target.category, cents) }
                    editingCategory = null
                }) { Text("Запази") }
            },
            dismissButton = {
                TextButton(onClick = { editingCategory = null }) { Text("Отказ") }
            },
        )
    }
}

@Composable
fun RadarScreen(
    viewModel: RadarViewModel,
    onBack: () -> Unit,
) {
    val query by viewModel.query.collectAsState()
    val results by viewModel.results.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshHistory()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Назад") }
                Spacer(Modifier.width(8.dp))
                Text("Ценови радар", style = MaterialTheme.typography.headlineSmall)
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.updateQuery(it) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Търси продукт") },
                placeholder = { Text("Търси продукт (напр. пиле, кафе, сирене)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        }
        if (results.isEmpty()) {
            item {
                Text(
                    "Сканирай или прикачи касови бележки, за да виждаш личната си медиана по продукти.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(results, key = { "radar_${it.normalizedKey}" }) { entry ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(entry.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            "${EurFormatter.formatEur(entry.medianUnitPriceCents)} (${entry.unitLabel})",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "Последно: ${EurFormatter.formatEur(entry.lastUnitPriceCents)} • ${entry.stores.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val deltaText = entry.deltaPct?.let { pct ->
                            if (pct > 0) "+$pct%" else "$pct%"
                        } ?: "Първа покупка"
                        Text(deltaText, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    viewModel: MoreViewModel,
    exportDir: File,
    onOpenRadar: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenHiddenIntegrations: () -> Unit,
    onEditAccount: (AccountRecord) -> Unit,
    onAddAccount: () -> Unit,
    onOpenTransfer: (String?) -> Unit,
    onPayObligation: (ScheduledObligation) -> Unit,
    onAddObligation: () -> Unit,
    onEditObligation: (ScheduledObligation) -> Unit,
    onAddIncome: () -> Unit,
    onEditIncome: (IncomeRecord) -> Unit,
    onAddGoal: () -> Unit,
    onEditGoal: (SavingsGoal) -> Unit,
    onRequestRestoreBackup: () -> Unit,
    onBiometricToggleChanged: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val moreState by viewModel.state.collectAsState(initial = null)
    val currentMonth by viewModel.currentMonth.collectAsState()
    val scope = rememberCoroutineScope()
    val state: MoreState = moreState ?: return

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
            item { Text("Още", style = MaterialTheme.typography.headlineSmall) }

            // Tools: Price Radar + Pie/Asset Statistics
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ElevatedCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenRadar() },
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Search, contentDescription = null)
                            Text("Ценови радар", style = MaterialTheme.typography.titleSmall)
                            Text("Медиана на касата", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    ElevatedCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenAnalytics() },
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.BarChart, contentDescription = null)
                            Text("Графики и активи", style = MaterialTheme.typography.titleSmall)
                            Text("Pie, тренд и потоци", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Accounts + Full Edit/Delete + Full Transfer
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Сметки", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onOpenTransfer(null) }) {
                            Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" Превод")
                        }
                        FilledTonalButton(onClick = onAddAccount) { Text("+ Сметка") }
                    }
                }
            }
            items(state.accounts, key = { "more_acc_${it.id}" }) { acc ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditAccount(acc) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(acc.name, style = MaterialTheme.typography.bodyLarge)
                            when (acc.kind) {
                                AccountKind.OPERATIONAL -> Text(
                                    "Оперативна • натисни за редакция",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                AccountKind.CREDIT_CARD -> Text(
                                    if (acc.creditLimitCents > 0L) {
                                        "Налични: ${EurFormatter.formatEur(acc.availableCreditCents)} / ${EurFormatter.formatEur(acc.creditLimitCents)} лимит"
                                    } else {
                                        "Кредитна карта • натисни за лимит"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                AccountKind.RESERVE -> Text(
                                    "Резервен буфер • натисни за редакция",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (acc.kind == AccountKind.CREDIT_CARD) {
                                Text(
                                    "Дълж. ${EurFormatter.formatEur(acc.balanceCents)}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (acc.balanceCents > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    EurFormatter.formatEur(acc.balanceCents),
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                )
                            }
                            Icon(
                                Icons.Outlined.Edit,
                                contentDescription = "Редактирай ${acc.name}",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Scheduled Obligations (Full CRUD)
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Постоянни сметки", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = onAddObligation) { Text("+ Добави") }
                }
            }
            if (state.obligations.isEmpty()) {
                item {
                    Text(
                        "Нямаш добавени ежемесечни сметки (наем, ток, вода, телефон и др.).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.obligations, key = { "more_obl_${it.id}" }) { obl ->
                val due = ObligationMatcher.effectiveDueDate(obl.dueDay, currentMonth)
                val paid = !obl.isUnpaidFor(currentMonth)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditObligation(obl) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(obl.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Падеж: $due • ${EurFormatter.formatEur(obl.amountCents)} • ${obl.category.labelBg}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (paid) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = "Платено", tint = MaterialTheme.colorScheme.primary)
                                TextButton(onClick = {
                                    scope.launch {
                                        viewModel.unsettleObligation(obl.id)
                                        onShowMessage("Плащането за „${obl.title}“ е отменено.")
                                    }
                                }) { Text("Отмени") }
                            }
                        } else {
                            TextButton(onClick = { onPayObligation(obl) }) {
                                Text("Плати")
                            }
                        }
                    }
                }
            }

            // Incomes
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Приходи", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onAddIncome) { Text("+ Добави приход") }
                }
            }
            items(state.incomes.take(4), key = { "inc_${it.id}" }) { inc ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditIncome(inc) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(inc.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${inc.date} • ${inc.accountName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            "+${EurFormatter.formatEur(inc.amountCents)}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Savings Goals
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Цели за спестяване", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onAddGoal) { Text("+ Нова цел") }
                }
            }
            items(state.goals, key = { "more_goal_${it.id}" }) { goal ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditGoal(goal) },
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(goal.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                "${EurFormatter.formatEur(goal.allocatedCents)} / ${EurFormatter.formatEur(goal.targetCents)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (goal.allocatedCents.toFloat() / goal.targetCents.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Security & Sovereignty
            item {
                Text("Сигурност и данни", style = MaterialTheme.typography.titleMedium)
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Биометрично заключване и замъгляване", style = MaterialTheme.typography.bodyLarge)
                                Text("Защита при превключване на приложения", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = state.biometricEnabled,
                                onCheckedChange = { enabled ->
                                    scope.launch { viewModel.setBiometricEnabled(enabled) }
                                    onBiometricToggleChanged(enabled)
                                },
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val res = viewModel.exportBackup(ExportFormat.CSV, File(exportDir, "general_savings_items.csv"))
                                    onShowMessage(if (res.isSuccess) "CSV експорт готов." else "Грешка при CSV експорт.")
                                }
                            }) { Text("CSV") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val res = viewModel.exportBackup(ExportFormat.JSON, File(exportDir, "general_savings_backup.json"))
                                    onShowMessage(if (res.isSuccess) "Пълен JSON архив готов." else "Грешка при архивиране.")
                                }
                            }) { Text("JSON архив") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val res = viewModel.exportBackup(ExportFormat.SQLITE, File(exportDir, "general_savings.sqlite"))
                                    onShowMessage(if (res.isSuccess) "SQLite архив готов." else "Грешка при SQLite експорт.")
                                }
                            }) { Text("SQLite") }
                            FilledTonalButton(onClick = onRequestRestoreBackup) { Text("Възстанови") }
                        }
                    }
                }
            }

            // Hidden Integrations (ADR-0004)
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenHiddenIntegrations() },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Интеграции", style = MaterialTheme.typography.bodyLarge)
                            Text("Мост към Оферти (в готовност)", style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = null)
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
}

@Composable
fun HiddenBridgeScreen(
    viewModel: MoreViewModel,
    onBack: () -> Unit,
) {
    val preview by viewModel.bridgeJsonPreview.collectAsState()
    LaunchedEffect(Unit) {
        viewModel.loadHiddenBridgePreview()
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Назад") }
                Spacer(Modifier.width(8.dp))
                Text("Мост към Оферти (в готовност)", style = MaterialTheme.typography.titleLarge)
            }
        }
        item {
            Text(
                "Изолиран договор в режим само за четене. Не докосва отделното приложение за оферти до изрично обединяване.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = preview ?: "Зареждане...",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
