package com.samuel.wifidataguard

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Colour palette that follows the selected light / dark mode. */
object Pal {
    var dark by mutableStateOf(true)

    val Bg: Color get() = if (dark) Color(0xFF0B1220) else Color(0xFFF3F6FB)
    val NavBg: Color get() = if (dark) Color(0xFF0F1A2E) else Color(0xFFFFFFFF)
    val Card: Color get() = if (dark) Color(0xFF131C2E) else Color(0xFFFFFFFF)
    val CardAlt: Color get() = if (dark) Color(0xFF1A2540) else Color(0xFFE8EEF7)
    val Track: Color get() = if (dark) Color(0xFF243250) else Color(0xFFD6DFEC)
    val Cyan: Color get() = if (dark) Color(0xFF22D3EE) else Color(0xFF0891B2)
    val Amber: Color get() = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val Red: Color get() = if (dark) Color(0xFFF87171) else Color(0xFFDC2626)
    val Green: Color get() = if (dark) Color(0xFF34D399) else Color(0xFF059669)
    val Text: Color get() = if (dark) Color(0xFFE5ECF6) else Color(0xFF0F172A)
    val Muted: Color get() = if (dark) Color(0xFF8EA0BC) else Color(0xFF5B6B84)
    /** text / icon colour used on top of an accent-coloured surface */
    val OnAccent: Color get() = if (dark) Color(0xFF0B1220) else Color(0xFFFFFFFF)
}

fun resolveDark(ctx: Context, mode: Int): Boolean = when (mode) {
    1 -> false
    2 -> true
    else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

@Composable
fun WifiGuardTheme(content: @Composable () -> Unit) {
    val s by Store.settings.collectAsState()
    val sysDark = isSystemInDarkTheme()
    val dark = when (s.themeMode) {
        1 -> false
        2 -> true
        else -> sysDark
    }
    Pal.dark = dark
    MaterialTheme(
        colorScheme = if (dark) {
            darkColorScheme(
                primary = Pal.Cyan,
                onPrimary = Pal.OnAccent,
                secondary = Pal.Amber,
                background = Pal.Bg,
                onBackground = Pal.Text,
                surface = Pal.Card,
                onSurface = Pal.Text,
                surfaceVariant = Pal.CardAlt,
                onSurfaceVariant = Pal.Muted,
                error = Pal.Red,
            )
        } else {
            lightColorScheme(
                primary = Pal.Cyan,
                onPrimary = Pal.OnAccent,
                secondary = Pal.Amber,
                background = Pal.Bg,
                onBackground = Pal.Text,
                surface = Pal.Card,
                onSurface = Pal.Text,
                surfaceVariant = Pal.CardAlt,
                onSurfaceVariant = Pal.Muted,
                error = Pal.Red,
            )
        },
        content = content,
    )
}
