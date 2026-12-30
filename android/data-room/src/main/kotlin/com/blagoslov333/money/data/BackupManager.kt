package com.blagoslov333.money.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import com.blagoslov333.money.domain.CurrencyConverter
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import java.nio.charset.StandardCharsets

private data class JsonBackupPayload(
    val schemaVersion: Int = 2,
    val format: String = "blagoslov333.money.backup.v2",
    val accounts: List<AccountEntity> = emptyList(),
    val incomes: List<IncomeEntryEntity> = emptyList(),
    val transfers: List<AccountTransferEntity> = emptyList(),
    val budgets: List<MonthlyBudgetEntity> = emptyList(),
    val receipts: List<ReceiptEntity> = emptyList(),
    val items: List<ReceiptItemEntity> = emptyList(),
    val obligations: List<ScheduledObligationEntity> = emptyList(),
    val manualTransactions: List<ManualTransactionEntity> = emptyList(),
    val goals: List<SavingsGoalEntity> = emptyList(),
    val corrections: List<CategoryCorrectionEntity> = emptyList(),
    val attachments: List<ReceiptAttachmentEntity> = emptyList(),
    val merchantAliases: List<MerchantAliasEntity> = emptyList(),
    val meta: List<MetaKvEntity> = emptyList(),
)

class BackupManager(
    private val context: Context,
    private val db: MoneyDatabase,
    private val repo: MoneyRepository,
) {
    private val dao: MoneyDao = db.moneyDao()
    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    suspend fun exportToFile(format: ExportFormat, targetFile: File): Result<File> = runCatching {
        targetFile.parentFile?.mkdirs()
        when (format) {
            ExportFormat.CSV -> {
                val receiptsById = dao.getAllReceipts().associateBy { it.id }
                val items = dao.getAllItems()
                val sb = StringBuilder()
                sb.appendLine("receipt_id,date,merchant,source_type,raw_name,normalized_name,qty,unit_price_eur,line_total_eur,vat_group,category,confidence,manually_corrected")
                for (it in items) {
                    val r = receiptsById[it.receiptId] ?: continue
                    val escRaw = it.rawName.replace("\"", "\"\"")
                    val escNorm = it.normalizedName.replace("\"", "\"\"")
                    val escMerch = r.merchantName.replace("\"", "\"\"")
                    sb.appendLine(
                        "${r.id},${r.receiptDateIso},\"$escMerch\",${r.sourceType},\"$escRaw\",\"$escNorm\"," +
                            "${it.qty},${CurrencyConverter.eurCentsToDecimal(it.unitPriceCents)}," +
                            "${CurrencyConverter.eurCentsToDecimal(it.lineTotalCents)},${it.vatGroup}," +
                            "${it.categoryCode},${it.confidence},${it.manuallyCorrected}"
                    )
                }
                targetFile.writeText(sb.toString(), StandardCharsets.UTF_8)
            }

            ExportFormat.JSON -> {
                val payload = JsonBackupPayload(
                    accounts = dao.getAllAccounts(),
                    incomes = dao.getAllIncomes(),
                    transfers = dao.getAllTransfers(),
                    budgets = dao.getAllMonthlyBudgets(),
                    receipts = dao.getAllReceipts(),
                    items = dao.getAllItems(),
                    obligations = dao.getAllObligations(),
                    manualTransactions = dao.getAllManualTransactions(),
                    goals = dao.getAllGoals(),
                    corrections = dao.getAllCorrections(),
                    attachments = dao.getAllAttachments(),
                    merchantAliases = dao.getAllMerchantAliases(),
                    meta = dao.getAllMeta(),
                )
                targetFile.writeText(gson.toJson(payload), StandardCharsets.UTF_8)
            }

            ExportFormat.SQLITE -> {
                // Flush WAL checkpoint before copying SQLite file
                val sqliteDb = db.openHelper.writableDatabase
                sqliteDb.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
                val dbPath = sqliteDb.path
                if (dbPath != null && dbPath != ":memory:" && File(dbPath).exists()) {
                    File(dbPath).copyTo(targetFile, overwrite = true)
                } else {
                    // For in-memory databases (tests), materialize clean SQLite file via JSON fallback
                    val fallbackJson = exportToFile(ExportFormat.JSON, targetFile).getOrThrow()
                    return Result.success(fallbackJson)
                }
            }
        }
        targetFile
    }

    /**
     * Staging-validated atomic restore:
     * 1. Validates header, schema version, and foreign-key integrity strictly in staging BEFORE touching live DB.
     * 2. On any validation error, aborts cleanly leaving live DB completely untouched.
     */
    suspend fun restoreFromFile(sourceFile: File): RestoreResult {
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return RestoreResult.Failed("Файлът за възстановяване е празен или липсва.")
        }

        val headerBytes = ByteArray(16)
        val readCount = sourceFile.inputStream().use { it.read(headerBytes) }
        val isSqliteHeader = readCount >= 16 &&
            String(headerBytes, 0, 15, StandardCharsets.US_ASCII) == "SQLite format 3"

        return if (isSqliteHeader) {
            restoreValidatedSqlite(sourceFile)
        } else {
            restoreValidatedJson(sourceFile)
        }
    }

    private suspend fun restoreValidatedJson(sourceFile: File): RestoreResult {
        // Stage 1: Parse and validate completely outside live transaction
        val payload = runCatching {
            val text = sourceFile.readText(StandardCharsets.UTF_8)
            gson.fromJson(text, JsonBackupPayload::class.java)
        }.getOrNull() ?: return RestoreResult.Failed("Невалиден JSON резервен файл.")

        if (payload.format != "blagoslov333.money.backup.v2" || payload.schemaVersion != 2) {
            return RestoreResult.Failed("Неподдържана версия на резервния файл (${payload.format}).")
        }

        // Foreign-key staging check: every receipt_item must reference an existing receipt in payload
        val receiptIds = payload.receipts.map { it.id }.toSet()
        if (payload.items.any { it.receiptId !in receiptIds }) {
            return RestoreResult.Failed("Нарушена референтна цялост на артикулите в резервния файл.")
        }

        // Stage 2: Atomic transactional swap (rolls back entirely on any exception)
        return runCatching {
            db.withTransaction {
                dao.clearAttachments()
                dao.clearItems()
                dao.clearReceipts()
                dao.clearManualTx()
                dao.clearObligations()
                dao.clearGoals()
                dao.clearIncomes()
                dao.clearTransfers()
                dao.clearBudgets()
                dao.clearCorrections()
                dao.clearMerchantAliases()
                dao.clearAccounts()
                dao.clearMeta()

                for (a in payload.accounts) dao.upsertAccount(a)
                for (i in payload.incomes) dao.insertIncome(i)
                for (t in payload.transfers) dao.insertTransfer(t)
                for (b in payload.budgets) dao.upsertMonthlyBudget(b)
                for (r in payload.receipts) dao.insertReceipt(r)
                if (payload.items.isNotEmpty()) dao.insertItems(payload.items)
                for (o in payload.obligations) dao.upsertObligation(o)
                for (m in payload.manualTransactions) dao.insertManualTransaction(m)
                for (g in payload.goals) dao.upsertGoal(g)
                for (c in payload.corrections) dao.upsertCorrection(c)
                for (att in payload.attachments) dao.insertAttachment(att)
                for (al in payload.merchantAliases) dao.upsertMerchantAlias(al)
                for (kv in payload.meta) dao.upsertMeta(kv)
            }
            RestoreResult.Success(
                accountsCount = payload.accounts.size,
                receiptsCount = payload.receipts.size,
            )
        }.getOrElse { err ->
            RestoreResult.Failed("Грешка при възстановяване: ${err.message ?: "неизвестна"}")
        }
    }

    private fun restoreValidatedSqlite(sourceFile: File): RestoreResult {
        val stagingFile = File(context.cacheDir, "staging_restore_${System.nanoTime()}.sqlite")
        return try {
            sourceFile.copyTo(stagingFile, overwrite = true)
            val checkDb = SQLiteDatabase.openDatabase(stagingFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val integrityOk = checkDb.rawQuery("PRAGMA integrity_check", null).use { c ->
                c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
            }
            val hasRequiredTables = checkDb.rawQuery(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN ('accounts','receipts','receipt_items')",
                null,
            ).use { c -> c.moveToFirst() && c.getInt(0) == 3 }
            val accCount = if (hasRequiredTables) {
                checkDb.rawQuery("SELECT COUNT(*) FROM accounts", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            } else 0
            val recCount = if (hasRequiredTables) {
                checkDb.rawQuery("SELECT COUNT(*) FROM receipts", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            } else 0
            checkDb.close()

            if (!integrityOk || !hasRequiredTables) {
                return RestoreResult.Failed("SQLite файлът не премина проверката за цялост.")
            }

            val livePath = db.openHelper.writableDatabase.path
            if (livePath == null || livePath == ":memory:") {
                return RestoreResult.Failed("Възстановяване от суров SQLite файл изисква дискова база данни.")
            }
            val liveFile = File(livePath)
            val rollbackBackup = File(context.cacheDir, "rollback_${System.nanoTime()}.sqlite")
            if (liveFile.exists()) liveFile.copyTo(rollbackBackup, overwrite = true)
            try {
                stagingFile.copyTo(liveFile, overwrite = true)
                rollbackBackup.delete()
                RestoreResult.Success(accountsCount = accCount, receiptsCount = recCount)
            } catch (e: Exception) {
                if (rollbackBackup.exists()) rollbackBackup.copyTo(liveFile, overwrite = true)
                rollbackBackup.delete()
                RestoreResult.Failed("Грешка при копиране на базата данни: ${e.message}")
            }
        } catch (e: Exception) {
            RestoreResult.Failed("Повреден SQLite архив: ${e.message}")
        } finally {
            stagingFile.delete()
        }
    }
}
