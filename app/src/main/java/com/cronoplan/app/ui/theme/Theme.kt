package com.cronoplan.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.cronoplan.app.domain.UrgencyLevel

val UrgencyGreen = Color(0xFF10B981)
val UrgencyGreenContainerDark = Color(0xFF063B2C)
val UrgencyGreenContainerLight = Color(0xFFD1FAE5)

val UrgencyYellow = Color(0xFFF59E0B)
val UrgencyYellowContainerDark = Color(0xFF422A04)
val UrgencyYellowContainerLight = Color(0xFFFEF3C7)

val UrgencyRed = Color(0xFFEF4444)
val UrgencyRedContainerDark = Color(0xFF471115)
val UrgencyRedContainerLight = Color(0xFFFEE2E2)

val UrgencyCompleted = Color(0xFF64748B)
val UrgencyCompletedContainerDark = Color(0xFF1E293B)
val UrgencyCompletedContainerLight = Color(0xFFE2E8F0)

data class UrgencyPalette(
    val accent: Color,
    val container: Color,
    val onContainer: Color
)

@Composable
fun urgencyPalette(level: UrgencyLevel, darkTheme: Boolean = isSystemInDarkTheme()): UrgencyPalette {
    return when (level) {
        UrgencyLevel.GREEN -> UrgencyPalette(
            accent = UrgencyGreen,
            container = if (darkTheme) UrgencyGreenContainerDark else UrgencyGreenContainerLight,
            onContainer = if (darkTheme) Color(0xFFA7F3D0) else Color(0xFF065F46)
        )
        UrgencyLevel.YELLOW -> UrgencyPalette(
            accent = UrgencyYellow,
            container = if (darkTheme) UrgencyYellowContainerDark else UrgencyYellowContainerLight,
            onContainer = if (darkTheme) Color(0xFFFDE68A) else Color(0xFF92400E)
        )
        UrgencyLevel.RED, UrgencyLevel.OVERDUE -> UrgencyPalette(
            accent = UrgencyRed,
            container = if (darkTheme) UrgencyRedContainerDark else UrgencyRedContainerLight,
            onContainer = if (darkTheme) Color(0xFFFECACA) else Color(0xFF991B1B)
        )
        UrgencyLevel.COMPLETED -> UrgencyPalette(
            accent = UrgencyCompleted,
            container = if (darkTheme) UrgencyCompletedContainerDark else UrgencyCompletedContainerLight,
            onContainer = if (darkTheme) Color(0xFFCBD5E1) else Color(0xFF334155)
        )
    }
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF002438),
    secondary = Color(0xFF818CF8),
    background = Color(0xFF0B1120),
    surface = Color(0xFF111827),
    surfaceVariant = Color(0xFF1E293B),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    secondary = Color(0xFF4F46E5),
    background = Color(0xFFF8FAFC),
    surface = Color.White,
    surfaceVariant = Color(0xFFF1F5F9),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569)
)

@Composable
fun CronoPlanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}
