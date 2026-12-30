package com.blagoslov333.money.data

import androidx.room.withTransaction
import com.blagoslov333.money.domain.Account
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.CanonicalTaxonomy
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.CategoryClassifier
import com.blagoslov333.money.domain.LedgerSnapshot
import com.blagoslov333.money.domain.ObligationMatcher
import com.blagoslov333.money.domain.PriceHistoryItem
import com.blagoslov333.money.domain.SafeToSpendCalculator
import com.blagoslov333.money.domain.SavingsGoal
import com.blagoslov333.money.domain.ScheduledObligation
import com.blagoslov333.money.domain.SuperGroup
import com.blagoslov333.money.parser.ParsedLineItem
import com.blagoslov333.money.parser.ParsedReceipt
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

class MoneyRepository(
    private val db: MoneyDatabase,
    private val clockDate: () -> LocalDate = { LocalDate.now() },
) {
    private val dao: MoneyDao = db.moneyDao()
    private val gson = Gson()

    companion object {
        const val META_ONBOARDING_DONE = "onboarding_done"
        const val META_BIOMETRIC_ENABLED = "biometric_enabled"
        const val META_EXPERT_MODE = "expert_mode"
    }

    private fun AccountEntity.toRecord(): AccountRecord = AccountRecord(
        id = id,
        name = name,
        kind = runCatching { AccountKind.valueOf(kind) }.getOrDefault(AccountKind.OPERATIONAL),
        balanceCents = balanceCents,
        creditLimitCents = creditLimitCents,
        archived = archived,
        isSample = isSample,
    )

    private fun AccountEntity.toDomain(): Account = Account(
        id = id,
        name = name,
        kind = runCatching { AccountKind.valueOf(kind) }.getOrDefault(AccountKind.OPERATIONAL),
        balanceCents = balanceCents,
    )

    private fun ScheduledObligationEntity.toDomain(): ScheduledObligation = ScheduledObligation(
        id = id,
        title = title,
        category = runCatching { Category.valueOf(categoryCode) }.getOrDefault(Category.BILLS_AND_RENT),
        amountCents = amountCents,
        dueDay = dueDay,
        accountId = accountId,
        settledMonth = settledMonth?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
        active = active,
    )

    private fun SavingsGoalEntity.toDomain(): SavingsGoal = SavingsGoal(
        id = id,
        title = title,
        allocatedCents = allocatedCents,
        targetCents = targetCents,
    )

    private fun ReceiptItemEntity.toRecord(): ReceiptItemRecord = ReceiptItemRecord(
        id = id,
        receiptId = receiptId,
        rawName = rawName,
        normalizedName = normalizedName,
        qty = qty,
        unitPriceCents = unitPriceCents,
        lineTotalCents = lineTotalCents,
        vatGroup = vatGroup,
        category = runCatching { Category.valueOf(categoryCode) }.getOrDefault(Category.OTHER),
        categoryDetail = categoryDetail,
        confidence = confidence,
        isDiscount = isDiscount,
        isSyntheticAdjustment = isSyntheticAdjustment,
        manuallyCorrected = manuallyCorrected,
    )

    private fun isDigitalSource(sourceType: String): Boolean =
        sourceType != "photo_ocr" && !sourceType.startsWith("photo")

    private suspend fun applyAccountExpenseDelta(accountId: String, expenseDeltaCents: Long) {
        if (expenseDeltaCents == 0L) return
        val acc = dao.getAccountById(accountId) ?: return
        val kind = runCatching { AccountKind.valueOf(acc.kind) }.getOrDefault(AccountKind.OPERATIONAL)
        val balanceChange = when (kind) {
            AccountKind.CREDIT_CARD -> +expenseDeltaCents
            AccountKind.OPERATIONAL, AccountKind.RESERVE -> -expenseDeltaCents
        }
        dao.adjustAccountBalance(accountId, balanceChange)
    }

    suspend fun ensureMonthBudgets(month: String, isSample: Boolean = false) {
        // Real user accounts never get unsolicited/fake default budgets.
        // Only Sample Mode seeds example monthly limits (marked isSample = true).
        if (!isSample) return
        val defaults = CanonicalTaxonomy.ALL_CATEGORIES.map { cat ->
            MonthlyBudgetEntity(
                month = month,
                categoryCode = cat.name,
                limitCents = cat.defaultMonthlyBudgetCents,
                rolloverEnabled = false,
                isSample = true,
            )
        }
        dao.insertMonthlyBudgetsIgnore(defaults)
    }

    suspend fun syncBillsBudgetToObligations(yearMonth: YearMonth) = db.withTransaction {
        val billsSum = dao.getAllObligations().filter { it.active }.sumOf { it.amountCents }
        dao.upsertMonthlyBudget(
            MonthlyBudgetEntity(
                month = yearMonth.toString(),
                categoryCode = Category.BILLS_AND_RENT.name,
                limitCents = billsSum,
                rolloverEnabled = false,
                isSample = false,
            )
        )
    }

    suspend fun clearMonthBudgetLimits(yearMonth: YearMonth) = db.withTransaction {
        dao.clearRealBudgetsForMonth(yearMonth.toString())
    }

    // ---- Accounts, Incomes, Transfers, Obligations, Goals ----

    suspend fun addAccount(
        id: String,
        name: String,
        kind: AccountKind,
        balanceCents: Long,
        creditLimitCents: Long = 0L,
        isSample: Boolean = false,
    ) {
        val normalizedBalance = if (kind == AccountKind.CREDIT_CARD) balanceCents.coerceAtLeast(0L) else balanceCents
        val normalizedLimit = if (kind == AccountKind.CREDIT_CARD) creditLimitCents.coerceAtLeast(0L) else 0L
        dao.upsertAccount(
            AccountEntity(
                id = id.trim(),
                name = name.trim(),
                kind = kind.name,
                balanceCents = normalizedBalance,
                creditLimitCents = normalizedLimit,
                archived = false,
                isSample = isSample,
            )
        )
    }

    suspend fun updateAccount(
        id: String,
        name: String,
        kind: AccountKind,
        balanceCents: Long,
        creditLimitCents: Long = 0L,
    ) {
        val normalizedBalance = if (kind == AccountKind.CREDIT_CARD) balanceCents.coerceAtLeast(0L) else balanceCents
        val normalizedLimit = if (kind == AccountKind.CREDIT_CARD) creditLimitCents.coerceAtLeast(0L) else 0L
        dao.updateAccountFields(
            id = id,
            name = name.trim(),
            kind = kind.name,
            balanceCents = normalizedBalance,
            creditLimitCents = normalizedLimit,
        )
    }

    suspend fun renameAccount(id: String, newName: String) {
        dao.renameAccount(id, newName.trim())
    }

    suspend fun archiveAccount(id: String) {
        dao.setAccountArchived(id, true)
    }

    suspend fun getAccount(id: String): AccountRecord? = dao.getAccountById(id)?.toRecord()

    suspend fun getAllAccounts(): List<AccountRecord> = dao.getActiveAccounts().map { it.toRecord() }

    suspend fun addIncome(
        title: String,
        amountCents: Long,
        accountId: String,
        date: LocalDate = clockDate(),
        isSample: Boolean = false,
    ): Long = db.withTransaction {
        require(amountCents > 0L) { "Income must be positive" }
        val id = dao.insertIncome(
            IncomeEntryEntity(
                dateIso = date.toString(),
                title = title.trim(),
                amountCents = amountCents,
                accountId = accountId,
                isSample = isSample,
            )
        )
        val acc = dao.getAccountById(accountId)
        if (acc != null) {
            val kind = runCatching { AccountKind.valueOf(acc.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val delta = if (kind == AccountKind.CREDIT_CARD) -amountCents else amountCents
            dao.adjustAccountBalance(accountId, delta)
        }
        id
    }

    suspend fun updateIncome(
        incomeId: Long,
        title: String,
        amountCents: Long,
        accountId: String,
        date: LocalDate? = null,
    ) = db.withTransaction {
        require(amountCents > 0L) { "Income must be positive" }
        val existing = dao.getIncomeById(incomeId) ?: return@withTransaction
        if (existing.deleted) return@withTransaction
        // Reverse previous income impact
        val oldAcc = dao.getAccountById(existing.accountId)
        if (oldAcc != null) {
            val oldKind = runCatching { AccountKind.valueOf(oldAcc.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val revDelta = if (oldKind == AccountKind.CREDIT_CARD) +existing.amountCents else -existing.amountCents
            dao.adjustAccountBalance(existing.accountId, revDelta)
        }
        // Apply updated income impact
        val newAcc = dao.getAccountById(accountId)
        if (newAcc != null) {
            val newKind = runCatching { AccountKind.valueOf(newAcc.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val newDelta = if (newKind == AccountKind.CREDIT_CARD) -amountCents else +amountCents
            dao.adjustAccountBalance(accountId, newDelta)
        }
        dao.updateIncome(
            existing.copy(
                title = title.trim(),
                amountCents = amountCents,
                accountId = accountId,
                dateIso = (date ?: LocalDate.parse(existing.dateIso)).toString(),
            )
        )
    }

    suspend fun deleteIncome(incomeId: Long) = db.withTransaction {
        val existing = dao.getIncomeById(incomeId) ?: return@withTransaction
        if (existing.deleted) return@withTransaction
        val acc = dao.getAccountById(existing.accountId)
        if (acc != null) {
            val kind = runCatching { AccountKind.valueOf(acc.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val revDelta = if (kind == AccountKind.CREDIT_CARD) +existing.amountCents else -existing.amountCents
            dao.adjustAccountBalance(existing.accountId, revDelta)
        }
        dao.softDeleteIncome(incomeId)
    }

    suspend fun recordTransfer(
        fromAccountId: String,
        toAccountId: String,
        amountCents: Long,
        date: LocalDate = clockDate(),
        note: String = "",
        isSample: Boolean = false,
    ): Long = db.withTransaction {
        require(amountCents > 0L) { "Transfer amount must be positive" }
        require(fromAccountId != toAccountId) { "Transfer accounts must be distinct" }
        val from = dao.getAccountById(fromAccountId)
            ?: throw IllegalArgumentException("Source account not found: $fromAccountId")
        val to = dao.getAccountById(toAccountId)
            ?: throw IllegalArgumentException("Destination account not found: $toAccountId")

        val fromKind = AccountKind.valueOf(from.kind)
        val toKind = AccountKind.valueOf(to.kind)
        val fromDelta = if (fromKind == AccountKind.CREDIT_CARD) +amountCents else -amountCents
        val toDelta = when (toKind) {
            AccountKind.CREDIT_CARD -> -minOf(amountCents, to.balanceCents.coerceAtLeast(0L))
            AccountKind.OPERATIONAL, AccountKind.RESERVE -> +amountCents
        }
        dao.adjustAccountBalance(fromAccountId, fromDelta)
        dao.adjustAccountBalance(toAccountId, toDelta)
        dao.insertTransfer(
            AccountTransferEntity(
                fromAccountId = fromAccountId,
                toAccountId = toAccountId,
                amountCents = amountCents,
                dateIso = date.toString(),
                note = note.trim(),
                isSample = isSample,
            )
        )
    }

    suspend fun deleteTransfer(transferId: Long) = db.withTransaction {
        val t = dao.getTransferById(transferId) ?: return@withTransaction
        val from = dao.getAccountById(t.fromAccountId)
        val to = dao.getAccountById(t.toAccountId)
        if (from != null) {
            val fromKind = runCatching { AccountKind.valueOf(from.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val revFrom = if (fromKind == AccountKind.CREDIT_CARD) -t.amountCents else +t.amountCents
            dao.adjustAccountBalance(t.fromAccountId, revFrom)
        }
        if (to != null) {
            val toKind = runCatching { AccountKind.valueOf(to.kind) }.getOrDefault(AccountKind.OPERATIONAL)
            val revTo = if (toKind == AccountKind.CREDIT_CARD) +t.amountCents else -t.amountCents
            dao.adjustAccountBalance(t.toAccountId, revTo)
        }
        dao.deleteTransfer(transferId)
    }

    suspend fun upsertObligation(
        id: Long,
        title: String,
        category: Category,
        amountCents: Long,
        dueDay: Int,
        accountId: String,
        settledMonth: YearMonth? = null,
        isSample: Boolean = false,
    ): Long = dao.upsertObligation(
        ScheduledObligationEntity(
            id = id,
            title = title.trim(),
            categoryCode = category.name,
            amountCents = amountCents,
            dueDay = dueDay.coerceIn(1, 31),
            accountId = accountId,
            settledMonth = settledMonth?.toString(),
            active = true,
            isSample = isSample,
        )
    )

    suspend fun deleteObligation(obligationId: Long) {
        dao.deleteObligation(obligationId)
    }

    suspend fun settleObligationManually(
        obligationId: Long,
        yearMonth: YearMonth = YearMonth.from(clockDate()),
        paidFromAccountId: String? = null,
    ) = db.withTransaction {
        val obl = dao.getObligationById(obligationId) ?: return@withTransaction
        val domain = obl.toDomain()
        if (!domain.isUnpaidFor(yearMonth)) return@withTransaction
        val targetAccountId = paidFromAccountId?.takeIf { it.isNotBlank() } ?: obl.accountId
        // Atomic: debit account + log visible expense in History/Budget + mark obligation settled -> net Safe-to-Spend delta == 0
        applyAccountExpenseDelta(targetAccountId, obl.amountCents)
        val payDate = clockDate().let { d ->
            if (YearMonth.from(d) == yearMonth) d else yearMonth.atDay(minOf(obl.dueDay, yearMonth.lengthOfMonth()))
        }
        dao.insertManualTransaction(
            ManualTransactionEntity(
                txDateIso = payDate.toString(),
                txMonth = yearMonth.toString(),
                title = obl.title,
                categoryCode = obl.categoryCode,
                amountCents = obl.amountCents,
                accountId = targetAccountId,
                note = "oblig:$obligationId:$yearMonth",
                isSample = obl.isSample,
            )
        )
        dao.markObligationSettled(obligationId, yearMonth.toString())
    }

    suspend fun unsettleObligation(
        obligationId: Long,
        yearMonth: YearMonth = YearMonth.from(clockDate()),
    ) = db.withTransaction {
        val obl = dao.getObligationById(obligationId) ?: return@withTransaction
        if (obl.settledMonth != yearMonth.toString()) return@withTransaction
        val tag = "oblig:$obligationId:$yearMonth"
        val linkedTx = dao.getAllManualTransactions().firstOrNull { it.note == tag }
        if (linkedTx != null) {
            applyAccountExpenseDelta(linkedTx.accountId, -linkedTx.amountCents)
            dao.softDeleteManualTransaction(linkedTx.id)
        } else {
            applyAccountExpenseDelta(obl.accountId, -obl.amountCents)
        }
        dao.markObligationSettled(obligationId, null)
    }

    suspend fun upsertGoal(
        id: Long,
        title: String,
        allocatedCents: Long,
        targetCents: Long,
        isSample: Boolean = false,
    ): Long = dao.upsertGoal(
        SavingsGoalEntity(
            id = id,
            title = title.trim(),
            allocatedCents = allocatedCents.coerceAtLeast(0L),
            targetCents = targetCents.coerceAtLeast(1L),
            isSample = isSample,
        )
    )

    suspend fun contributeToGoal(goalId: Long, deltaCents: Long) = db.withTransaction {
        val existing = dao.getGoalById(goalId) ?: return@withTransaction
        val nextAllocated = (existing.allocatedCents + deltaCents).coerceAtLeast(0L)
        dao.upsertGoal(existing.copy(allocatedCents = nextAllocated))
    }

    suspend fun deleteGoal(goalId: Long) {
        dao.deleteGoal(goalId)
    }

    private fun parsePhotoUris(json: String?): List<String> {
        if (json.isNullOrBlank() || json == "[]") return emptyList()
        return runCatching {
            gson.fromJson(json, Array<String>::class.java)?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    suspend fun recordQuickExpense(
        amountCents: Long,
        category: Category,
        title: String = category.labelBg,
        accountId: String = "card_main",
        date: LocalDate = clockDate(),
        note: String = "",
        photoUris: List<String> = emptyList(),
        isSample: Boolean = false,
    ): Long = db.withTransaction {
        require(amountCents > 0L) { "Expense must be positive" }
        val ym = YearMonth.from(date)
        ensureMonthBudgets(ym.toString(), isSample)
        val txId = dao.insertManualTransaction(
            ManualTransactionEntity(
                txDateIso = date.toString(),
                txMonth = ym.toString(),
                title = title.trim().ifEmpty { category.labelBg },
                categoryCode = category.name,
                amountCents = amountCents,
                accountId = accountId,
                note = note.trim(),
                photoUrisJson = gson.toJson(photoUris),
                isSample = isSample,
            )
        )
        applyAccountExpenseDelta(accountId, amountCents)
        // Auto-match obligation with 0 extra debit
        val unpaid = dao.getAllObligations().map { it.toDomain() }
        val matchedId = ObligationMatcher.matchExpense(category, amountCents, date, ym, unpaid)
        if (matchedId != null) {
            dao.markObligationSettled(matchedId, ym.toString())
        }
        txId
    }

    suspend fun updateManualTransaction(
        txId: Long,
        title: String,
        category: Category,
        amountCents: Long,
        accountId: String,
        note: String = "",
        date: LocalDate? = null,
        photoUris: List<String>? = null,
    ) = db.withTransaction {
        require(amountCents > 0L) { "Expense must be positive" }
        val existing = dao.getManualTransactionById(txId) ?: return@withTransaction
        if (existing.deleted) return@withTransaction
        // Reverse old account debit, apply new account debit
        applyAccountExpenseDelta(existing.accountId, -existing.amountCents)
        applyAccountExpenseDelta(accountId, +amountCents)
        val finalDate = date ?: LocalDate.parse(existing.txDateIso)
        dao.updateManualTransaction(
            existing.copy(
                txDateIso = finalDate.toString(),
                txMonth = YearMonth.from(finalDate).toString(),
                title = title.trim().ifEmpty { category.labelBg },
                categoryCode = category.name,
                amountCents = amountCents,
                accountId = accountId,
                note = note.trim(),
                photoUrisJson = photoUris?.let { gson.toJson(it) } ?: existing.photoUrisJson,
            )
        )
    }

    suspend fun deleteManualTransaction(txId: Long) = db.withTransaction {
        val existing = dao.getManualTransactionById(txId) ?: return@withTransaction
        if (existing.deleted) return@withTransaction
        applyAccountExpenseDelta(existing.accountId, -existing.amountCents)
        dao.softDeleteManualTransaction(txId)
    }

    suspend fun deleteReceipt(receiptId: Long) = db.withTransaction {
        val existing = dao.getReceiptById(receiptId) ?: return@withTransaction
        if (existing.deleted) return@withTransaction
        applyAccountExpenseDelta(existing.accountId, -existing.totalCents)
        dao.softDeleteReceipt(receiptId)
    }

    suspend fun changeReceiptAccount(receiptId: Long, newAccountId: String) = db.withTransaction {
        val existing = dao.getReceiptById(receiptId) ?: return@withTransaction
        if (existing.deleted || existing.accountId == newAccountId) return@withTransaction
        applyAccountExpenseDelta(existing.accountId, -existing.totalCents)
        applyAccountExpenseDelta(newAccountId, +existing.totalCents)
        dao.updateReceiptAccount(receiptId, newAccountId)
    }

    suspend fun updateMonthlyBudget(yearMonth: YearMonth, category: Category, limitCents: Long) {
        if (limitCents <= 0L) {
            dao.deleteMonthlyBudget(yearMonth.toString(), category.name)
        } else {
            dao.upsertMonthlyBudget(
                MonthlyBudgetEntity(
                    month = yearMonth.toString(),
                    categoryCode = category.name,
                    limitCents = limitCents,
                    rolloverEnabled = false,
                    isSample = false,
                )
            )
        }
    }

    suspend fun getLearnedRulesMap(): Map<String, Category> =
        dao.getAllCorrections().associate { row ->
            row.pattern to runCatching { Category.valueOf(row.categoryCode) }.getOrDefault(Category.OTHER)
        }

    // ---- Transactional 2-Step Dedup & Atomic Receipt Upgrade (ADR-0003) ----

    suspend fun ingestReceipt(
        parsed: ParsedReceipt,
        accountId: String = "card_main",
        isSample: Boolean = false,
        resolution: DuplicateResolution = DuplicateResolution.AUTO,
        attachmentUri: String? = null,
        attachmentMimeType: String = "image/jpeg",
        onCancelInFlightOcr: ((Long) -> Unit)? = null,
    ): IngestOutcome = db.withTransaction {
        val monthStr = YearMonth.from(parsed.receiptDate).toString()
        ensureMonthBudgets(monthStr, isSample)
        val learnedRules = getLearnedRulesMap()

        // Explicit merge resolution
        if (resolution is DuplicateResolution.MERGE_INTO) {
            val target = dao.getReceiptById(resolution.targetReceiptId)
            if (target != null) {
                return@withTransaction upgradeExistingReceipt(
                    existing = target,
                    incoming = parsed,
                    learnedRules = learnedRules,
                    attachmentUri = attachmentUri,
                    attachmentMimeType = attachmentMimeType,
                    onCancelInFlightOcr = onCancelInFlightOcr,
                )
            }
        }

        // Step 1: Exact NRA Fiscal QR deduplication / upgrade (strictly isolated by isSample cohort)
        val qrKey = parsed.qrPayload?.trim()?.takeIf { it.isNotEmpty() }
        if (qrKey != null && resolution != DuplicateResolution.KEEP_SEPARATE) {
            val existingByQr = dao.findReceiptByQr(qrKey, isSample)
            if (existingByQr != null) {
                if (!isDigitalSource(existingByQr.sourceType) && isDigitalSource(parsed.sourceType)) {
                    return@withTransaction upgradeExistingReceipt(
                        existing = existingByQr,
                        incoming = parsed,
                        learnedRules = learnedRules,
                        attachmentUri = attachmentUri,
                        attachmentMimeType = attachmentMimeType,
                        onCancelInFlightOcr = onCancelInFlightOcr,
                    )
                }
                return@withTransaction IngestOutcome.DuplicateSkipped(existingByQr.id)
            }
        }

        // Step 2: Non-QR fallback check on (merchantSlug, receiptDate) within same isSample cohort
        if (resolution == DuplicateResolution.AUTO) {
            val sameDay = dao.findReceiptsByMerchantAndDate(parsed.merchantSlug, parsed.receiptDate.toString(), isSample)
            if (sameDay.isNotEmpty()) {
                val closeTotalMatches = sameDay.filter { abs(it.totalCents - parsed.totalCents) <= 2L }

                if (isDigitalSource(parsed.sourceType)) {
                    // Single prior photo_ocr matching within +/-2 cents OR unreconciled non-QR photo -> atomic upgrade!
                    val upgradeCandidates = sameDay.filter { existing ->
                        !isDigitalSource(existing.sourceType) && (
                            abs(existing.totalCents - parsed.totalCents) <= 2L ||
                                (existing.qrPayload == null && !existing.sumReconciled)
                            )
                    }
                    if (upgradeCandidates.size == 1) {
                        return@withTransaction upgradeExistingReceipt(
                            existing = upgradeCandidates.first(),
                            incoming = parsed,
                            learnedRules = learnedRules,
                            attachmentUri = attachmentUri,
                            attachmentMimeType = attachmentMimeType,
                            onCancelInFlightOcr = onCancelInFlightOcr,
                        )
                    }
                    if (closeTotalMatches.isNotEmpty()) {
                        return@withTransaction IngestOutcome.AmbiguousMatchNeedsChoice(closeTotalMatches.map { it.id })
                    }
                } else {
                    // Incoming photo matching existing receipt within +/-2 cents -> ask user Merge vs Keep Separate!
                    if (closeTotalMatches.isNotEmpty()) {
                        return@withTransaction IngestOutcome.AmbiguousMatchNeedsChoice(closeTotalMatches.map { it.id })
                    }
                }
            }
        }

        // Step 3: Fresh receipt insertion + single Operational Account debit
        val receiptId = dao.insertReceipt(
            ReceiptEntity(
                sourceType = parsed.sourceType,
                fileName = parsed.fileName,
                merchantName = parsed.merchantName,
                merchantSlug = parsed.merchantSlug,
                eik = parsed.eik,
                storeAddress = parsed.storeAddress,
                receiptDateIso = parsed.receiptDate.toString(),
                receiptMonth = monthStr,
                receiptTime = parsed.receiptTime,
                currencyDetected = parsed.currencyDetected,
                totalCents = parsed.totalCents,
                itemsSumCents = parsed.itemsSumCents,
                sumDeltaCents = parsed.sumDeltaCents,
                sumReconciled = parsed.sumReconciled,
                qrVerified = parsed.qrVerified,
                qrPayload = if (resolution == DuplicateResolution.KEEP_SEPARATE) null else qrKey,
                accountId = accountId,
                rawText = parsed.rawLines.joinToString("\n"),
                vatJson = gson.toJson(parsed.vatLines),
                warningsJson = gson.toJson(parsed.warnings),
                isSample = isSample,
            )
        )

        val itemEntities = parsed.items.map { item ->
            toItemEntity(receiptId, item, parsed.merchantName, learnedRules, priorManualByKey = emptyMap(), priorManualByPrice = emptyMap(), isSample = isSample)
        }
        dao.insertItems(itemEntities)

        if (!attachmentUri.isNullOrBlank()) {
            dao.insertAttachment(
                ReceiptAttachmentEntity(
                    receiptId = receiptId,
                    uriString = attachmentUri,
                    mimeType = attachmentMimeType,
                    isSample = isSample,
                )
            )
        }

        // Single debit to parent account
        applyAccountExpenseDelta(accountId, parsed.totalCents)

        // Auto-match obligation with 0 extra debit if single dominant category matches
        val dominantCat = itemEntities
            .filter { !it.isDiscount && !it.isSyntheticAdjustment }
            .groupBy { it.categoryCode }
            .maxByOrNull { entry -> entry.value.sumOf { it.lineTotalCents } }
            ?.key
            ?.let { runCatching { Category.valueOf(it) }.getOrNull() }
        if (dominantCat != null) {
            val ym = YearMonth.from(parsed.receiptDate)
            val unpaid = dao.getAllObligations().map { it.toDomain() }
            val matchedObl = ObligationMatcher.matchExpense(dominantCat, parsed.totalCents, parsed.receiptDate, ym, unpaid)
            if (matchedObl != null) {
                dao.markObligationSettled(matchedObl, ym.toString())
            }
        }

        IngestOutcome.Created(receiptId)
    }

    private suspend fun upgradeExistingReceipt(
        existing: ReceiptEntity,
        incoming: ParsedReceipt,
        learnedRules: Map<String, Category>,
        attachmentUri: String?,
        attachmentMimeType: String,
        onCancelInFlightOcr: ((Long) -> Unit)?,
    ): IngestOutcome.UpgradedFromPhoto {
        // Cancel any in-flight OCR job for this receipt before upgrading
        onCancelInFlightOcr?.invoke(existing.id)

        // Snapshot prior manual corrections before replacing OCR line items
        val oldItems = dao.getItemsForReceipt(existing.id)
        val manualByKey = oldItems
            .filter { it.manuallyCorrected }
            .associate { it.normalizedName.lowercase().trim() to Category.valueOf(it.categoryCode) }
        val manualByPrice = oldItems
            .filter { it.manuallyCorrected }
            .associate { it.lineTotalCents to Category.valueOf(it.categoryCode) }

        // Delta debit strictly equals new_total - old_total (0 when totals match -> zero double-debit!)
        val deltaCents = incoming.totalCents - existing.totalCents
        applyAccountExpenseDelta(existing.accountId, deltaCents)

        dao.updateReceipt(
            existing.copy(
                sourceType = incoming.sourceType,
                fileName = incoming.fileName,
                merchantName = incoming.merchantName,
                merchantSlug = incoming.merchantSlug,
                eik = incoming.eik.ifEmpty { existing.eik },
                storeAddress = incoming.storeAddress.ifEmpty { existing.storeAddress },
                totalCents = incoming.totalCents,
                itemsSumCents = incoming.itemsSumCents,
                sumDeltaCents = incoming.sumDeltaCents,
                sumReconciled = incoming.sumReconciled,
                qrVerified = incoming.qrVerified || existing.qrVerified,
                qrPayload = existing.qrPayload ?: incoming.qrPayload,
                rawText = incoming.rawLines.joinToString("\n").ifEmpty { existing.rawText },
                vatJson = gson.toJson(incoming.vatLines),
                warningsJson = gson.toJson(incoming.warnings),
            )
        )

        dao.deleteItemsForReceipt(existing.id)
        val newItems = incoming.items.map { item ->
            toItemEntity(existing.id, item, incoming.merchantName, learnedRules, manualByKey, manualByPrice, existing.isSample)
        }
        dao.insertItems(newItems)

        if (!attachmentUri.isNullOrBlank()) {
            dao.insertAttachment(
                ReceiptAttachmentEntity(
                    receiptId = existing.id,
                    uriString = attachmentUri,
                    mimeType = attachmentMimeType,
                    isSample = existing.isSample,
                )
            )
        }

        return IngestOutcome.UpgradedFromPhoto(receiptId = existing.id, deltaCents = deltaCents)
    }

    private fun toItemEntity(
        receiptId: Long,
        item: ParsedLineItem,
        merchantName: String,
        learnedRules: Map<String, Category>,
        priorManualByKey: Map<String, Category>,
        priorManualByPrice: Map<Long, Category>,
        isSample: Boolean,
    ): ReceiptItemEntity {
        val normKey = item.normalizedName.lowercase().trim()
        val preservedManualCat = priorManualByKey[normKey] ?: priorManualByPrice[item.lineTotalCents]
        if (preservedManualCat != null) {
            return ReceiptItemEntity(
                receiptId = receiptId,
                rawName = item.rawName,
                normalizedName = item.normalizedName,
                qty = item.qty,
                unitPriceCents = item.unitPriceCents,
                lineTotalCents = item.lineTotalCents,
                vatGroup = item.vatGroup,
                categoryCode = preservedManualCat.name,
                categoryDetail = "Потребителска корекция",
                confidence = 1.0,
                isDiscount = item.isDiscount,
                isSyntheticAdjustment = item.isSyntheticAdjustment,
                manuallyCorrected = true,
                matchedRule = "preserved_manual",
                isSample = isSample,
            )
        }
        // Re-check learned rules (0.99 precedence) when available
        val reclassified = if (learnedRules.isNotEmpty() && !item.isSyntheticAdjustment) {
            CategoryClassifier.classify(item.rawName, merchant = merchantName, learnedRules = learnedRules)
        } else {
            null
        }
        val finalCat = if (reclassified != null && reclassified.matchedRule.startsWith("learned:")) {
            reclassified.category
        } else {
            item.category
        }
        val finalConf = if (reclassified != null && reclassified.matchedRule.startsWith("learned:")) {
            0.99
        } else {
            item.confidence
        }
        val finalRule = if (reclassified != null && reclassified.matchedRule.startsWith("learned:")) {
            reclassified.matchedRule
        } else {
            item.matchedRule
        }

        return ReceiptItemEntity(
            receiptId = receiptId,
            rawName = item.rawName,
            normalizedName = item.normalizedName,
            qty = item.qty,
            unitPriceCents = item.unitPriceCents,
            lineTotalCents = item.lineTotalCents,
            vatGroup = item.vatGroup,
            categoryCode = finalCat.name,
            categoryDetail = item.categoryDetail,
            confidence = finalConf,
            isDiscount = item.isDiscount,
            isSyntheticAdjustment = item.isSyntheticAdjustment,
            manuallyCorrected = false,
            matchedRule = finalRule,
            isSample = isSample,
        )
    }

    suspend fun correctLineItem(
        itemId: Long,
        newCategory: Category,
        rememberRule: Boolean = true,
    ) = db.withTransaction {
        val item = dao.getItemById(itemId) ?: throw IllegalArgumentException("Item not found: $itemId")
        dao.updateItem(
            item.copy(
                categoryCode = newCategory.name,
                categoryDetail = "Потребителско правило",
                confidence = 1.0,
                manuallyCorrected = true,
                matchedRule = "manual",
            )
        )
        if (rememberRule) {
            val pat = item.normalizedName.lowercase().trim().take(48)
            if (pat.isNotEmpty()) {
                val existing = dao.getAllCorrections().firstOrNull { it.pattern == pat }
                dao.upsertCorrection(
                    CategoryCorrectionEntity(
                        pattern = pat,
                        categoryCode = newCategory.name,
                        hits = (existing?.hits ?: 0) + 1,
                        isSample = false,
                    )
                )
            }
        }
    }

    // ---- Queries & Reactive Flows ----

    suspend fun getAllReceipts(): List<ReceiptSummaryRecord> {
        val receipts = dao.getAllReceipts()
        val itemsByReceipt = dao.getAllItems().groupBy { it.receiptId }
        return receipts.map { r ->
            ReceiptSummaryRecord(
                id = r.id,
                sourceType = r.sourceType,
                merchantName = r.merchantName,
                merchantSlug = r.merchantSlug,
                receiptDate = LocalDate.parse(r.receiptDateIso),
                receiptTime = r.receiptTime,
                totalCents = r.totalCents,
                sumReconciled = r.sumReconciled,
                qrVerified = r.qrVerified,
                qrPayload = r.qrPayload,
                accountId = r.accountId,
                isSample = r.isSample,
                items = (itemsByReceipt[r.id] ?: emptyList()).map { it.toRecord() },
            )
        }
    }

    suspend fun getReceiptItems(receiptId: Long): List<ReceiptItemRecord> =
        dao.getItemsForReceipt(receiptId).map { it.toRecord() }

    suspend fun getPriceHistoryItems(): List<PriceHistoryItem> =
        dao.getPriceRadarRows().map { row ->
            PriceHistoryItem(
                rawName = row.rawName,
                normalizedName = row.normalizedName,
                qty = row.qty,
                unitPriceCents = row.unitPriceCents,
                lineTotalCents = row.lineTotalCents,
                store = row.merchantName,
                date = LocalDate.parse(row.receiptDateIso),
                isRefundOrDiscount = row.isDiscount,
            )
        }

    suspend fun computeBudgetState(
        yearMonth: YearMonth,
        preloadedObligations: List<ScheduledObligationEntity>? = null,
    ): BudgetState {
        val monthStr = yearMonth.toString()
        val limits = dao.getMonthlyBudgets(monthStr).associate { it.categoryCode to it.limitCents }
        val receiptSpend = dao.getReceiptCategorySpendForMonth(monthStr).associateBy { it.categoryCode }
        val manualSpend = dao.getManualCategorySpendForMonth(monthStr).associateBy { it.categoryCode }
        val obligationsSum = (preloadedObligations ?: dao.getAllObligations()).filter { it.active }.sumOf { it.amountCents }

        val catRecords = CanonicalTaxonomy.ALL_CATEGORIES.map { cat ->
            val r = receiptSpend[cat.name]
            val m = manualSpend[cat.name]
            CategorySpendRecord(
                category = cat,
                // Zero fake defaults: 0L means "no limit set yet" unless explicitly configured or in Sample Mode
                limitCents = limits[cat.name] ?: 0L,
                spentCents = (r?.totalCents ?: 0L) + (m?.totalCents ?: 0L),
                itemCount = (r?.itemCount ?: 0) + (m?.itemCount ?: 0),
                loyaltyDiscountsCents = r?.discountCents ?: 0L,
            )
        }

        val superGroups = SuperGroup.entries.map { sg ->
            val cats = catRecords.filter { it.category.superGroup == sg }
            SuperGroupSpendRecord(
                superGroup = sg,
                limitCents = cats.sumOf { it.limitCents },
                spentCents = cats.sumOf { it.spentCents },
                categories = cats,
            )
        }

        return BudgetState(
            yearMonth = yearMonth,
            totalLimitCents = catRecords.sumOf { it.limitCents },
            totalSpentCents = catRecords.sumOf { it.spentCents },
            obligationsSumCents = obligationsSum,
            superGroups = superGroups,
        )
    }

    private suspend fun buildAccountNameMap(): Map<String, String> =
        dao.getAllAccounts().associate { it.id to it.name }

    suspend fun computeMonthCashFlow(yearMonth: YearMonth): MonthCashFlowSummary {
        val monthPrefix = yearMonth.toString()
        val incomes = dao.getAllIncomes()
            .filter { it.dateIso.startsWith(monthPrefix) }
            .sumOf { it.amountCents }
        val receiptSpend = dao.getReceiptCategorySpendForMonth(monthPrefix).sumOf { it.totalCents }
        val manualSpend = dao.getManualCategorySpendForMonth(monthPrefix).sumOf { it.totalCents }
        return MonthCashFlowSummary(
            yearMonth = yearMonth,
            totalIncomeCents = incomes,
            totalExpenseCents = (receiptSpend + manualSpend).coerceAtLeast(0L),
        )
    }

    suspend fun computeUnifiedHistory(yearMonth: YearMonth? = null): List<UnifiedHistoryEntry> {
        val accNames = buildAccountNameMap()
        val monthFilter = yearMonth?.toString()

        val receiptEntries = getAllReceipts()
            .filter { monthFilter == null || it.receiptDate.toString().startsWith(monthFilter) }
            .map { rec ->
                UnifiedHistoryEntry.ReceiptEntry(
                    receipt = rec,
                    accountName = accNames[rec.accountId] ?: rec.accountId,
                )
            }

        val expenseEntries = dao.getAllManualTransactions()
            .filter { monthFilter == null || it.txMonth == monthFilter }
            .map { tx ->
                UnifiedHistoryEntry.ExpenseEntry(
                    ManualExpenseRecord(
                        id = tx.id,
                        date = LocalDate.parse(tx.txDateIso),
                        title = tx.title,
                        category = runCatching { Category.valueOf(tx.categoryCode) }.getOrDefault(Category.OTHER),
                        amountCents = tx.amountCents,
                        accountId = tx.accountId,
                        accountName = accNames[tx.accountId] ?: tx.accountId,
                        note = tx.note,
                        photoUris = parsePhotoUris(tx.photoUrisJson),
                        isSample = tx.isSample,
                    )
                )
            }

        val incomeEntries = dao.getAllIncomes()
            .filter { monthFilter == null || it.dateIso.startsWith(monthFilter) }
            .map { inc ->
                UnifiedHistoryEntry.IncomeEntry(
                    IncomeRecord(
                        id = inc.id,
                        date = LocalDate.parse(inc.dateIso),
                        title = inc.title,
                        amountCents = inc.amountCents,
                        accountId = inc.accountId,
                        accountName = accNames[inc.accountId] ?: inc.accountId,
                        isSample = inc.isSample,
                    )
                )
            }

        val transferEntries = dao.getAllTransfers()
            .filter { monthFilter == null || it.dateIso.startsWith(monthFilter) }
            .map { tr ->
                UnifiedHistoryEntry.TransferEntry(
                    TransferRecord(
                        id = tr.id,
                        date = LocalDate.parse(tr.dateIso),
                        fromAccountId = tr.fromAccountId,
                        fromAccountName = accNames[tr.fromAccountId] ?: tr.fromAccountId,
                        toAccountId = tr.toAccountId,
                        toAccountName = accNames[tr.toAccountId] ?: tr.toAccountId,
                        amountCents = tr.amountCents,
                        note = tr.note,
                        isSample = tr.isSample,
                    )
                )
            }

        return (receiptEntries + expenseEntries + incomeEntries + transferEntries)
            .sortedWith(compareByDescending<UnifiedHistoryEntry> { it.sortDate }.thenByDescending { it.sortId })
    }

    suspend fun computeMonthlyAnalytics(yearMonth: YearMonth): MonthlyAnalyticsState {
        val monthStr = yearMonth.toString()
        val accounts = dao.getActiveAccounts().map { it.toRecord() }
        val opTotal = accounts.filter { it.kind == AccountKind.OPERATIONAL }.sumOf { it.balanceCents }
        val resTotal = accounts.filter { it.kind == AccountKind.RESERVE }.sumOf { it.balanceCents }
        val ccOwed = accounts.filter { it.kind == AccountKind.CREDIT_CARD }.sumOf { it.balanceCents.coerceAtLeast(0L) }
        val ccLimit = accounts.filter { it.kind == AccountKind.CREDIT_CARD }.sumOf { it.creditLimitCents.coerceAtLeast(0L) }
        val budget = computeBudgetState(yearMonth)
        val cashFlow = computeMonthCashFlow(yearMonth)
        val activeCategories = budget.superGroups
            .flatMap { it.categories }
            .filter { it.spentCents > 0L }
            .sortedByDescending { it.spentCents }
        val merchants = dao.getAllReceipts()
            .filter { it.receiptMonth == monthStr }
            .groupBy { it.merchantName }
            .map { (name, list) ->
                MerchantSpendSummary(
                    merchantName = name,
                    totalCents = list.sumOf { it.totalCents },
                    receiptCount = list.size,
                )
            }
            .sortedByDescending { it.totalCents }
            .take(8)

        val sixMonthTrend = computeSixMonthAssetTrend(yearMonth)

        return MonthlyAnalyticsState(
            yearMonth = yearMonth,
            cashFlow = cashFlow,
            netWorthCents = opTotal + resTotal - ccOwed,
            operationalTotalCents = opTotal,
            reserveTotalCents = resTotal,
            creditCardOwedCents = ccOwed,
            creditCardLimitTotalCents = ccLimit,
            categoryBreakdown = activeCategories,
            topMerchants = merchants,
            sixMonthTrend = sixMonthTrend,
        )
    }

    suspend fun computeSixMonthAssetTrend(endMonth: YearMonth): List<MonthlyTrendPoint> {
        val accounts = dao.getActiveAccounts().map { it.toRecord() }
        val currentNetWorth = accounts.filter { it.kind == AccountKind.OPERATIONAL || it.kind == AccountKind.RESERVE }
            .sumOf { it.balanceCents } -
            accounts.filter { it.kind == AccountKind.CREDIT_CARD }.sumOf { it.balanceCents.coerceAtLeast(0L) }

        val allIncomes = dao.getAllIncomes()
        val allReceipts = dao.getAllReceipts()
        val allManual = dao.getAllManualTransactions()

        fun monthFlow(ym: YearMonth): Pair<Long, Long> {
            val prefix = ym.toString()
            val inc = allIncomes.filter { it.dateIso.startsWith(prefix) }.sumOf { it.amountCents }
            val exp = (
                allReceipts.filter { it.receiptMonth == prefix }.sumOf { it.totalCents } +
                    allManual.filter { it.txMonth == prefix }.sumOf { it.amountCents }
                ).coerceAtLeast(0L)
            return inc to exp
        }

        // Walk backwards from current Net Worth using monthly net cash flows so trend line reconciles cleanly
        val months = (5 downTo 0).map { endMonth.minusMonths(it.toLong()) }
        val flows = months.associateWith { monthFlow(it) }

        // If viewing a historical endMonth earlier than today's month, subtract net flows after endMonth
        val todayMonth = YearMonth.from(clockDate())
        var runningBalance = currentNetWorth
        if (endMonth.isBefore(todayMonth)) {
            var cursor = todayMonth
            while (cursor.isAfter(endMonth)) {
                val (i, e) = monthFlow(cursor)
                runningBalance -= (i - e)
                cursor = cursor.minusMonths(1)
            }
        }

        val endBalances = LinkedHashMap<YearMonth, Long>()
        for (idx in months.indices.reversed()) {
            val ym = months[idx]
            endBalances[ym] = runningBalance
            val (i, e) = flows[ym] ?: (0L to 0L)
            runningBalance -= (i - e)
        }

        return months.map { ym ->
            val (i, e) = flows[ym] ?: (0L to 0L)
            MonthlyTrendPoint(
                yearMonth = ym,
                endBalanceCents = endBalances[ym] ?: 0L,
                incomeCents = i,
                expenseCents = e,
            )
        }
    }

    suspend fun computePeriodStats(
        anchorMonth: YearMonth,
        period: StatsPeriod,
    ): PeriodStatsState {
        val today = clockDate()
        val weekStart = if (YearMonth.from(today) == anchorMonth) {
            today.minusDays(6)
        } else {
            anchorMonth.atEndOfMonth().minusDays(6)
        }
        val weekEnd = if (YearMonth.from(today) == anchorMonth) today else anchorMonth.atEndOfMonth()

        fun matchesDate(dateIso: String): Boolean = when (period) {
            StatsPeriod.ALL -> true
            StatsPeriod.YEARLY -> dateIso.startsWith("${anchorMonth.year}-")
            StatsPeriod.MONTHLY -> dateIso.startsWith(anchorMonth.toString())
            StatsPeriod.WEEKLY -> {
                val d = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return false
                !d.isBefore(weekStart) && !d.isAfter(weekEnd)
            }
        }

        val incomes = dao.getAllIncomes().filter { matchesDate(it.dateIso) }
        val totalInc = incomes.sumOf { it.amountCents }
        val incomeSlices = incomes
            .groupBy { it.title.trim().ifEmpty { "Приход" } }
            .map { (title, list) ->
                val sum = list.sumOf { it.amountCents }
                ChartSliceRecord(
                    key = "inc_$title",
                    label = title,
                    amountCents = sum,
                    sharePct = if (totalInc > 0L) (sum.toDouble() * 100.0) / totalInc.toDouble() else 0.0,
                    itemCount = list.size,
                )
            }
            .sortedByDescending { it.amountCents }

        val catTotals = LinkedHashMap<Category, Pair<Long, Int>>()
        val receipts = dao.getAllReceipts().filter { matchesDate(it.receiptDateIso) }
        val receiptIds = receipts.map { it.id }.toSet()
        if (receiptIds.isNotEmpty()) {
            val allItems = dao.getAllItems().filter { it.receiptId in receiptIds }
            for (it in allItems) {
                val cat = runCatching { Category.valueOf(it.categoryCode) }.getOrDefault(Category.OTHER)
                val prev = catTotals[cat] ?: (0L to 0)
                catTotals[cat] = (prev.first + it.lineTotalCents) to (prev.second + 1)
            }
        }
        val manuals = dao.getAllManualTransactions().filter { matchesDate(it.txDateIso) }
        for (tx in manuals) {
            val cat = runCatching { Category.valueOf(tx.categoryCode) }.getOrDefault(Category.OTHER)
            val prev = catTotals[cat] ?: (0L to 0)
            catTotals[cat] = (prev.first + tx.amountCents) to (prev.second + 1)
        }

        val positiveCats = catTotals.filterValues { it.first > 0L }
        val totalExp = positiveCats.values.sumOf { it.first }
        val expenseSlices = positiveCats.entries
            .sortedByDescending { it.value.first }
            .map { (cat, pair) ->
                ChartSliceRecord(
                    key = cat.name,
                    label = cat.labelBg,
                    amountCents = pair.first,
                    sharePct = if (totalExp > 0L) (pair.first.toDouble() * 100.0) / totalExp.toDouble() else 0.0,
                    itemCount = pair.second,
                    category = cat,
                )
            }

        return PeriodStatsState(
            anchorMonth = anchorMonth,
            period = period,
            totalIncomeCents = totalInc,
            totalExpenseCents = totalExp,
            incomeSlices = incomeSlices,
            expenseSlices = expenseSlices,
        )
    }

    suspend fun computeWeeklyBuckets(yearMonth: YearMonth): List<WeeklyBucket> {
        val entries = computeUnifiedHistory(yearMonth)
        val lastDay = yearMonth.lengthOfMonth()
        val ranges = listOf(1..7, 8..14, 15..21, 22..28, 29..lastDay).filter { !it.isEmpty() }
        return ranges.mapIndexed { idx, range ->
            val start = yearMonth.atDay(range.first)
            val end = yearMonth.atDay(minOf(range.last, lastDay))
            val bucketEntries = entries.filter { !it.sortDate.isBefore(start) && !it.sortDate.isAfter(end) }
            val inc = bucketEntries.filterIsInstance<UnifiedHistoryEntry.IncomeEntry>().sumOf { it.income.amountCents }
            val exp = bucketEntries.sumOf {
                when (it) {
                    is UnifiedHistoryEntry.ReceiptEntry -> it.receipt.totalCents
                    is UnifiedHistoryEntry.ExpenseEntry -> it.expense.amountCents
                    else -> 0L
                }
            }
            WeeklyBucket(
                weekIndex = idx + 1,
                startDate = start,
                endDate = end,
                incomeCents = inc,
                expenseCents = exp,
                entryCount = bucketEntries.size,
            )
        }
    }

    suspend fun computeYearMonthlyBuckets(year: Int): List<MonthlyBucket> {
        val allIncomes = dao.getAllIncomes()
        val allReceipts = dao.getAllReceipts()
        val allManual = dao.getAllManualTransactions()
        return (12 downTo 1).map { m ->
            val ym = YearMonth.of(year, m)
            val prefix = ym.toString()
            val incs = allIncomes.filter { it.dateIso.startsWith(prefix) }
            val recs = allReceipts.filter { it.receiptMonth == prefix }
            val mans = allManual.filter { it.txMonth == prefix }
            MonthlyBucket(
                yearMonth = ym,
                incomeCents = incs.sumOf { it.amountCents },
                expenseCents = (recs.sumOf { it.totalCents } + mans.sumOf { it.amountCents }).coerceAtLeast(0L),
                entryCount = incs.size + recs.size + mans.size,
            )
        }
    }

    suspend fun computeReinforcedFilterSummary(
        yearMonth: YearMonth,
        selectedAccountIds: Set<String>?,
        selectedExpenseCategories: Set<Category>?,
    ): ReinforcedFilterSummary {
        val accounts = dao.getActiveAccounts().map { it.toRecord() }
        val entries = computeUnifiedHistory(yearMonth)
        val totalInc = entries.filterIsInstance<UnifiedHistoryEntry.IncomeEntry>().sumOf { it.income.amountCents }
        val totalExp = entries.sumOf {
            when (it) {
                is UnifiedHistoryEntry.ReceiptEntry -> it.receipt.totalCents
                is UnifiedHistoryEntry.ExpenseEntry -> it.expense.amountCents
                else -> 0L
            }
        }

        val accFilter = selectedAccountIds?.takeIf { it.isNotEmpty() }
        val catFilter = selectedExpenseCategories?.takeIf { it.isNotEmpty() }

        var matchedInc = 0L
        var matchedExp = 0L
        var matchedTransferNet = 0L

        val perAccInc = HashMap<String, Long>()
        val perAccTrIn = HashMap<String, Long>()
        val perAccExp = HashMap<String, Long>()
        val perAccTrOut = HashMap<String, Long>()

        for (entry in entries) {
            when (entry) {
                is UnifiedHistoryEntry.IncomeEntry -> {
                    perAccInc[entry.income.accountId] = (perAccInc[entry.income.accountId] ?: 0L) + entry.income.amountCents
                    if (accFilter == null || entry.income.accountId in accFilter) {
                        matchedInc += entry.income.amountCents
                    }
                }
                is UnifiedHistoryEntry.ExpenseEntry -> {
                    perAccExp[entry.expense.accountId] = (perAccExp[entry.expense.accountId] ?: 0L) + entry.expense.amountCents
                    val accOk = accFilter == null || entry.expense.accountId in accFilter
                    val catOk = catFilter == null || entry.expense.category in catFilter
                    if (accOk && catOk) matchedExp += entry.expense.amountCents
                }
                is UnifiedHistoryEntry.ReceiptEntry -> {
                    perAccExp[entry.receipt.accountId] = (perAccExp[entry.receipt.accountId] ?: 0L) + entry.receipt.totalCents
                    val accOk = accFilter == null || entry.receipt.accountId in accFilter
                    if (accOk) {
                        if (catFilter == null) {
                            matchedExp += entry.receipt.totalCents
                        } else {
                            matchedExp += entry.receipt.items.filter { it.category in catFilter }.sumOf { it.lineTotalCents }
                        }
                    }
                }
                is UnifiedHistoryEntry.TransferEntry -> {
                    perAccTrOut[entry.transfer.fromAccountId] = (perAccTrOut[entry.transfer.fromAccountId] ?: 0L) + entry.transfer.amountCents
                    perAccTrIn[entry.transfer.toAccountId] = (perAccTrIn[entry.transfer.toAccountId] ?: 0L) + entry.transfer.amountCents
                    if (accFilter != null) {
                        if (entry.transfer.toAccountId in accFilter && entry.transfer.fromAccountId !in accFilter) {
                            matchedTransferNet += entry.transfer.amountCents
                        } else if (entry.transfer.fromAccountId in accFilter && entry.transfer.toAccountId !in accFilter) {
                            matchedTransferNet -= entry.transfer.amountCents
                        }
                    }
                }
            }
        }

        val accStats = accounts.map { acc ->
            AccountFilterStat(
                account = acc,
                incomeCents = perAccInc[acc.id] ?: 0L,
                transferInCents = perAccTrIn[acc.id] ?: 0L,
                expenseCents = perAccExp[acc.id] ?: 0L,
                transferOutCents = perAccTrOut[acc.id] ?: 0L,
            )
        }

        return ReinforcedFilterSummary(
            yearMonth = yearMonth,
            matchedIncomeCents = matchedInc,
            totalMonthIncomeCents = totalInc,
            matchedExpenseCents = matchedExp,
            totalMonthExpenseCents = totalExp,
            matchedTransferNetCents = matchedTransferNet,
            accountStats = accStats,
        )
    }

    fun observePeriodStats(anchorMonth: YearMonth, period: StatsPeriod): Flow<PeriodStatsState> =
        db.invalidationTracker
            .createFlow("receipts", "receipt_items", "manual_transactions", "income_entries", emitInitialState = true)
            .map { computePeriodStats(anchorMonth, period) }

    fun observeWeeklyBuckets(yearMonth: YearMonth): Flow<List<WeeklyBucket>> =
        db.invalidationTracker
            .createFlow("receipts", "manual_transactions", "income_entries", "account_transfers", emitInitialState = true)
            .map { computeWeeklyBuckets(yearMonth) }

    fun observeYearMonthlyBuckets(year: Int): Flow<List<MonthlyBucket>> =
        db.invalidationTracker
            .createFlow("receipts", "manual_transactions", "income_entries", emitInitialState = true)
            .map { computeYearMonthlyBuckets(year) }

    suspend fun computeTodayState(yearMonth: YearMonth): TodayState {
        val today = clockDate()
        val accountEntities = dao.getActiveAccounts()
        val accountRecords = accountEntities.map { it.toRecord() }
        val accNames = accountEntities.associate { it.id to it.name }
        val obligationEntities = dao.getAllObligations()
        val obligations = obligationEntities.map { it.toDomain() }
        val unpaidObls = obligations.filter { it.isUnpaidFor(yearMonth) }
        val goals = dao.getAllGoals()
        val snapshot = LedgerSnapshot(
            accounts = accountEntities.map { it.toDomain() },
            obligations = obligations,
            goals = goals.map { it.toDomain() },
        )
        val summary = SafeToSpendCalculator.compute(snapshot, yearMonth, today)
        val budget = computeBudgetState(yearMonth, preloadedObligations = obligationEntities)
        val monthStr = yearMonth.toString()
        val incomes = dao.getAllIncomes()
            .filter { it.dateIso.startsWith(monthStr) }
        val cashFlow = MonthCashFlowSummary(
            yearMonth = yearMonth,
            totalIncomeCents = incomes.sumOf { it.amountCents },
            totalExpenseCents = budget.totalSpentCents.coerceAtLeast(0L),
        )
        val totalDiscretionarySpent = budget.totalSpentCents.coerceAtLeast(0L)
        val denom = totalDiscretionarySpent + summary.safeToSpendCents.coerceAtLeast(0L)
        val paceRatio = if (denom > 0L) totalDiscretionarySpent.toDouble() / denom.toDouble() else 0.0
        val elapsedRatio = if (YearMonth.from(today) == yearMonth) {
            today.dayOfMonth.toDouble() / yearMonth.lengthOfMonth().toDouble()
        } else {
            1.0
        }
        val pendingReviews = dao.countPendingReviewItems()
        val recentEntities = dao.getRecentReceipts(5)
        val recent = recentEntities.map { r ->
            ReceiptSummaryRecord(
                id = r.id,
                sourceType = r.sourceType,
                merchantName = r.merchantName,
                merchantSlug = r.merchantSlug,
                receiptDate = LocalDate.parse(r.receiptDateIso),
                receiptTime = r.receiptTime,
                totalCents = r.totalCents,
                sumReconciled = r.sumReconciled,
                qrVerified = r.qrVerified,
                qrPayload = r.qrPayload,
                accountId = r.accountId,
                isSample = r.isSample,
            )
        }
        // Lightweight recent activity (top 5 combined via SQL LIMIT 5, ZERO full-table scans!)
        val recentManual = dao.getRecentManualTransactions(5).map { tx ->
            UnifiedHistoryEntry.ExpenseEntry(
                ManualExpenseRecord(
                    id = tx.id,
                    date = LocalDate.parse(tx.txDateIso),
                    title = tx.title,
                    category = runCatching { Category.valueOf(tx.categoryCode) }.getOrDefault(Category.OTHER),
                    amountCents = tx.amountCents,
                    accountId = tx.accountId,
                    accountName = accNames[tx.accountId] ?: tx.accountId,
                    note = tx.note,
                    photoUris = parsePhotoUris(tx.photoUrisJson),
                    isSample = tx.isSample,
                )
            )
        }
        val recentIncomes = incomes.take(5).map { inc ->
            UnifiedHistoryEntry.IncomeEntry(
                IncomeRecord(
                    id = inc.id,
                    date = LocalDate.parse(inc.dateIso),
                    title = inc.title,
                    amountCents = inc.amountCents,
                    accountId = inc.accountId,
                    accountName = accNames[inc.accountId] ?: inc.accountId,
                    isSample = inc.isSample,
                )
            )
        }
        val recentTransfers = dao.getRecentTransfers(5).map { tr ->
            UnifiedHistoryEntry.TransferEntry(
                TransferRecord(
                    id = tr.id,
                    date = LocalDate.parse(tr.dateIso),
                    fromAccountId = tr.fromAccountId,
                    fromAccountName = accNames[tr.fromAccountId] ?: tr.fromAccountId,
                    toAccountId = tr.toAccountId,
                    toAccountName = accNames[tr.toAccountId] ?: tr.toAccountId,
                    amountCents = tr.amountCents,
                    note = tr.note,
                    isSample = tr.isSample,
                )
            )
        }
        val recentActivity = (
            recent.map { UnifiedHistoryEntry.ReceiptEntry(it, accNames[it.accountId] ?: it.accountId) } +
                recentManual + recentIncomes + recentTransfers
            )
            .sortedWith(compareByDescending<UnifiedHistoryEntry> { it.sortDate }.thenByDescending { it.sortId })
            .take(5)

        val hasSample = accountEntities.any { it.isSample } || recentEntities.any { it.isSample }
        return TodayState(
            yearMonth = yearMonth,
            today = today,
            summary = summary,
            cashFlow = cashFlow,
            accounts = accountRecords,
            unpaidObligations = unpaidObls,
            monthPaceRatio = paceRatio.coerceIn(0.0, 1.0),
            elapsedMonthRatio = elapsedRatio.coerceIn(0.0, 1.0),
            pendingReviewCount = pendingReviews,
            topSuperGroups = budget.superGroups.filter { it.spentCents > 0L || it.limitCents > 0L }
                .sortedByDescending { it.spentCents }
                .take(3),
            recentReceipts = recent.take(3),
            recentActivity = recentActivity,
            hasSampleData = hasSample,
        )
    }

    fun observeTodayState(yearMonth: YearMonth): Flow<TodayState> =
        db.invalidationTracker
            .createFlow(
                "accounts",
                "recurring_rules",
                "goals",
                "receipts",
                "receipt_items",
                "manual_transactions",
                "income_entries",
                "account_transfers",
                "monthly_budgets",
                emitInitialState = true,
            )
            .map { computeTodayState(yearMonth) }

    fun observeBudgetState(yearMonth: YearMonth): Flow<BudgetState> =
        db.invalidationTracker
            .createFlow(
                "monthly_budgets",
                "receipts",
                "receipt_items",
                "manual_transactions",
                "recurring_rules",
                emitInitialState = true,
            )
            .map { computeBudgetState(yearMonth) }

    fun observeUnifiedHistory(yearMonth: YearMonth? = null): Flow<List<UnifiedHistoryEntry>> =
        db.invalidationTracker
            .createFlow(
                "receipts",
                "receipt_items",
                "manual_transactions",
                "income_entries",
                "account_transfers",
                "accounts",
                emitInitialState = true,
            )
            .map { computeUnifiedHistory(yearMonth) }

    fun observeMonthlyAnalytics(yearMonth: YearMonth): Flow<MonthlyAnalyticsState> =
        db.invalidationTracker
            .createFlow(
                "accounts",
                "receipts",
                "receipt_items",
                "manual_transactions",
                "income_entries",
                "monthly_budgets",
                emitInitialState = true,
            )
            .map { computeMonthlyAnalytics(yearMonth) }

    fun observeReceipts(): Flow<List<ReceiptSummaryRecord>> =
        db.invalidationTracker
            .createFlow("receipts", "receipt_items", "accounts", emitInitialState = true)
            .map { getAllReceipts() }

    fun observeMoreState(): Flow<MoreState> =
        db.invalidationTracker
            .createFlow(
                "accounts",
                "recurring_rules",
                "goals",
                "income_entries",
                "account_transfers",
                "meta_kv",
                "receipts",
                emitInitialState = true,
            )
            .map {
                val accNames = buildAccountNameMap()
                val accounts = dao.getActiveAccounts().map { it.toRecord() }
                val obligations = dao.getAllObligations().map { it.toDomain() }
                val goals = dao.getAllGoals().map { it.toDomain() }
                val incomes = dao.getAllIncomes().map { inc ->
                    IncomeRecord(
                        id = inc.id,
                        date = LocalDate.parse(inc.dateIso),
                        title = inc.title,
                        amountCents = inc.amountCents,
                        accountId = inc.accountId,
                        accountName = accNames[inc.accountId] ?: inc.accountId,
                        isSample = inc.isSample,
                    )
                }
                val transfers = dao.getAllTransfers().map { tr ->
                    TransferRecord(
                        id = tr.id,
                        date = LocalDate.parse(tr.dateIso),
                        fromAccountId = tr.fromAccountId,
                        fromAccountName = accNames[tr.fromAccountId] ?: tr.fromAccountId,
                        toAccountId = tr.toAccountId,
                        toAccountName = accNames[tr.toAccountId] ?: tr.toAccountId,
                        amountCents = tr.amountCents,
                        note = tr.note,
                        isSample = tr.isSample,
                    )
                }
                MoreState(
                    accounts = accounts,
                    obligations = obligations,
                    goals = goals,
                    incomes = incomes,
                    transfers = transfers,
                    biometricEnabled = (dao.getMetaValue(META_BIOMETRIC_ENABLED) ?: "true") == "true",
                    expertModeEnabled = (dao.getMetaValue(META_EXPERT_MODE) ?: "false") == "true",
                    onboardingCompleted = (dao.getMetaValue(META_ONBOARDING_DONE) ?: "false") == "true",
                    hasSampleData = dao.hasSampleData(),
                )
            }

    suspend fun setMetaFlag(key: String, enabled: Boolean) {
        dao.upsertMeta(MetaKvEntity(key, enabled.toString()))
    }

    suspend fun getMetaFlag(key: String, default: Boolean): Boolean =
        (dao.getMetaValue(key) ?: default.toString()) == "true"

    // ---- Sample Mode Seed & Atomic 1-Tap Clear ----

    suspend fun seedSampleData(yearMonth: YearMonth = YearMonth.from(clockDate())) = db.withTransaction {
        addAccount("sample_card", "Основна карта", AccountKind.OPERATIONAL, 145_000L, isSample = true)
        addAccount("sample_cash", "В брой", AccountKind.OPERATIONAL, 18_000L, isSample = true)
        addAccount("sample_reserve", "Резервен буфер", AccountKind.RESERVE, 250_000L, isSample = true)

        upsertObligation(0L, "Ток / Енерго-Про Варна", Category.BILLS_AND_RENT, 7_800L, 15, "sample_card", settledMonth = yearMonth, isSample = true)
        upsertObligation(0L, "Вода / ВиК Варна", Category.BILLS_AND_RENT, 1_950L, 20, "sample_card", settledMonth = null, isSample = true)
        upsertObligation(0L, "Интернет и мобилен план", Category.BILLS_AND_RENT, 2_650L, 28, "sample_card", settledMonth = null, isSample = true)
        upsertGoal(0L, "Годишна застраховка", 18_000L, 40_000L, isSample = true)

        val d1 = yearMonth.atDay(minOf(6, yearMonth.lengthOfMonth()))
        val d2 = yearMonth.atDay(minOf(11, yearMonth.lengthOfMonth()))
        ingestReceipt(
            ParsedReceipt(
                sourceType = "lidl_plus_pdf",
                fileName = "sample_lidl.pdf",
                merchantName = "Lidl",
                merchantSlug = "lidl",
                merchantRaw = "Lidl Варна",
                eik = "131071587",
                storeAddress = "гр. Варна",
                receiptDate = d1,
                receiptTime = "17:42:11",
                currencyDetected = "EUR",
                totalCents = 2_485L,
                itemsSumCents = 2_485L,
                sumDeltaCents = 0L,
                sumReconciled = true,
                qrVerified = true,
                qrPayload = "SAMPLE*0001*${d1}*17:42:11*24.85",
                items = listOf(
                    ParsedLineItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", 1.0, 740L, 740L, "Б", Category.MEAT_AND_FISH, "Месо", 0.94),
                    ParsedLineItem("КИС.МЛ. ВЕРЕЯ 400Г", "кисело мляко верея 400г", 2.0, 82L, 164L, "Б", Category.DAIRY_AND_EGGS, "Млечни", 0.96),
                    ParsedLineItem("КАФЕ BELLAROM 500Г", "кафе на зърна bellarom 500г", 1.0, 629L, 629L, "Б", Category.DRINKS_AND_COFFEE, "Кафе", 0.95),
                    ParsedLineItem("ДОМ.РОЗОВИ", "розови домати", 1.0, 318L, 318L, "Б", Category.FRUITS_AND_VEG, "Плодове и зеленчуци", 0.92),
                    ParsedLineItem("ХЛ.ДОБРУДЖА 650Г", "хляб добруджа 650г", 1.0, 94L, 94L, "Б", Category.BREAD_AND_BAKERY, "Хляб", 0.94),
                    ParsedLineItem("КР.СИР. МАДЖАРОВ 400Г", "краве сирене маджаров 400г", 1.0, 540L, 540L, "Б", Category.DAIRY_AND_EGGS, "Млечни", 0.95),
                ),
                vatLines = emptyList(),
                rawLines = listOf("LIDL PLUS"),
                warnings = emptyList(),
            ),
            accountId = "sample_card",
            isSample = true,
        )
        ingestReceipt(
            ParsedReceipt(
                sourceType = "kaufland_card_pdf",
                fileName = "sample_kaufland.pdf",
                merchantName = "Kaufland",
                merchantSlug = "kaufland",
                merchantRaw = "Kaufland Варна",
                eik = "131129282",
                storeAddress = "гр. Варна",
                receiptDate = d2,
                receiptTime = "18:15:40",
                currencyDetected = "EUR",
                totalCents = 1_899L,
                itemsSumCents = 1_899L,
                sumDeltaCents = 0L,
                sumReconciled = true,
                qrVerified = true,
                qrPayload = "SAMPLE*0002*${d2}*18:15:40*18.99",
                items = listOf(
                    ParsedLineItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", 1.0, 720L, 720L, "Б", Category.MEAT_AND_FISH, "Месо", 0.94),
                    ParsedLineItem("ПР.ПРАНЕ PERSIL 2.2Л", "препарат за пране persil 2.2л", 1.0, 990L, 990L, "Б", Category.HOME_AND_HYGIENE, "Хигиена", 0.95),
                    ParsedLineItem("БАН.", "бан.", 1.0, 189L, 189L, "Б", Category.OTHER, "За преглед", 0.40),
                ),
                vatLines = emptyList(),
                rawLines = listOf("KAUFLAND CARD"),
                warnings = emptyList(),
            ),
            accountId = "sample_card",
            isSample = true,
        )
    }

    suspend fun clearSampleData() = db.withTransaction {
        dao.deleteSampleAttachments()
        dao.deleteSampleItems()
        dao.deleteSampleReceipts()
        dao.deleteSampleManualTx()
        dao.deleteSampleObligations()
        dao.deleteSampleGoals()
        dao.deleteSampleIncomes()
        dao.deleteSampleTransfers()
        dao.deleteSampleBudgets()
        dao.deleteSampleCorrections()
        dao.deleteSampleAccounts()
    }
}
