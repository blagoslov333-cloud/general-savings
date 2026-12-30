package com.blagoslov333.money.parser

import com.blagoslov333.money.domain.Category
import java.time.LocalDate

data class RawOcrRow(
    val text: String,
    val confidence: Double = 1.0,
)

data class ParsedLineItem(
    val rawName: String,
    val normalizedName: String,
    val qty: Double,
    val unitPriceCents: Long,
    val lineTotalCents: Long,
    val vatGroup: String,
    val category: Category,
    val categoryDetail: String,
    val confidence: Double,
    val isDiscount: Boolean = false,
    val isSyntheticAdjustment: Boolean = false,
    val matchedRule: String = "",
)

data class VatBreakdown(
    val group: String,
    val ratePct: Double,
    val vatAmountCents: Long,
    val netAmountCents: Long? = null,
    val grossAmountCents: Long? = null,
)

data class ParsedReceipt(
    val sourceType: String,
    val fileName: String,
    val merchantName: String,
    val merchantSlug: String,
    val merchantRaw: String,
    val eik: String,
    val storeAddress: String,
    val receiptDate: LocalDate,
    val receiptTime: String,
    val currencyDetected: String,
    val totalCents: Long,
    val itemsSumCents: Long,
    val sumDeltaCents: Long,
    val sumReconciled: Boolean,
    val qrVerified: Boolean,
    val qrPayload: String?,
    val items: List<ParsedLineItem>,
    val vatLines: List<VatBreakdown>,
    val rawLines: List<String>,
    val warnings: List<String>,
)
