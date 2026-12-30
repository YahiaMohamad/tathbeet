package com.tathbeet.app

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.core.view.WindowCompat

/** خط الواجهة الموحّد في تطبيقاتنا (نص المصحف بخطوطه) */
val Plex = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium),
    Font(R.font.plex_semibold, FontWeight.SemiBold),
    Font(R.font.plex_bold, FontWeight.Bold),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1B6B55), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBDD), onPrimaryContainer = Color(0xFF173A35),
    secondary = Color(0xFF1F5A47), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6EADF), onSecondaryContainer = Color(0xFF173A35),
    background = Color(0xFFFFFBF0), onBackground = Color(0xFF1A1C1A),
    surface = Color(0xFFFFFBF0), onSurface = Color(0xFF1A1C1A),
    surfaceVariant = Color(0xFFEDE7D6), onSurfaceVariant = Color(0xFF5B615C),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAF5E8),
    surfaceContainer = Color(0xFFF5F0E1), surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFEFE9DA),
    outline = Color(0xFF777D78), outlineVariant = Color(0xFFD8D3C2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD5BC), onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF1F5A47), onPrimaryContainer = Color(0xFFD6EADF),
    secondary = Color(0xFFA9CDBF), onSecondary = Color(0xFF143529),
    secondaryContainer = Color(0xFF1F5A47), onSecondaryContainer = Color(0xFFD6EADF),
    background = Color(0xFF101412), onBackground = Color(0xFFE1E4E0),
    surface = Color(0xFF101412), onSurface = Color(0xFFE1E4E0),
    surfaceVariant = Color(0xFF3F4944), onSurfaceVariant = Color(0xFFBEC9C3),
    surfaceContainerLowest = Color(0xFF0B0F0D), surfaceContainerLow = Color(0xFF181C1A),
    surfaceContainer = Color(0xFF1C211F), surfaceContainerHigh = Color(0xFF262B29), surfaceContainerHighest = Color(0xFF313634),
    outline = Color(0xFF89938D), outlineVariant = Color(0xFF3F4944),
)

/** ارتفاع السطر من الخط نفسه، حتى لا يُقص الكلام العربي مع الأحجام الكبيرة */
private fun TextStyle.plex() = copy(fontFamily = Plex, lineHeight = TextUnit.Unspecified)

private val AppTypography = Typography().run {
    Typography(
        displayLarge = displayLarge.plex(), displayMedium = displayMedium.plex(), displaySmall = displaySmall.plex(),
        headlineLarge = headlineLarge.plex(), headlineMedium = headlineMedium.plex(), headlineSmall = headlineSmall.plex(),
        titleLarge = titleLarge.plex(), titleMedium = titleMedium.plex(), titleSmall = titleSmall.plex(),
        bodyLarge = bodyLarge.plex(), bodyMedium = bodyMedium.plex(), bodySmall = bodySmall.plex(),
        labelLarge = labelLarge.plex(), labelMedium = labelMedium.plex(), labelSmall = labelSmall.plex(),
    )
}

/** المظهر: 0 = زي الموبايل، 1 = فاتح، 2 = غامق */
@Composable
fun TathbeetTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val colors = if (dark) Dark else Light
    val view = LocalView.current
    SideEffect {
        var c = view.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        val window = (c as? Activity)?.window ?: return@SideEffect
        window.statusBarColor = colors.background.toArgb()
        window.navigationBarColor = colors.surfaceContainer.toArgb()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
