package com.saiteja.reporttashvika.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.saiteja.reporttashvika.data.Entry

/**
 * Professional Navy + Slate theme (v1.0.5, on the user's
 * instruction — he rejected the earlier emerald/green-black look
 * and asked for a professional colour palette). Deep navy is the
 * brand colour, slate greys carry the surfaces, and one restrained
 * amber accent marks highlights. Light surfaces are cool
 * grey-white; dark surfaces are charcoal-navy (not green).
 *
 * [Rb.isDark] is Compose snapshot state, not a plain flag: every
 * token getter reads it, so flipping it recomposes all readers in
 * real time. (As a plain @Volatile var in v1.0.3–v1.0.4 the theme
 * only applied after an app restart — the user's bug report.)
 * ReportTashvikaTheme sets it before content composes, and
 * MainActivity also provides LocalContentColor from the colour
 * scheme, so no text can fall back to black on a dark surface.
 */
object Rb {
    var isDark by mutableStateOf(false)

    /** Solid fills: buttons, FAB, chips, progress. */
    val Primary: Color get() = if (isDark) Color(0xFF4C8DCE) else Color(0xFF1E4E79)
    val PrimaryText: Color get() = if (isDark) Color(0xFF8FBBE8) else Color(0xFF1E4E79)
    /** Gradient ends for the Home header band. */
    val PrimaryDeep: Color get() = if (isDark) Color(0xFF0D1B29) else Color(0xFF16324F)
    val PrimaryBright: Color get() = if (isDark) Color(0xFF2F5E8F) else Color(0xFF2F6FBA)
    /** Restrained amber — the one accent (badge, progress bar). */
    val Accent: Color get() = if (isDark) Color(0xFFD9A441) else Color(0xFFA67C00)

    val Background: Color get() = if (isDark) Color(0xFF0F141A) else Color(0xFFF4F6F9)
    val Surface: Color get() = if (isDark) Color(0xFF171E27) else Color(0xFFFFFFFF)
    val Text: Color get() = if (isDark) Color(0xFFE9EFF5) else Color(0xFF17222E)
    val Muted: Color get() = if (isDark) Color(0xFF9AA9B8) else Color(0xFF5F6E7E)
    val Border: Color get() = if (isDark) Color(0xFF28323E) else Color(0xFFD9E0E8)
    val Marker: Color get() = Color(0xFFF4B183)
    /** Special-day rows: the requested light-orange fill (v1.0.19). */
    val SpecialMarker: Color get() = Color(0xFFF8CBAD)
    /** Calendar dot for Special days: darker so the 5dp dot stays visible. */
    val SpecialMarkerDot: Color get() = Color(0xFFE07B39)
    val MarkerText: Color get() = Color(0xFF1B2B27) // always dark text on the orange row
    val Danger: Color get() = if (isDark) Color(0xFFFF7A72) else Color(0xFFC93A3A)

    val PriorityHigh: Color get() = if (isDark) Color(0xFFFF6B6F) else Color(0xFFD93A3E)
    val PriorityNormal: Color get() = if (isDark) Color(0xFFF5A524) else Color(0xFFE8930C)
    val PriorityLow: Color get() = if (isDark) Color(0xFF4CC07E) else Color(0xFF3E9B6B)

    val StatusNotStarted: Color get() = if (isDark) Color(0xFF9DB3AC) else Color(0xFF8494A3)
    val StatusInProgress: Color get() = if (isDark) Color(0xFF6B9BFF) else Color(0xFF2F6FEB)
    val StatusDeferred: Color get() = if (isDark) Color(0xFFA78BFA) else Color(0xFF8B5CF6)
    val StatusComplete: Color get() = if (isDark) Color(0xFF35B26F) else Color(0xFF2E9D6B)

    /** Diagonal navy gradient for header bands and hero surfaces. */
    fun headerBrush(): Brush = Brush.linearGradient(
        colors = listOf(PrimaryDeep, PrimaryBright),
        start = Offset.Zero,
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
    )
}

fun priorityColor(priority: String): Color = when (priority) {
    Entry.PRIORITY_HIGH -> Rb.PriorityHigh
    Entry.PRIORITY_LOW -> Rb.PriorityLow
    else -> Rb.PriorityNormal
}

fun statusColor(status: String): Color = when (status) {
    Entry.STATUS_IN_PROGRESS -> Rb.StatusInProgress
    Entry.STATUS_DEFERRED -> Rb.StatusDeferred
    Entry.STATUS_COMPLETE -> Rb.StatusComplete
    else -> Rb.StatusNotStarted
}

/** Chip tint: the colour at ~15% opacity. */
fun tint(color: Color): Color = color.copy(alpha = 0.15f)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1E4E79),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E4E79).copy(alpha = 0.12f),
    onPrimaryContainer = Color(0xFF17222E),
    background = Color(0xFFF4F6F9),
    onBackground = Color(0xFF17222E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17222E),
    surfaceVariant = Color(0xFFE8EDF2),
    onSurfaceVariant = Color(0xFF5F6E7E),
    outline = Color(0xFFD9E0E8),
    error = Color(0xFFC93A3A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4C8DCE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4C8DCE).copy(alpha = 0.25f),
    onPrimaryContainer = Color(0xFFE9EFF5),
    background = Color(0xFF0F141A),
    onBackground = Color(0xFFE9EFF5),
    surface = Color(0xFF171E27),
    onSurface = Color(0xFFE9EFF5),
    surfaceVariant = Color(0xFF1E2833),
    onSurfaceVariant = Color(0xFF9AA9B8),
    outline = Color(0xFF28323E),
    error = Color(0xFFFF7A72),
)

@Composable
fun ReportTashvikaTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    Rb.isDark = darkTheme
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
