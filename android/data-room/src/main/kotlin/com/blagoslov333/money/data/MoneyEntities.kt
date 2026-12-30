package com.blagoslov333.money.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String, // OPERATIONAL, CREDIT_CARD, RESERVE
    val balanceCents: Long, // For CREDIT_CARD: unpaid/owed amount (0 when unused); for others: available balance
    val creditLimitCents: Long = 0L, // Used when kind == CREDIT_CARD
    val archived: Boolean = false,
    val isSample: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "income_entries", indices = [Index("dateIso"), Index("accountId")])
data class IncomeEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateIso: String,
    val title: String,
    val amountCents: Long,
    val accountId: String,
    val isSample: Boolean = false,
    val deleted: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "account_transfers", indices = [Index("dateIso")])
data class AccountTransferEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fromAccountId: String,
    val toAccountId: String,
    val amountCents: Long,
    val dateIso: String,
    val note: String = "",
    val isSample: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "monthly_budgets", primaryKeys = ["month", "categoryCode"])
data class MonthlyBudgetEntity(
    val month: String, // YYYY-MM
    val categoryCode: String, // Category.name
    val limitCents: Long,
    val rolloverEnabled: Boolean = false,
    val isSample: Boolean = false,
)

@Entity(
    tableName = "receipts",
    indices = [
        Index(value = ["qrPayload"], unique = true),
        Index(value = ["merchantSlug", "receiptDateIso"]),
        Index(value = ["receiptMonth"]),
        Index(value = ["accountId"]),
    ],
)
data class ReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceType: String, // photo_ocr, lidl_plus_pdf, kaufland_card_pdf, lidl_plus_json, etc.
    val fileName: String,
    val merchantName: String,
    val merchantSlug: String,
    val eik: String = "",
    val storeAddress: String = "",
    val receiptDateIso: String,
    val receiptMonth: String, // YYYY-MM
    val receiptTime: String = "12:00:00",
    val currencyDetected: String = "EUR",
    val totalCents: Long,
    val itemsSumCents: Long,
    val sumDeltaCents: Long,
    val sumReconciled: Boolean,
    val qrVerified: Boolean,
    val qrPayload: String? = null,
    val accountId: String,
    val rawText: String = "",
    val vatJson: String = "[]",
    val warningsJson: String = "[]",
    val isSample: Boolean = false,
    val deleted: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "receipt_items",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("receiptId"),
        Index("normalizedName"),
        Index("categoryCode"),
        Index(value = ["manuallyCorrected", "confidence"]),
    ],
)
data class ReceiptItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val receiptId: Long,
    val rawName: String,
    val normalizedName: String,
    val qty: Double = 1.0,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val vatGroup: String = "Б",
    val categoryCode: String, // Category.name
    val categoryDetail: String = "",
    val confidence: Double = 1.0,
    val isDiscount: Boolean = false,
    val isSyntheticAdjustment: Boolean = false,
    val manuallyCorrected: Boolean = false,
    val matchedRule: String = "",
    val isSample: Boolean = false,
)

@Entity(tableName = "recurring_rules", indices = [Index("accountId")])
data class ScheduledObligationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val categoryCode: String,
    val amountCents: Long,
    val dueDay: Int,
    val accountId: String,
    val settledMonth: String? = null, // YYYY-MM
    val active: Boolean = true,
    val isSample: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
)

@Entity(tableName = "manual_transactions", indices = [Index("txMonth"), Index("accountId")])
data class ManualTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val txDateIso: String,
    val txMonth: String, // YYYY-MM
    val title: String,
    val categoryCode: String,
    val amountCents: Long,
    val accountId: String,
    val note: String = "",
    val photoUrisJson: String = "[]",
    val isSample: Boolean = false,
    val deleted: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "goals")
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val allocatedCents: Long,
    val targetCents: Long,
    val isSample: Boolean = false,
    val uuid: String = UUID.randomUUID().toString(),
)

@Entity(tableName = "category_corrections")
data class CategoryCorrectionEntity(
    @PrimaryKey val pattern: String,
    val categoryCode: String,
    val hits: Int = 1,
    val isSample: Boolean = false,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "receipt_attachments",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("receiptId")],
)
data class ReceiptAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val receiptId: Long,
    val uriString: String,
    val mimeType: String,
    val isSample: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "merchant_aliases")
data class MerchantAliasEntity(
    @PrimaryKey val rawPattern: String,
    val canonicalName: String,
    val canonicalSlug: String,
    val isSample: Boolean = false,
)

@Entity(tableName = "meta_kv")
data class MetaKvEntity(
    @PrimaryKey val key: String,
    val value: String,
)
