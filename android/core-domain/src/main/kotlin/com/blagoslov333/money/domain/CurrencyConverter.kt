package com.blagoslov333.money.domain

import java.math.BigDecimal
import java.math.RoundingMode

object CurrencyConverter {
    val EUR_TO_BGN: BigDecimal = BigDecimal("1.95583")
    private val HUNDRED: BigDecimal = BigDecimal(100)

    /** Convert BGN decimal amount into canonical EUR integer cents using statutory rate 1.95583 (HALF_UP). */
    fun bgnToEurCents(bgn: BigDecimal): Long =
        bgn.multiply(HUNDRED)
            .divide(EUR_TO_BGN, 0, RoundingMode.HALF_UP)
            .longValueExact()

    fun eurDecimalToCents(eur: BigDecimal): Long =
        eur.multiply(HUNDRED)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()

    fun eurCentsToDecimal(eurCents: Long): BigDecimal =
        BigDecimal.valueOf(eurCents, 2)

    fun eurCentsToBgnDecimal(eurCents: Long): BigDecimal =
        eurCentsToDecimal(eurCents)
            .multiply(EUR_TO_BGN)
            .setScale(2, RoundingMode.HALF_UP)
}
