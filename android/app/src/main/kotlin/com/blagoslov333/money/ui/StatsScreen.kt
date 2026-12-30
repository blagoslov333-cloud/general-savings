package com.blagoslov333.money.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.blagoslov333.money.data.StatsPeriod
import com.blagoslov333.money.domain.Category

private enum class StatsSubScreen(val labelBg: String) {
    CHARTS("Графики"),
    ASSETS("Обща статистика"),
}

private enum class ChartFlowKind(val labelBg: String) {
    INCOME("Приходи"),
    EXPENSES("Разходи"),
}

@Composable
fun StatsScreen(
    viewModel: AnalyticsViewModel,
    onCategoryClick: (Category) -> Unit,
    onBack: () -> Unit,
) {
    val analytics by viewModel.state.collectAsState(initial = null)
    val periodStats by viewModel.periodStats.collectAsState(initial = null)
    val activePeriod by viewModel.period.collectAsState()

    var activeSub by remember { mutableStateOf(StatsSubScreen.CHARTS) }
    var flowKind by remember { mutableStateOf(ChartFlowKind.EXPENSES) }
    var periodMenuOpen by remember { mutableStateOf(false) }
    var selectedTrendIdx by remember { mutableIntStateOf(5) }

    val ui = analytics ?: return
    val pStats = periodStats ?: return

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header with Back + Title + Period selector (Screenshot 1 & 5)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                    Text("Статистика", style = MaterialTheme.typography.headlineSmall)
                }
                if (activeSub == StatsSubScreen.CHARTS) {
                    Box {
                        OutlinedButton(onClick = { periodMenuOpen = true }) {
                            Text(activePeriod.labelBg)
                            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = periodMenuOpen,
                            onDismissRequest = { periodMenuOpen = false },
                        ) {
                            StatsPeriod.entries.forEach { period ->
                                DropdownMenuItem(
                                    text = { Text(period.labelBg) },
                                    onClick = {
                                        viewModel.setPeriod(period)
                                        periodMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top mode toggle: Pie Charts vs Asset Line/Bar Graphs
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                StatsSubScreen.entries.forEachIndexed { idx, sub ->
                    SegmentedButton(
                        selected = activeSub == sub,
                        onClick = { activeSub = sub },
                        shape = SegmentedButtonDefaults.itemShape(idx, StatsSubScreen.entries.size),
                    ) {
                        Text(sub.labelBg, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Month switcher
        item {
            MonthSwitcherBar(
                yearMonth = ui.yearMonth,
                onPrevious = { viewModel.previousMonth() },
                onNext = { viewModel.nextMonth() },
            )
        }

        if (activeSub == StatsSubScreen.CHARTS) {
            // Income vs Expenses tabs (Screenshot 1)
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = flowKind == ChartFlowKind.INCOME,
                        onClick = { flowKind = ChartFlowKind.INCOME },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) {
                        Text(
                            "Приходи ${EurFormatter.formatEur(pStats.totalIncomeCents)}",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    SegmentedButton(
                        selected = flowKind == ChartFlowKind.EXPENSES,
                        onClick = { flowKind = ChartFlowKind.EXPENSES },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) {
                        Text(
                            "Разходи ${EurFormatter.formatEur(pStats.totalExpenseCents)}",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            val slices = if (flowKind == ChartFlowKind.INCOME) pStats.incomeSlices else pStats.expenseSlices
            val totalCents = if (flowKind == ChartFlowKind.INCOME) pStats.totalIncomeCents else pStats.totalExpenseCents

            // Real Canvas Pie / Donut Chart
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CategoryPieChart(
                            slices = slices,
                            totalAmountCents = totalCents,
                            centerLabel = "${flowKind.labelBg} • ${activePeriod.labelBg}",
                        )
                    }
                }
            }

            if (slices.isEmpty()) {
                item {
                    Text(
                        "Няма данни за избрания период.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                // Ranked % pill category rows directly beneath chart (Screenshot 1)
                itemsIndexed(slices, key = { _, s -> "slice_${s.key}" }) { idx, slice ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = slice.category != null) {
                                slice.category?.let { onCategoryClick(it) }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                PercentBadgePill(sharePct = slice.sharePct, colorIndex = idx)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(slice.label, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "${slice.itemCount} записа • ${"%.1f".format(slice.sharePct)}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = EurFormatter.formatEur(slice.amountCents),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                            )
                        }
                    }
                }
            }
        } else {
            // Asset Graphs / Total Stats (Screenshot 5)
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Баланс (Net Worth)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = EurFormatter.formatEur(ui.netWorthCents),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                        val trend = ui.sixMonthTrend
                        val safeIdx = selectedTrendIdx.coerceIn(0, (trend.size - 1).coerceAtLeast(0))
                        SixMonthAssetLineChart(
                            points = trend,
                            selectedIndex = safeIdx,
                            onSelectIndex = { selectedTrendIdx = it },
                        )
                    }
                }
            }

            // 6-Month Paired Income vs Expense Bar Chart (Screenshot 5 bottom)
            if (ui.sixMonthTrend.isNotEmpty()) {
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        val safeIdx = selectedTrendIdx.coerceIn(0, ui.sixMonthTrend.lastIndex)
                        Column(Modifier.padding(16.dp)) {
                            SixMonthCashFlowBarChart(
                                points = ui.sixMonthTrend,
                                selectedIndex = safeIdx,
                                onSelectIndex = { selectedTrendIdx = it },
                            )
                        }
                    }
                }
            }

            // Assets / Liabilities breakdown
            item {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Активи и задължения", style = MaterialTheme.typography.titleMedium)
                        StatsSummaryRow("Оперативни сметки", ui.operationalTotalCents)
                        StatsSummaryRow("Резервен буфер", ui.reserveTotalCents)
                        StatsSummaryRow("Дължимо по кредитни карти", -ui.creditCardOwedCents)
                        HorizontalDivider()
                        StatsSummaryRow("Общ баланс", ui.netWorthCents, bold = true)
                        if (ui.creditCardLimitTotalCents > 0L) {
                            val ratio = (ui.creditCardOwedCents.toFloat() / ui.creditCardLimitTotalCents.toFloat()).coerceIn(0f, 1f)
                            Text(
                                "Използван кредитен лимит: ${EurFormatter.formatEur(ui.creditCardOwedCents)} / ${EurFormatter.formatEur(ui.creditCardLimitTotalCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (ui.topMerchants.isNotEmpty()) {
                item { Text("Топ магазини за месеца", style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(ui.topMerchants, key = { _, m -> "merch_${m.merchantName}" }) { _, m ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${m.merchantName} (${m.receiptCount} бележки)", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                EurFormatter.formatEur(m.totalCents),
                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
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
private fun StatsSummaryRow(label: String, cents: Long, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        Text(
            EurFormatter.formatEur(cents),
            style = (if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                .copy(fontFeatureSettings = "tnum"),
        )
    }
}
