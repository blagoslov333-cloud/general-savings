package com.blagoslov333.money.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blagoslov333.money.data.AccountRecord
import com.blagoslov333.money.data.IncomeRecord
import com.blagoslov333.money.data.ManualExpenseRecord
import com.blagoslov333.money.data.TransferRecord
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.CanonicalTaxonomy
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.SavingsGoal
import com.blagoslov333.money.domain.ScheduledObligation
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

private enum class AccountPresetUi(
    val label: String,
    val defaultName: String,
    val kind: AccountKind,
) {
    DEBIT_CARD("Дебитна карта", "Дебитна карта", AccountKind.OPERATIONAL),
    CASH("В брой", "В брой", AccountKind.OPERATIONAL),
    CREDIT_CARD("Кредитна карта", "Кредитна карта", AccountKind.CREDIT_CARD),
    RESERVE("Резерв", "Резервен буфер", AccountKind.RESERVE),
}

fun formatAccountShortBalance(acc: AccountRecord): String = when (acc.kind) {
    AccountKind.CREDIT_CARD -> if (acc.creditLimitCents > 0L) {
        "${acc.name} (${EurFormatter.formatEur(acc.availableCreditCents)} налични)"
    } else {
        "${acc.name} (дълж. ${EurFormatter.formatEur(acc.balanceCents)})"
    }
    else -> "${acc.name} (${EurFormatter.formatEur(acc.balanceCents)})"
}

private fun formatDateBgWithDow(date: LocalDate): String {
    val dow = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "Пн"
        DayOfWeek.TUESDAY -> "Вт"
        DayOfWeek.WEDNESDAY -> "Ср"
        DayOfWeek.THURSDAY -> "Чт"
        DayOfWeek.FRIDAY -> "Пт"
        DayOfWeek.SATURDAY -> "Сб"
        DayOfWeek.SUNDAY -> "Нд"
    }
    return "${"%02d".format(date.dayOfMonth)}.${"%02d".format(date.monthValue)}.${date.year} ($dow)"
}

/**
 * Stock Material 3 Full-Screen Dialog surface with Android 15 Edge-to-Edge safe insets:
 * - `statusBarsPadding()` guarantees the header NEVER collides with clock/battery/notifications.
 * - Clean bottom thumb-zone action bar (`Отказ` | `confirmLabel`) above `navigationBarsPadding()` + `imePadding()`.
 */
@Composable
fun FullScreenFormDialog(
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    showConfirm: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Spacious top bar cleanly below Android status bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Затвори")
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            HorizontalDivider()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            HorizontalDivider()
            // Thumb-zone sticky bottom action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) { Text("Отказ") }
                if (showConfirm) {
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                    ) { Text(confirmLabel) }
                }
            }
        }
    }
}

@Composable
fun DateStepperRow(
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onDateChange(date.minusDays(1)) }) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = "Предишен ден")
                }
                Text(
                    text = formatDateBgWithDow(date),
                    style = MaterialTheme.typography.bodyLarge,
                )
                IconButton(onClick = { onDateChange(date.plusDays(1)) }) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "Следващ ден")
                }
            }
            if (date != LocalDate.now()) {
                TextButton(onClick = { onDateChange(LocalDate.now()) }) {
                    Text("Днес")
                }
            }
        }
    }
}

@Composable
fun PhotoAttachmentsStrip(
    photoPaths: List<String>,
    onAddPhotoClick: () -> Unit,
    onRemovePhoto: (String) -> Unit,
) {
    var previewPath by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Снимки (${photoPaths.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onAddPhotoClick) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" Прикачи снимка")
            }
        }
        if (photoPaths.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(photoPaths, key = { it }) { path ->
                    val bitmap = remember(path) {
                        runCatching {
                            val file = File(path)
                            if (file.exists()) {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
                            } else null
                        }.getOrNull()
                    }
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { previewPath = path },
                    ) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "Прикачена снимка",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("Снимка", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(24.dp)
                                .clickable { onRemovePhoto(path) },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Close, contentDescription = "Премахни снимка", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    previewPath?.let { fullPath ->
        FullScreenFormDialog(
            title = "Преглед на снимка",
            confirmLabel = "Затвори",
            onConfirm = { previewPath = null },
            onDismiss = { previewPath = null },
            showConfirm = false,
        ) {
            val fullBmp = remember(fullPath) {
                runCatching {
                    val f = File(fullPath)
                    if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
                }.getOrNull()
            }
            if (fullBmp != null) {
                Image(
                    bitmap = fullBmp,
                    contentDescription = "Снимка в пълен размер",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text("Файлът на снимката не е намерен.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun AccountChipPicker(
    accounts: List<AccountRecord>,
    selectedAccountId: String,
    onSelect: (String) -> Unit,
    label: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!label.isNullOrBlank()) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        accounts.forEach { acc ->
            FilterChip(
                selected = acc.id == selectedAccountId,
                onClick = { onSelect(acc.id) },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        text = formatAccountShortBalance(acc),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
fun AccountFormDialog(
    existing: AccountRecord?,
    onSave: (name: String, kind: AccountKind, balanceCents: Long, creditLimitCents: Long) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onStartTransferFrom: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val initialPreset = when {
        existing == null -> AccountPresetUi.DEBIT_CARD
        existing.kind == AccountKind.CREDIT_CARD -> AccountPresetUi.CREDIT_CARD
        existing.kind == AccountKind.RESERVE -> AccountPresetUi.RESERVE
        existing.name.contains("брой", ignoreCase = true) -> AccountPresetUi.CASH
        else -> AccountPresetUi.DEBIT_CARD
    }
    var selectedPreset by remember(existing?.id) { mutableStateOf(initialPreset) }
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var balanceText by remember(existing?.id) {
        mutableStateOf(
            if (existing != null) EurFormatter.formatInputAmount(existing.balanceCents) else "",
        )
    }
    var creditLimitText by remember(existing?.id) {
        mutableStateOf(
            if (existing != null && existing.creditLimitCents > 0L) EurFormatter.formatInputAmount(existing.creditLimitCents) else "",
        )
    }
    var creditOwedText by remember(existing?.id) {
        mutableStateOf(
            if (existing != null && existing.kind == AccountKind.CREDIT_CARD) {
                EurFormatter.formatInputAmount(existing.balanceCents)
            } else {
                "0.00"
            },
        )
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val isCreditCard = selectedPreset.kind == AccountKind.CREDIT_CARD

    FullScreenFormDialog(
        title = if (existing == null) "Добави сметка" else "Редактирай сметка",
        confirmLabel = if (existing == null) "Добави" else "Запази",
        onConfirm = {
            val finalName = name.trim().ifEmpty { selectedPreset.defaultName }
            if (isCreditCard) {
                val limitCents = EurFormatter.parseEurInputToCents(creditLimitText) ?: 0L
                val owedCents = EurFormatter.parseEurInputToCents(creditOwedText) ?: 0L
                onSave(finalName, AccountKind.CREDIT_CARD, owedCents, limitCents)
            } else {
                val balCents = EurFormatter.parseSignedEurInputToCents(balanceText) ?: 0L
                onSave(finalName, selectedPreset.kind, balCents, 0L)
            }
        },
        onDismiss = onDismiss,
    ) {
        Text("Тип сметка", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AccountPresetUi.entries.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = {
                            val prevDefault = selectedPreset.defaultName
                            selectedPreset = preset
                            if (name.isBlank() || name == prevDefault) {
                                name = preset.defaultName
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = {
                            Text(
                                text = preset.label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Име на сметката") },
            placeholder = { Text(selectedPreset.defaultName) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (isCreditCard) {
            OutlinedTextField(
                value = creditLimitText,
                onValueChange = { creditLimitText = it },
                label = { Text("Кредитен лимит (€)") },
                placeholder = { Text("напр. 1500.00") },
                supportingText = { Text("Общата сума, която имаш в кредитната карта.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = creditOwedText,
                onValueChange = { creditOwedText = it },
                label = { Text("Изхарчено / Дължимо сега (€)") },
                placeholder = { Text("0.00") },
                supportingText = { Text("Остави 0.00, ако не си харчил от нея. Само реално дължимото се вади от Свободни за харчене.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                value = balanceText,
                onValueChange = { balanceText = it },
                label = { Text("Текуща наличност (€)") },
                placeholder = { Text("0.00") },
                supportingText = {
                    Text(
                        if (selectedPreset.kind == AccountKind.RESERVE) {
                            "Защитен буфер — остава извън Свободни за харчене."
                        } else {
                            "Влиза директно в Свободни за харчене."
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (existing != null) {
            HorizontalDivider()
            if (onStartTransferFrom != null) {
                OutlinedButton(
                    onClick = { onStartTransferFrom(existing.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Превод от тази сметка")
                }
            }
            if (onDelete != null) {
                if (!confirmDelete) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Изтрий сметка")
                    }
                } else {
                    Button(
                        onClick = { onDelete(existing.id) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Потвърди изтриване на „${existing.name}“")
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun TransferDialog(
    accounts: List<AccountRecord>,
    initialFromId: String? = null,
    onConfirm: (fromId: String, toId: String, amountCents: Long, note: String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (accounts.size < 2) {
        FullScreenFormDialog(
            title = "Превод между сметки",
            confirmLabel = "Разбрах",
            onConfirm = onDismiss,
            onDismiss = onDismiss,
        ) {
            Text(
                "Добави поне 2 сметки (напр. Дебитна карта и В брой), за да правиш преводи между тях.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }
    var fromId by remember(initialFromId, accounts) {
        mutableStateOf(initialFromId?.takeIf { id -> accounts.any { it.id == id } } ?: accounts.first().id)
    }
    var toId by remember(initialFromId, accounts) {
        mutableStateOf(accounts.firstOrNull { it.id != fromId }?.id ?: accounts.last().id)
    }
    var amountText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }

    val fromAcc = accounts.firstOrNull { it.id == fromId }
    val toAcc = accounts.firstOrNull { it.id == toId }
    val impactHint = when {
        fromAcc?.kind == AccountKind.OPERATIONAL && toAcc?.kind == AccountKind.CREDIT_CARD ->
            "Погасяване на кредитна карта — намалява дълга и запазва Свободни за харчене без промяна."
        fromAcc?.kind == AccountKind.CREDIT_CARD && toAcc?.kind == AccountKind.OPERATIONAL ->
            "Теглене от кредитна карта — увеличава наличността и дълга с еднаква сума (Свободни = без промяна)."
        fromAcc?.kind == AccountKind.OPERATIONAL && toAcc?.kind == AccountKind.RESERVE ->
            "Заделяне в резерв — Свободни за харчене намаляват, резервният буфер расте."
        fromAcc?.kind == AccountKind.RESERVE && toAcc?.kind == AccountKind.OPERATIONAL ->
            "Прехвърляне от резерв — Свободни за харчене се увеличават."
        else -> "Вътрешно движение между оперативни сметки — общата сума не се променя."
    }

    FullScreenFormDialog(
        title = "Превод между сметки",
        confirmLabel = "Преведи",
        onConfirm = {
            val cents = EurFormatter.parseEurInputToCents(amountText)
            if (cents != null && cents > 0L && fromId != toId) {
                onConfirm(fromId, toId, cents, noteText)
            }
        },
        onDismiss = onDismiss,
    ) {
        AccountChipPicker(
            accounts = accounts,
            selectedAccountId = fromId,
            onSelect = { picked ->
                fromId = picked
                if (toId == picked) {
                    toId = accounts.first { it.id != picked }.id
                }
            },
            label = "От сметка",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            OutlinedButton(onClick = {
                val oldFrom = fromId
                fromId = toId
                toId = oldFrom
            }) {
                Icon(Icons.Outlined.SwapVert, contentDescription = "Размени")
                Text(" Размени посоката")
            }
        }

        AccountChipPicker(
            accounts = accounts.filter { it.id != fromId },
            selectedAccountId = toId,
            onSelect = { toId = it },
            label = "Към сметка",
        )

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Сума (€)") },
            placeholder = { Text("0.00") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it },
            label = { Text("Бележка (по избор)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = impactHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(12.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun IncomeFormDialog(
    accounts: List<AccountRecord>,
    existing: IncomeRecord? = null,
    onSave: (title: String, amountCents: Long, accountId: String) -> Unit,
    onDelete: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "Заплата") }
    var amountText by remember(existing?.id) {
        mutableStateOf(existing?.let { EurFormatter.formatInputAmount(it.amountCents) } ?: "")
    }
    var accountId by remember(existing?.id, accounts) {
        mutableStateOf(
            existing?.accountId
                ?: accounts.firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
                ?: accounts.firstOrNull()?.id.orEmpty(),
        )
    }

    FullScreenFormDialog(
        title = if (existing == null) "Добави приход" else "Редактирай приход",
        confirmLabel = "Запази",
        onConfirm = {
            val cents = EurFormatter.parseEurInputToCents(amountText)
            if (cents != null && cents > 0L && accountId.isNotEmpty()) {
                onSave(title.trim().ifEmpty { "Приход" }, cents, accountId)
            }
        },
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Източник / Описание") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Сума (€)") },
            placeholder = { Text("0.00") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (accounts.isNotEmpty()) {
            AccountChipPicker(
                accounts = accounts,
                selectedAccountId = accountId,
                onSelect = { accountId = it },
                label = "Към сметка",
            )
        }
        if (existing != null && onDelete != null) {
            HorizontalDivider()
            OutlinedButton(
                onClick = { onDelete(existing.id) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Изтрий приход") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun ObligationFormDialog(
    accounts: List<AccountRecord>,
    existing: ScheduledObligation? = null,
    onSave: (title: String, category: Category, amountCents: Long, dueDay: Int, accountId: String) -> Unit,
    onDelete: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var amountText by remember(existing?.id) {
        mutableStateOf(existing?.let { EurFormatter.formatInputAmount(it.amountCents) } ?: "")
    }
    var dueDayText by remember(existing?.id) { mutableStateOf((existing?.dueDay ?: 15).toString()) }
    var category by remember(existing?.id) { mutableStateOf(existing?.category ?: Category.BILLS_AND_RENT) }
    var accountId by remember(existing?.id, accounts) {
        mutableStateOf(
            existing?.accountId?.takeIf { id -> accounts.any { it.id == id } }
                ?: accounts.firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
                ?: accounts.firstOrNull()?.id
                ?: "card_main",
        )
    }

    val presets = listOf(
        "Наем" to Category.BILLS_AND_RENT,
        "Ток" to Category.BILLS_AND_RENT,
        "Вода" to Category.BILLS_AND_RENT,
        "Интернет" to Category.SUBSCRIPTIONS_SERVICES,
        "Телефон" to Category.SUBSCRIPTIONS_SERVICES,
        "Кредит / Лизинг" to Category.BILLS_AND_RENT,
        "Застраховка" to Category.BILLS_AND_RENT,
        "Фитнес / Спорт" to Category.SUBSCRIPTIONS_SERVICES,
    )
    val billCategories = listOf(
        Category.BILLS_AND_RENT,
        Category.SUBSCRIPTIONS_SERVICES,
        Category.TRANSPORT_FUEL,
        Category.PHARMACY_HEALTH,
        Category.HOME_DIY_GARDEN,
        Category.OTHER,
    )

    FullScreenFormDialog(
        title = if (existing == null) "Нова постоянна сметка" else "Редактирай сметка",
        confirmLabel = "Запази",
        onConfirm = {
            val cents = EurFormatter.parseEurInputToCents(amountText)
            val day = (dueDayText.toIntOrNull() ?: 15).coerceIn(1, 31)
            if (title.isNotBlank() && cents != null && cents > 0L) {
                onSave(title.trim(), category, cents, day, accountId)
            }
        },
        onDismiss = onDismiss,
    ) {
        if (existing == null) {
            Text("Бърз избор", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            presets.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { (presetTitle, presetCat) ->
                        AssistChip(
                            onClick = {
                                title = presetTitle
                                category = presetCat
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text(presetTitle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Име (напр. Наем, Телефон, Ток)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Сума (€)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1.4f),
            )
            OutlinedTextField(
                value = dueDayText,
                onValueChange = { dueDayText = it.filter { ch -> ch.isDigit() }.take(2) },
                label = { Text("Ден (1–31)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Text("Категория", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        billCategories.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        modifier = Modifier.weight(1f),
                        label = { Text(cat.labelBg, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
        if (accounts.isNotEmpty()) {
            AccountChipPicker(
                accounts = accounts,
                selectedAccountId = accountId,
                onSelect = { accountId = it },
                label = "Сметка по подразбиране",
            )
        }
        if (existing != null && onDelete != null) {
            HorizontalDivider()
            OutlinedButton(
                onClick = { onDelete(existing.id) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Изтрий постоянна сметка") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun SettleObligationDialog(
    obligation: ScheduledObligation,
    accounts: List<AccountRecord>,
    onConfirm: (paidFromAccountId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedAccId by remember(obligation.id, accounts) {
        mutableStateOf(
            obligation.accountId.takeIf { id -> accounts.any { it.id == id } }
                ?: accounts.firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
                ?: accounts.firstOrNull()?.id.orEmpty(),
        )
    }

    FullScreenFormDialog(
        title = "Плащане: ${obligation.title}",
        confirmLabel = "Потвърди плащане",
        onConfirm = { onConfirm(selectedAccId) },
        onDismiss = onDismiss,
    ) {
        Text(
            "Сума: ${EurFormatter.formatEur(obligation.amountCents)}",
            style = MaterialTheme.typography.headlineSmall,
        )
        if (accounts.isNotEmpty()) {
            AccountChipPicker(
                accounts = accounts,
                selectedAccountId = selectedAccId,
                onSelect = { selectedAccId = it },
                label = "Платено от сметка",
            )
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "Ще се запише в Историята и ще се извади от избраната сметка. Свободни за харчене остават без промяна (сумата вече е заделена).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Composable
fun GoalFormDialog(
    existing: SavingsGoal? = null,
    onSave: (id: Long, title: String, allocatedCents: Long, targetCents: Long) -> Unit,
    onContribute: ((goalId: Long, deltaCents: Long) -> Unit)? = null,
    onDelete: ((Long) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var allocText by remember(existing?.id) {
        mutableStateOf(existing?.let { EurFormatter.formatInputAmount(it.allocatedCents) } ?: "0.00")
    }
    var targetText by remember(existing?.id) {
        mutableStateOf(existing?.let { EurFormatter.formatInputAmount(it.targetCents) } ?: "500.00")
    }
    var deltaText by remember { mutableStateOf("") }

    FullScreenFormDialog(
        title = if (existing == null) "Нова цел" else "Цел: ${existing.title}",
        confirmLabel = "Запази",
        onConfirm = {
            val a = EurFormatter.parseEurInputToCents(allocText) ?: 0L
            val t = (EurFormatter.parseEurInputToCents(targetText) ?: 100L).coerceAtLeast(1L)
            if (title.isNotBlank()) onSave(existing?.id ?: 0L, title.trim(), a, t)
        },
        onDismiss = onDismiss,
    ) {
        if (existing != null && onContribute != null) {
            Text(
                "Бързо добавяне или теглене към целта",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Сума (€)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    val c = EurFormatter.parseEurInputToCents(deltaText)
                    if (c != null && c > 0L) onContribute(existing.id, +c)
                }) { Text("+ Внеси") }
                OutlinedButton(onClick = {
                    val c = EurFormatter.parseEurInputToCents(deltaText)
                    if (c != null && c > 0L) onContribute(existing.id, -c)
                }) { Text("−") }
            }
            HorizontalDivider()
        }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Име на целта") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = allocText,
            onValueChange = { allocText = it },
            label = { Text("Заделени сега (€)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = targetText,
            onValueChange = { targetText = it },
            label = { Text("Целева сума (€)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (existing != null && onDelete != null) {
            HorizontalDivider()
            OutlinedButton(
                onClick = { onDelete(existing.id) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Изтрий цел") }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun EditManualExpenseDialog(
    expense: ManualExpenseRecord,
    accounts: List<AccountRecord>,
    onRequestAttachPhoto: ((String) -> Unit) -> Unit,
    onSave: (title: String, category: Category, amountCents: Long, accountId: String, note: String, date: LocalDate, photoUris: List<String>) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(expense.id) { mutableStateOf(expense.title) }
    var amountText by remember(expense.id) { mutableStateOf(EurFormatter.formatInputAmount(expense.amountCents)) }
    var category by remember(expense.id) { mutableStateOf(expense.category) }
    var accountId by remember(expense.id) { mutableStateOf(expense.accountId) }
    var note by remember(expense.id) { mutableStateOf(expense.note) }
    var txDate by remember(expense.id) { mutableStateOf(expense.date) }
    val photos = remember(expense.id) { mutableStateListOf<String>().apply { addAll(expense.photoUris) } }

    FullScreenFormDialog(
        title = "Редактирай разход",
        confirmLabel = "Запази",
        onConfirm = {
            val cents = EurFormatter.parseEurInputToCents(amountText)
            if (cents != null && cents > 0L) {
                onSave(title, category, cents, accountId, note, txDate, photos.toList())
            }
        },
        onDismiss = onDismiss,
    ) {
        DateStepperRow(date = txDate, onDateChange = { txDate = it })
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Описание / Магазин") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Сума (€)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Категория", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CanonicalTaxonomy.ALL_CATEGORIES, key = { it.name }) { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat.labelBg, maxLines = 1, softWrap = false) },
                )
            }
        }
        if (accounts.isNotEmpty()) {
            AccountChipPicker(
                accounts = accounts,
                selectedAccountId = accountId,
                onSelect = { accountId = it },
                label = "Сметка",
            )
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text("Бележка") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        PhotoAttachmentsStrip(
            photoPaths = photos,
            onAddPhotoClick = {
                onRequestAttachPhoto { savedPath ->
                    if (savedPath.isNotBlank() && savedPath !in photos) photos.add(savedPath)
                }
            },
            onRemovePhoto = { photos.remove(it) },
        )
        HorizontalDivider()
        OutlinedButton(
            onClick = onDelete,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Изтрий разход (връща сумата в сметката)") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun TransferDetailDialog(
    transfer: TransferRecord,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenFormDialog(
        title = "Детайли на превод",
        confirmLabel = "Затвори",
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        showConfirm = false,
    ) {
        Text("${transfer.fromAccountName} → ${transfer.toAccountName}", style = MaterialTheme.typography.headlineSmall)
        Text("Сума: ${EurFormatter.formatEur(transfer.amountCents)}", style = MaterialTheme.typography.titleLarge)
        Text("Дата: ${transfer.date}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (transfer.note.isNotBlank()) {
            Text("Бележка: ${transfer.note}", style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider()
        Button(
            onClick = onDelete,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Отмени превода и възстанови балансите") }
    }
}

private enum class QuickEntryMode(val labelBg: String) {
    INCOME("Приход"),
    EXPENSE("Разход"),
    TRANSFER("Превод"),
}

@Composable
fun QuickEntrySheetContent(
    accounts: List<AccountRecord>,
    onRequestAttachPhoto: ((String) -> Unit) -> Unit,
    onConfirmExpense: (amountCents: Long, category: Category, accountId: String, title: String, note: String, date: LocalDate, photos: List<String>) -> Unit,
    onConfirmIncome: (title: String, amountCents: Long, accountId: String, date: LocalDate) -> Unit,
    onConfirmTransfer: (fromId: String, toId: String, amountCents: Long, note: String, date: LocalDate) -> Unit,
    onCancel: () -> Unit,
) {
    var mode by remember { mutableStateOf(QuickEntryMode.EXPENSE) }
    var txDate by remember { mutableStateOf(LocalDate.now()) }
    var amountText by remember { mutableStateOf("") }
    var titleText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(Category.FRUITS_AND_VEG) }
    val photos = remember { mutableStateListOf<String>() }

    val defaultOpId = accounts.firstOrNull { it.kind == AccountKind.OPERATIONAL }?.id
        ?: accounts.firstOrNull()?.id.orEmpty()
    var selectedAccId by remember(accounts) { mutableStateOf(defaultOpId) }
    var toAccId by remember(accounts) {
        mutableStateOf(accounts.firstOrNull { it.id != defaultOpId }?.id ?: defaultOpId)
    }

    FullScreenFormDialog(
        title = "Нов запис",
        confirmLabel = "Запази",
        onConfirm = {
            val cents = EurFormatter.parseEurInputToCents(amountText)
            if (cents == null || cents <= 0L) return@FullScreenFormDialog
            when (mode) {
                QuickEntryMode.EXPENSE -> onConfirmExpense(
                    cents,
                    selectedCategory,
                    selectedAccId,
                    titleText.trim().ifEmpty { selectedCategory.labelBg },
                    noteText.trim(),
                    txDate,
                    photos.toList(),
                )
                QuickEntryMode.INCOME -> if (selectedAccId.isNotEmpty()) {
                    onConfirmIncome(titleText.trim().ifEmpty { "Приход" }, cents, selectedAccId, txDate)
                }
                QuickEntryMode.TRANSFER -> if (accounts.size >= 2 && selectedAccId != toAccId) {
                    onConfirmTransfer(selectedAccId, toAccId, cents, noteText.trim(), txDate)
                }
            }
        },
        onDismiss = onCancel,
    ) {
        // 3-Tab Entry Mode: Income | Expense | Transfer (Screenshot 4!)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            QuickEntryMode.entries.forEachIndexed { idx, entryMode ->
                SegmentedButton(
                    selected = mode == entryMode,
                    onClick = { mode = entryMode },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = QuickEntryMode.entries.size),
                ) {
                    Text(entryMode.labelBg, maxLines = 1, softWrap = false)
                }
            }
        }

        DateStepperRow(date = txDate, onDateChange = { txDate = it })

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Сума (€)") },
            placeholder = { Text("0.00") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        when (mode) {
            QuickEntryMode.EXPENSE -> {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text("Бележка / Магазин (по избор)") },
                    placeholder = { Text(selectedCategory.labelBg) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (accounts.isNotEmpty()) {
                    AccountChipPicker(
                        accounts = accounts,
                        selectedAccountId = selectedAccId,
                        onSelect = { selectedAccId = it },
                        label = "Сметка",
                    )
                }
                Text("Категория", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CanonicalTaxonomy.ALL_CATEGORIES, key = { it.name }) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.labelBg, maxLines = 1, softWrap = false) },
                        )
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Описание (по избор)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                // Photo Save section (Screenshot 4!)
                PhotoAttachmentsStrip(
                    photoPaths = photos,
                    onAddPhotoClick = {
                        onRequestAttachPhoto { savedPath ->
                            if (savedPath.isNotBlank() && savedPath !in photos) photos.add(savedPath)
                        }
                    },
                    onRemovePhoto = { photos.remove(it) },
                )
            }

            QuickEntryMode.INCOME -> {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text("Източник (напр. Заплата, Бонус)") },
                    placeholder = { Text("Приход") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (accounts.isNotEmpty()) {
                    AccountChipPicker(
                        accounts = accounts,
                        selectedAccountId = selectedAccId,
                        onSelect = { selectedAccId = it },
                        label = "Към сметка",
                    )
                }
            }

            QuickEntryMode.TRANSFER -> {
                if (accounts.size < 2) {
                    Text(
                        "Добави поне 2 сметки в „Още“, за да правиш преводи.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    AccountChipPicker(
                        accounts = accounts,
                        selectedAccountId = selectedAccId,
                        onSelect = { picked ->
                            selectedAccId = picked
                            if (toAccId == picked) {
                                toAccId = accounts.first { it.id != picked }.id
                            }
                        },
                        label = "От сметка",
                    )
                    AccountChipPicker(
                        accounts = accounts.filter { it.id != selectedAccId },
                        selectedAccountId = toAccId,
                        onSelect = { toAccId = it },
                        label = "Към сметка",
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Бележка (по избор)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
