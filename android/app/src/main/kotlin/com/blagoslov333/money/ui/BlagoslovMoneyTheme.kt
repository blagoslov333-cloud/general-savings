package com.blagoslov333.money.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

/**
 * ADR-0005 Zero-Custom-Theme System Android UI:
 * Strictly inherits the host device's Android Material You Dynamic Color (API 31+),
 * stock Material 3 defaults (API < 31), light/dark mode, and system font scaling.
 * Zero custom hex colors or brand skins.
 */
@Composable
fun BlagoslovMoneyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content,
    )
}

object EurFormatter {
    private val bgMonths = listOf(
        "Януари", "Февруари", "Март", "Април", "Май", "Юни",
        "Юли", "Август", "Септември", "Октомври", "Ноември", "Декември",
    )

    fun formatEur(cents: Long): String {
        val sign = if (cents < 0L) "-" else ""
        val absEur = abs(cents) / 100.0
        return String.format(Locale.US, "%s%,.2f €", sign, absEur)
    }

    fun formatSignedEur(cents: Long): String {
        val sign = when {
            cents > 0L -> "+"
            cents < 0L -> "-"
            else -> ""
        }
        val absEur = abs(cents) / 100.0
        return String.format(Locale.US, "%s%,.2f €", sign, absEur)
    }

    fun formatInputAmount(cents: Long): String =
        String.format(Locale.US, "%.2f", cents / 100.0)

    fun formatDailyPace(centsPerDay: Long): String =
        "${formatEur(centsPerDay.coerceAtLeast(0L))}/ден"

    fun parseEurInputToCents(raw: String): Long? {
        val cleaned = raw.trim().replace(" ", "").replace(",", ".")
        if (cleaned.isEmpty()) return null
        val d = cleaned.toDoubleOrNull() ?: return null
        if (d < 0.0) return null
        return kotlin.math.round(d * 100.0).toLong()
    }

    fun parseSignedEurInputToCents(raw: String): Long? {
        val cleaned = raw.trim().replace(" ", "").replace(",", ".")
        if (cleaned.isEmpty()) return null
        val d = cleaned.toDoubleOrNull() ?: return null
        return kotlin.math.round(d * 100.0).toLong()
    }

    fun formatMonthBg(ym: YearMonth): String =
        "${bgMonths[(ym.monthValue - 1).coerceIn(0, 11)]} ${ym.year}"
}
