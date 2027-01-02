package com.tathbeet.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/** أول مرة: المصحف كله ينزل قبل ما التطبيق يتفتح، عشان مايقولش «مفيش نت» في الشارع */
@Composable
internal fun MushafGate(vm: AppViewModel, download: () -> Unit = vm::downloadMushaf) {
    // لو النت قطع نجرّب تاني لوحدنا
    LaunchedEffect(Unit) {
        while (true) {
            download()
            delay(5_000)
        }
    }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        // الشاشة تفضل منوّرة لحد ما يخلص
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        Surface(Modifier.fillMaxSize().testTag("mushafGate"), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(tr("بننزّل المصحف", "ننزّل المصحف"), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("مرة واحدة بس، حوالي ${MUSHAF_MB.toArabicDigits()} ميجا. بعدها المصحف يشتغل من غير نت.", "مرة واحدة فقط، نحو ${MUSHAF_MB.toArabicDigits()} ميجابايت. بعدها يعمل المصحف دون إنترنت."),
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                LinearProgressIndicator(progress = { vm.downloadedPages / QuranRepository.PAGE_COUNT.toFloat() }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("${vm.downloadedPages.toArabicDigits()} من ${QuranRepository.PAGE_COUNT.toArabicDigits()} صفحة")
                if (vm.downloadProblem.isNotEmpty() && !vm.downloading) {
                    Spacer(Modifier.height(16.dp))
                    Text(vm.downloadProblem, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = download) { Text(tr("جرّب تاني", "أعد المحاولة")) }
                }
            }
        }
    }
}
