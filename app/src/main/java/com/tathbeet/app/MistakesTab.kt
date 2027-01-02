@file:OptIn(ExperimentalMaterial3Api::class)

package com.tathbeet.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MistakesTab(vm: AppViewModel, state: ProfileState, onGo: (Int) -> Unit, modifier: Modifier = Modifier) {
    val mistakes by vm.visible.collectAsState()
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = MistakeType.entries.find { it.name == filterName }
    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }
    val shown = remember(mistakes, filter) {
        mistakes.filter { filter == null || it.type == filter }
            .sortedWith { a, b ->
                val x = a.sortKey; val y = b.sortKey
                (0 until minOf(x.size, y.size)).map { x[it].compareTo(y[it]) }.firstOrNull { it != 0 } ?: 0
            }
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (state.hasChoice()) ProfileSwitch(vm, state)
                Text("أخطاء قائمة: ${mistakes.size.toArabicDigits()}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "خيارات الأخطاء") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("ابعت ملف الأخطاء", "أرسل ملف الأخطاء")) },
                        onClick = { menu = false; vm.exportIntent()?.let { ctx.startActivity(it) } })
                    DropdownMenuItem(text = { Text(tr("هات أخطاء من ملف", "استورد أخطاء من ملف")) },
                        onClick = { menu = false; importLauncher.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { Text(tr("امسح كل الأخطاء", "احذف كل الأخطاء"), color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; confirmClear = true })
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = filter == null, onClick = { filterName = null }, label = { Text("الكل ${mistakes.size.toArabicDigits()}") })
            MistakeType.entries.forEach { t ->
                FilterChip(
                    selected = filter == t,
                    onClick = { filterName = if (filter == t) null else t.name },
                    label = { Text("${t.label} ${mistakes.count { it.type == t }.toArabicDigits()}") },
                    leadingIcon = { Dot(t.color) },
                )
            }
        }
        PullToRefreshBox(isRefreshing = vm.pulling, onRefresh = { vm.pullRefresh() }, modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (shown.isEmpty()) item {
                    Text(
                        if (mistakes.isEmpty()) tr("مفيش أخطاء. دوس مطوّلًا على كلمة في المصحف عشان تسجّل خطأ.", "لا توجد أخطاء. اضغط مطوّلًا على كلمة في المصحف لتسجيل خطأ.") else tr("مفيش أخطاء من النوع ده.", "لا توجد أخطاء من هذا النوع."),
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(shown, key = { it.id }) { m ->
                    val (s, a) = m.sortKey.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 0 } }
                    ListItem(
                        leadingContent = { Dot(m.type.color, 14) },
                        headlineContent = { Text(m.wordText, fontFamily = vm.hafsFamily ?: FontFamily.Serif, fontSize = 22.sp) },
                        supportingContent = {
                            Text(buildString {
                                append("${m.type.label} • سورة ${vm.chapterName(s)}، الآية ${a.toArabicDigits()} • صفحة ${m.page.toArabicDigits()}")
                                if (m.note.isNotBlank()) append("\n${m.note}")
                            })
                        },
                        modifier = Modifier.clickable { onGo(m.page) },
                    )
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(tr("امسح كل أخطاء «${vm.profileLabel(state)}»؟", "أتحذف كل أخطاء «${vm.profileLabel(state)}»؟")) },
        text = { Text((if (vm.selfSynced) tr("هتتمسح من حسابك ومن أجهزتك التانية كمان. ", "ستُحذف من حسابك ومن أجهزتك الأخرى أيضًا. ") else "") + tr("مش هترجع غير من ملف انت باعته لنفسك قبل كده.", "لن تعود إلا من ملف سبق أن أرسلته إلى نفسك.")) },
        confirmButton = { TextButton(onClick = { vm.clearCurrent(); confirmClear = false }) { Text(tr("امسح", "احذف"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("إلغاء") } },
    )
}
