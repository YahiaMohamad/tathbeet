package com.tathbeet.app

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** أماكن شريط الساعة وأزرار الموبايل، محسوبة سواء ظاهرين ولا مخفيين، فالمصحف مايتحركش */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun steadyBars(): WindowInsets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)

/**
 * في المصحف بنرسم تحت أشرطة النظام، ولما [hidden] بنخفيها خالص.
 * الخروج من المصحف بيرجّع كل حاجة زي ما كانت.
 */
@Composable
internal fun FullScreen(hidden: Boolean) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    DisposableEffect(window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val cutout = window.attributes.layoutInDisplayCutoutModeOrZero()
        window.setCutoutMode(shortEdges = true)
        onDispose {
            WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(window, true)
            window.setCutoutMode(shortEdges = false, restore = cutout)
        }
    }
    LaunchedEffect(window, hidden) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
    }
}

private fun WindowManager.LayoutParams.layoutInDisplayCutoutModeOrZero(): Int =
    if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode else 0

private fun android.view.Window.setCutoutMode(shortEdges: Boolean, restore: Int = 0) {
    if (Build.VERSION.SDK_INT < 28) return
    attributes = attributes.apply {
        layoutInDisplayCutoutMode = if (shortEdges) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else restore
    }
}
