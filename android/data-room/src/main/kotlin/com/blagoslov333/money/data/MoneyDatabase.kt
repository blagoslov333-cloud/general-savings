package com.blagoslov333.money.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

data class CategorySpendTuple(
    val categoryCode: String,
    val totalCents: Long,
    val itemCount: Int,
    val discountCents: Long,
)

data class PriceRadarRowTuple(
    val rawName: String,
    val normalizedName: String,
    val qty: Double,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val merchantName: String,
    val receiptDateIso: String,
    val isDiscount: Boolean,
)

@Dao
interface MoneyDao {
    // Accounts
    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY rowid ASC")
    fun observeActiveAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY rowid ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY rowid ASC")
    suspend fun getActiveAccounts(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: AccountEntity)

    @Query("UPDATE accounts SET balanceCents = balanceCents + :deltaCents, updatedAtEpochMs = :now WHERE id = :id")
    suspend fun adjustAccountBalance(id: String, deltaCents: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE accounts SET name = :name, updatedAtEpochMs = :now WHERE id = :id")
    suspend fun renameAccount(id: String, name: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE accounts SET archived = :archived, updatedAtEpochMs = :now WHERE id = :id")
    suspend fun setAccountArchived(id: String, archived: Boolean, now: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE accounts
        SET name = :name, kind = :kind, balanceCents = :balanceCents,
            creditLimitCents = :creditLimitCents, updatedAtEpochMs = :now
        WHERE id = :id
        """
    )
    suspend fun updateAccountFields(
        id: String,
        name: String,
        kind: String,
        balanceCents: Long,
        creditLimitCents: Long,
        now: Long = System.currentTimeMillis(),
    )

    // Incomes & Transfers
    @Insert
    suspend fun insertIncome(entry: IncomeEntryEntity): Long

    @Query("SELECT * FROM income_entries WHERE id = :id LIMIT 1")
    suspend fun getIncomeById(id: Long): IncomeEntryEntity?

    @Update
    suspend fun updateIncome(entry: IncomeEntryEntity)

    @Query("UPDATE income_entries SET deleted = 1 WHERE id = :id")
    suspend fun softDeleteIncome(id: Long)

    @Query("SELECT * FROM income_entries WHERE deleted = 0 ORDER BY dateIso DESC, id DESC")
    suspend fun getAllIncomes(): List<IncomeEntryEntity>

    @Query("SELECT * FROM income_entries WHERE deleted = 0 ORDER BY dateIso DESC, id DESC")
    fun observeIncomes(): Flow<List<IncomeEntryEntity>>

    @Insert
    suspend fun insertTransfer(transfer: AccountTransferEntity): Long

    @Query("SELECT * FROM account_transfers WHERE id = :id LIMIT 1")
    suspend fun getTransferById(id: Long): AccountTransferEntity?

    @Query("DELETE FROM account_transfers WHERE id = :id")
    suspend fun deleteTransfer(id: Long)

    @Query("SELECT * FROM account_transfers ORDER BY dateIso DESC, id DESC LIMIT :limit")
    suspend fun getRecentTransfers(limit: Int): List<AccountTransferEntity>

    @Query("SELECT * FROM account_transfers ORDER BY dateIso DESC, id DESC")
    suspend fun getAllTransfers(): List<AccountTransferEntity>

    @Query("SELECT * FROM account_transfers ORDER BY dateIso DESC, id DESC")
    fun observeTransfers(): Flow<List<AccountTransferEntity>>

    // Monthly Budgets
    @Query("SELECT * FROM monthly_budgets")
    suspend fun getAllMonthlyBudgets(): List<MonthlyBudgetEntity>

    @Query("SELECT * FROM monthly_budgets WHERE month = :month")
    suspend fun getMonthlyBudgets(month: String): List<MonthlyBudgetEntity>

    @Query("SELECT * FROM monthly_budgets WHERE month = :month")
    fun observeMonthlyBudgets(month: String): Flow<List<MonthlyBudgetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMonthlyBudget(budget: MonthlyBudgetEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMonthlyBudgetsIgnore(budgets: List<MonthlyBudgetEntity>)

    @Query("DELETE FROM monthly_budgets WHERE month = :month AND isSample = 0")
    suspend fun clearRealBudgetsForMonth(month: String)

    @Query("DELETE FROM monthly_budgets WHERE month = :month AND categoryCode = :categoryCode")
    suspend fun deleteMonthlyBudget(month: String, categoryCode: String)

    // Receipts & Items
    @Query("SELECT * FROM receipts WHERE deleted = 0 ORDER BY receiptDateIso DESC, id DESC")
    fun observeReceipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE deleted = 0 ORDER BY receiptDateIso DESC, id DESC")
    suspend fun getAllReceipts(): List<ReceiptEntity>

    @Query("SELECT * FROM receipts WHERE deleted = 0 ORDER BY receiptDateIso DESC, id DESC LIMIT :limit")
    suspend fun getRecentReceipts(limit: Int): List<ReceiptEntity>

    @Query("SELECT * FROM receipts WHERE deleted = 0 ORDER BY receiptDateIso DESC, id DESC LIMIT :limit")
    fun observeRecentReceipts(limit: Int): Flow<List<ReceiptEntity>>

    @Query("SELECT COUNT(*) FROM manual_transactions WHERE deleted = 0 AND txMonth = :month")
    fun observeManualCountForMonth(month: String): Flow<Int>

    @Query("SELECT * FROM receipts WHERE id = :id LIMIT 1")
    suspend fun getReceiptById(id: Long): ReceiptEntity?

    @Query("SELECT * FROM receipts WHERE deleted = 0 AND isSample = :isSample AND qrPayload = :qrPayload LIMIT 1")
    suspend fun findReceiptByQr(qrPayload: String, isSample: Boolean): ReceiptEntity?

    @Query("SELECT * FROM receipts WHERE deleted = 0 AND isSample = :isSample AND merchantSlug = :slug AND receiptDateIso = :dateIso ORDER BY id ASC")
    suspend fun findReceiptsByMerchantAndDate(slug: String, dateIso: String, isSample: Boolean): List<ReceiptEntity>

    @Insert
    suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Update
    suspend fun updateReceipt(receipt: ReceiptEntity)

    @Query("UPDATE receipts SET deleted = 1 WHERE id = :id")
    suspend fun softDeleteReceipt(id: Long)

    @Query("UPDATE receipts SET accountId = :accountId WHERE id = :id")
    suspend fun updateReceiptAccount(id: Long, accountId: String)

    @Query("SELECT * FROM receipt_items WHERE receiptId = :receiptId ORDER BY id ASC")
    suspend fun getItemsForReceipt(receiptId: Long): List<ReceiptItemEntity>

    @Query("SELECT * FROM receipt_items ORDER BY receiptId DESC, id ASC")
    suspend fun getAllItems(): List<ReceiptItemEntity>

    @Query("SELECT * FROM receipt_items WHERE id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: Long): ReceiptItemEntity?

    @Insert
    suspend fun insertItems(items: List<ReceiptItemEntity>)

    @Update
    suspend fun updateItem(item: ReceiptItemEntity)

    @Query("DELETE FROM receipt_items WHERE receiptId = :receiptId")
    suspend fun deleteItemsForReceipt(receiptId: Long)

    // Fast indexed aggregate queries for <= 50ms Today / Budget / Radar views
    @Query(
        """
        SELECT ri.categoryCode AS categoryCode,
               COALESCE(SUM(ri.lineTotalCents), 0) AS totalCents,
               COUNT(*) AS itemCount,
               COALESCE(SUM(CASE WHEN ri.isDiscount = 1 THEN ABS(ri.lineTotalCents) ELSE 0 END), 0) AS discountCents
        FROM receipt_items ri
        INNER JOIN receipts r ON r.id = ri.receiptId
        WHERE r.deleted = 0 AND r.receiptMonth = :month
        GROUP BY ri.categoryCode
        """
    )
    suspend fun getReceiptCategorySpendForMonth(month: String): List<CategorySpendTuple>

    @Query(
        """
        SELECT categoryCode AS categoryCode,
               COALESCE(SUM(amountCents), 0) AS totalCents,
               COUNT(*) AS itemCount,
               0 AS discountCents
        FROM manual_transactions
        WHERE deleted = 0 AND txMonth = :month
        GROUP BY categoryCode
        """
    )
    suspend fun getManualCategorySpendForMonth(month: String): List<CategorySpendTuple>

    @Query(
        """
        SELECT COUNT(*) FROM receipt_items ri
        INNER JOIN receipts r ON r.id = ri.receiptId
        WHERE r.deleted = 0 AND ri.confidence < 0.75 AND ri.manuallyCorrected = 0
        """
    )
    suspend fun countPendingReviewItems(): Int

    @Query(
        """
        SELECT ri.rawName, ri.normalizedName, ri.qty, ri.unitPriceCents, ri.lineTotalCents,
               r.merchantName, r.receiptDateIso, ri.isDiscount
        FROM receipt_items ri
        INNER JOIN receipts r ON r.id = ri.receiptId
        WHERE r.deleted = 0 AND ri.isSyntheticAdjustment = 0
        ORDER BY r.receiptDateIso DESC, ri.id DESC
        """
    )
    suspend fun getPriceRadarRows(): List<PriceRadarRowTuple>

    @Query("SELECT EXISTS(SELECT 1 FROM accounts WHERE isSample = 1) OR EXISTS(SELECT 1 FROM receipts WHERE isSample = 1)")
    suspend fun hasSampleData(): Boolean

    // Scheduled Obligations
    @Query("SELECT * FROM recurring_rules ORDER BY dueDay ASC, id ASC")
    fun observeObligations(): Flow<List<ScheduledObligationEntity>>

    @Query("SELECT * FROM recurring_rules ORDER BY dueDay ASC, id ASC")
    suspend fun getAllObligations(): List<ScheduledObligationEntity>

    @Query("SELECT * FROM recurring_rules WHERE id = :id LIMIT 1")
    suspend fun getObligationById(id: Long): ScheduledObligationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertObligation(entity: ScheduledObligationEntity): Long

    @Query("UPDATE recurring_rules SET settledMonth = :month WHERE id = :id")
    suspend fun markObligationSettled(id: Long, month: String?)

    @Query("DELETE FROM recurring_rules WHERE id = :id")
    suspend fun deleteObligation(id: Long)

    // Manual Transactions
    @Insert
    suspend fun insertManualTransaction(tx: ManualTransactionEntity): Long

    @Query("SELECT * FROM manual_transactions WHERE id = :id LIMIT 1")
    suspend fun getManualTransactionById(id: Long): ManualTransactionEntity?

    @Update
    suspend fun updateManualTransaction(tx: ManualTransactionEntity)

    @Query("UPDATE manual_transactions SET deleted = 1 WHERE id = :id")
    suspend fun softDeleteManualTransaction(id: Long)

    @Query("SELECT * FROM manual_transactions WHERE deleted = 0 ORDER BY txDateIso DESC, id DESC")
    fun observeManualTransactions(): Flow<List<ManualTransactionEntity>>

    @Query("SELECT * FROM manual_transactions WHERE deleted = 0 ORDER BY txDateIso DESC, id DESC LIMIT :limit")
    suspend fun getRecentManualTransactions(limit: Int): List<ManualTransactionEntity>

    @Query("SELECT * FROM manual_transactions WHERE deleted = 0 ORDER BY txDateIso DESC, id DESC")
    suspend fun getAllManualTransactions(): List<ManualTransactionEntity>

    // Savings Goals
    @Query("SELECT * FROM goals ORDER BY id ASC")
    fun observeGoals(): Flow<List<SavingsGoalEntity>>

    @Query("SELECT * FROM goals ORDER BY id ASC")
    suspend fun getAllGoals(): List<SavingsGoalEntity>

    @Query("SELECT * FROM goals WHERE id = :id LIMIT 1")
    suspend fun getGoalById(id: Long): SavingsGoalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: SavingsGoalEntity): Long

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    // Learned Rules, Attachments, Aliases, Meta
    @Query("SELECT * FROM category_corrections ORDER BY hits DESC")
    suspend fun getAllCorrections(): List<CategoryCorrectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCorrection(correction: CategoryCorrectionEntity)

    @Insert
    suspend fun insertAttachment(attachment: ReceiptAttachmentEntity): Long

    @Query("SELECT * FROM receipt_attachments WHERE receiptId = :receiptId")
    suspend fun getAttachmentsForReceipt(receiptId: Long): List<ReceiptAttachmentEntity>

    @Query("SELECT * FROM receipt_attachments")
    suspend fun getAllAttachments(): List<ReceiptAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMerchantAlias(alias: MerchantAliasEntity)

    @Query("SELECT * FROM merchant_aliases")
    suspend fun getAllMerchantAliases(): List<MerchantAliasEntity>

    @Query("SELECT value FROM meta_kv WHERE key = :key LIMIT 1")
    suspend fun getMetaValue(key: String): String?

    @Query("SELECT * FROM meta_kv")
    suspend fun getAllMeta(): List<MetaKvEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(kv: MetaKvEntity)

    // Sample wipe (strictly deletes ONLY isSample = 1 rows!)
    @Query("DELETE FROM receipt_attachments WHERE isSample = 1")
    suspend fun deleteSampleAttachments()

    @Query("DELETE FROM receipt_items WHERE isSample = 1")
    suspend fun deleteSampleItems()

    @Query("DELETE FROM receipts WHERE isSample = 1")
    suspend fun deleteSampleReceipts()

    @Query("DELETE FROM manual_transactions WHERE isSample = 1")
    suspend fun deleteSampleManualTx()

    @Query("DELETE FROM recurring_rules WHERE isSample = 1")
    suspend fun deleteSampleObligations()

    @Query("DELETE FROM goals WHERE isSample = 1")
    suspend fun deleteSampleGoals()

    @Query("DELETE FROM income_entries WHERE isSample = 1")
    suspend fun deleteSampleIncomes()

    @Query("DELETE FROM account_transfers WHERE isSample = 1")
    suspend fun deleteSampleTransfers()

    @Query("DELETE FROM monthly_budgets WHERE isSample = 1")
    suspend fun deleteSampleBudgets()

    @Query("DELETE FROM category_corrections WHERE isSample = 1")
    suspend fun deleteSampleCorrections()

    @Query("DELETE FROM accounts WHERE isSample = 1")
    suspend fun deleteSampleAccounts()

    // Full clear for atomic restore / user wipe
    @Query("DELETE FROM receipt_attachments")
    suspend fun clearAttachments()

    @Query("DELETE FROM receipt_items")
    suspend fun clearItems()

    @Query("DELETE FROM receipts")
    suspend fun clearReceipts()

    @Query("DELETE FROM manual_transactions")
    suspend fun clearManualTx()

    @Query("DELETE FROM recurring_rules")
    suspend fun clearObligations()

    @Query("DELETE FROM goals")
    suspend fun clearGoals()

    @Query("DELETE FROM income_entries")
    suspend fun clearIncomes()

    @Query("DELETE FROM account_transfers")
    suspend fun clearTransfers()

    @Query("DELETE FROM monthly_budgets")
    suspend fun clearBudgets()

    @Query("DELETE FROM category_corrections")
    suspend fun clearCorrections()

    @Query("DELETE FROM merchant_aliases")
    suspend fun clearMerchantAliases()

    @Query("DELETE FROM accounts")
    suspend fun clearAccounts()

    @Query("DELETE FROM meta_kv")
    suspend fun clearMeta()
}

@Database(
    entities = [
        AccountEntity::class,
        IncomeEntryEntity::class,
        AccountTransferEntity::class,
        MonthlyBudgetEntity::class,
        ReceiptEntity::class,
        ReceiptItemEntity::class,
        ScheduledObligationEntity::class,
        ManualTransactionEntity::class,
        SavingsGoalEntity::class,
        CategoryCorrectionEntity::class,
        ReceiptAttachmentEntity::class,
        MerchantAliasEntity::class,
        MetaKvEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class MoneyDatabase : RoomDatabase() {
    abstract fun moneyDao(): MoneyDao
}

object MoneyDatabaseFactory {
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE accounts ADD COLUMN creditLimitCents INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE manual_transactions ADD COLUMN photoUrisJson TEXT NOT NULL DEFAULT '[]'")
        }
    }

    fun createPersistent(context: Context): MoneyDatabase =
        Room.databaseBuilder(context.applicationContext, MoneyDatabase::class.java, "blagoslov333_money.sqlite")
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
            .build()
}
