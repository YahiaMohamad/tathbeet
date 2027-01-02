@file:OptIn(ExperimentalMaterial3Api::class)

package com.tathbeet.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsPage(
    vm: AppViewModel,
    onFeedback: () -> Unit,
    onApps: () -> Unit,
    onApp: (String) -> Unit,
    onAbout: () -> Unit,
    onIntro: () -> Unit,
    onStyle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TopCard(Icons.Outlined.ChatBubbleOutline, tr("ابعت رأيك", "أرسل رأيك"), onFeedback, Modifier.weight(1f).fillMaxHeight())
            TopCard(Icons.Outlined.Apps, "تطبيقاتنا", onApps, Modifier.weight(1f).fillMaxHeight())
        }

        SettingsSection("المصحف")
        // بيظهر بس لحد ما التحميل التلقائي يخلص
        if (vm.downloadedPages < QuranRepository.PAGE_COUNT) {
            Text(tr("المصحف بينزل لوحده: ${vm.downloadedPages.toArabicDigits()} من ${QuranRepository.PAGE_COUNT.toArabicDigits()}", "يُنزَّل المصحف تلقائيًا: ${vm.downloadedPages.toArabicDigits()} من ${QuranRepository.PAGE_COUNT.toArabicDigits()}"))
            if (vm.downloadProblem.isNotEmpty() && !vm.downloading) Text(vm.downloadProblem, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
        }
        NavRow(Icons.Outlined.Palette, "شكل المصحف", MushafStyle.of(vm.mushafStyle).label, onClick = onStyle)
        Text("لون الورق")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = vm.paperStyle == 1, onClick = { vm.choosePaper(1) }, label = { Text("أصفر ورقي") })
            FilterChip(selected = vm.paperStyle == 2, onClick = { vm.choosePaper(2) }, label = { Text("كريمي") })
            FilterChip(selected = vm.paperStyle == 0, onClick = { vm.choosePaper(0) }, label = { Text("أبيض") })
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("هيئة الكتاب")
                Text(tr("كعب الصفحة وحوافها وانت عارض صفحة واحدة، عشان تعرف هي يمين ولا شمال.", "كعب الصفحة وحوافها عند عرض صفحة واحدة، لتعرف أهي يمنى أم يسرى."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = vm.bookEdges, onCheckedChange = { vm.chooseBookEdges(it) })
        }

        SettingsSection("المظهر")
        CappedFont(1.2f) { SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(tr("زي الموبايل", "حسب الهاتف"), "فاتح", "غامق").forEachIndexed { i, label ->
                SegmentedButton(selected = vm.themeMode == i, onClick = { vm.chooseTheme(i) }, shape = SegmentedButtonDefaults.itemShape(i, 3), icon = {}) {
                    Text(label, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }
        } }

        SettingsSection("طريقة الكلام")
        CappedFont(1.2f) { SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("عامية", "فصحى").forEachIndexed { i, label ->
                SegmentedButton(selected = Lang.formal == (i == 1), onClick = { vm.chooseFormal(i == 1) }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) {
                    Text(label, fontSize = 13.sp)
                }
            }
        } }

        SettingsSection("الحساب")
        if (vm.accountEmail.isNotEmpty()) {
            Text(vm.accountEmail)
            OutlinedButton(onClick = { vm.signOut(ctx) }) { Text("اخرج من الحساب") }
        } else {
            Button(onClick = { vm.signIn(ctx) }, enabled = vm.sync.googleReady && !vm.signingIn) {
                Text(if (vm.signingIn) tr("بندخّلك…", "جارٍ الدخول…") else "ادخل بحساب جوجل")
            }
            Text(tr("الشيخ يرتبط بطلابه، وأخطاءك تبقى معاك على أي موبايل.", "يرتبط الشيخ بطلابه، وتبقى أخطاؤك معك على أي هاتف."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            vm.signInError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        }

        SettingsSection("التطبيق")
        NavRow(Icons.Outlined.SystemUpdate, if (vm.checkingUpdate) tr("بنشوف…", "جارٍ التحقق…") else tr("شوف لو فيه تحديث", "ابحث عن تحديث"),
            "الإصدار ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", arrow = false) { vm.checkUpdate(manual = true) }
        NavRow(Icons.Outlined.School, "اشرح لي التطبيق", null, onClick = onIntro)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("النسخ التجريبية")
                Text(tr("تحديثات بتوصلك قبل الناس، وممكن يكون فيها مشاكل.", "تحديثات تصلك قبل غيرك، وقد تحتوي على مشكلات."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = vm.beta, onCheckedChange = { vm.chooseBeta(it) }, modifier = Modifier.testTag("beta"))
        }

        FamilyTail(onOpenCard = onApp)
        NavRow(Icons.Outlined.Info, "عن الناشر", null, onClick = onAbout)
    }
}

@Composable
private fun TopCard(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Card(onClick = onClick, modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            Spacer(Modifier.height(6.dp))
            Text(label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
}

/** سطر بيفتح صفحة: أيقونة، عنوان، وسهم لقدّام (شمال في العربي) */
@Composable
private fun NavRow(icon: ImageVector, title: String, subtitle: String?, arrow: Boolean = true, onClick: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title)
            subtitle?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        // KeyboardArrowLeft النسخة التلقائية بتتقلب في العربي، فبنحطها جوه اتجاه شمال لليمين
        if (arrow && rtl) androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
