@file:OptIn(ExperimentalMaterial3Api::class)

package com.tathbeet.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val FEEDBACK_LABEL: String get() = tr("ابعت رأيك أو مشكلة", "أرسل رأيك أو مشكلة")
internal const val SETTINGS_LABEL = "الإعدادات"

/** 💬 ثم ⚙️ (الأخير دايمًا) في آخر الشريط */
@Composable
internal fun FeedbackAction(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).testTag("feedback")) { Icon(Icons.Outlined.ChatBubbleOutline, FEEDBACK_LABEL) }
}

@Composable
internal fun SettingsAction(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).testTag("settings")) { Icon(Icons.Outlined.Settings, SETTINGS_LABEL) }
}

/** صفحة داخلية: رجوع في البداية، العنوان، و💬 في النهاية (من غير ⚙️) */
@Composable
internal fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    onFeedback: (() -> Unit)?,
    snackbar: SnackbarHostState? = null,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                actions = { onFeedback?.let { FeedbackAction(it) } },
            )
        },
    ) { pad -> content(Modifier.padding(pad).fillMaxSize()) }
}

/** سطر واضح لاختيار «مصحفي» أو طالب، يظهر لما يكون فيه طلاب */
@Composable
internal fun ProfileSwitch(vm: AppViewModel, state: ProfileState, modifier: Modifier = Modifier) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.clickable { open = true }.testTag("profile"), verticalAlignment = Alignment.CenterVertically) {
            Text("${vm.profileLabel(state)} ▾", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("مصحفي") }, onClick = { open = false; vm.switchProfile(SELF) })
            state.students.forEach { s ->
                DropdownMenuItem(text = { Text("الطالب: ${s.name}") }, onClick = { open = false; vm.switchProfile(s.id) })
            }
        }
    }
}

internal fun ProfileState.hasChoice() = current != SELF || (teacher && students.isNotEmpty())

/** أماكن مساحتها ثابتة (الشريطين وصفحة المصحف): خط الموبايل الكبير مايكبرش فيها أكتر من [max] */
@Composable
internal fun CappedFont(max: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, max)), content = content)
}
