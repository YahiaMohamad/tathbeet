@file:OptIn(ExperimentalMaterial3Api::class)

package com.tathbeet.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val DashAccent: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Good = Color(0xFF43A047)

/** معدل عشري بالأرقام العربية بخانة واحدة بعد الفاصلة */
private fun Double.ar1(): String {
    val r = (this * 10).roundToInt()
    val whole = (r / 10).toArabicDigits()
    val frac = r % 10
    return if (frac == 0) whole else "$whole٫${frac.toArabicDigits()}"
}

private data class SurahStat(val surah: Int, val active: Int, val resolved: Int, val pages: Int) {
    val total get() = active + resolved
    val perPage get() = total.toDouble() / pages.coerceAtLeast(1)
}

@Composable
internal fun DashboardTab(vm: AppViewModel, state: ProfileState, modifier: Modifier = Modifier) {
    val all by vm.allMistakes.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val chapters = vm.chapters

    val active = all.count { it.resolvedAt == 0L }
    val resolved = all.size - active
    val fixRate = if (all.isEmpty()) 0 else resolved * 100 / all.size
    val totalMinutes = sessions.sumOf { it.minutes }
    val sorted = remember(sessions) { sessions.sortedByDescending { it.start } }
    val surahStats = remember(all, chapters) {
        all.groupBy { it.sortKey.getOrElse(0) { 0 } }.map { (s, ms) ->
            val ch = chapters.find { it.id == s }
            SurahStat(s, ms.count { it.resolvedAt == 0L }, ms.count { it.resolvedAt != 0L },
                ch?.let { it.endPage - it.startPage + 1 } ?: 1)
        }.sortedByDescending { it.perPage }
    }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    LazyColumn(modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                if (state.hasChoice()) item { ProfileSwitch(vm, state, Modifier.padding(bottom = 8.dp)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatCard("أخطاء قائمة", active.toArabicDigits(), Modifier.weight(1f))
                        StatCard(tr("اتصحّحت", "مُصحَّحة"), resolved.toArabicDigits(), Modifier.weight(1f), Good)
                        StatCard("نسبة التصحيح", "٪${fixRate.toArabicDigits()}", Modifier.weight(1f), Good)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatCard("جلسات التسميع", sessions.size.toArabicDigits(), Modifier.weight(1f))
                        StatCard("وقت التسميع", "${totalMinutes.toArabicDigits()} دقيقة", Modifier.weight(1f))
                        val pages = sessions.sumOf { it.pages.size }
                        val rate = if (pages == 0) 0.0 else sessions.sumOf { it.added }.toDouble() / pages
                        StatCard("خطأ لكل صفحة", rate.ar1(), Modifier.weight(1f))
                    }
                }

                item { Section("أنواع الأخطاء") }
                item {
                    val max = MistakeType.entries.maxOf { t -> all.count { it.type == t } }.coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MistakeType.entries.forEach { t ->
                            val a = all.count { it.type == t && it.resolvedAt == 0L }
                            val r = all.count { it.type == t && it.resolvedAt != 0L }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.label, Modifier.width(150.dp), fontSize = 13.sp, maxLines = 1)
                                Box(Modifier.weight(1f).height(14.dp)) {
                                    Row(Modifier.fillMaxHeight()) {
                                        if (a > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(a.toFloat() / max).background(t.color))
                                        if (r > 0) Box(Modifier.fillMaxHeight().fillMaxWidth((r.toFloat() / max) / (1f - a.toFloat() / max).coerceAtLeast(0.01f)).background(t.color.copy(alpha = 0.3f)))
                                    }
                                }
                                Text("${(a + r).toArabicDigits()}", Modifier.width(36.dp), fontSize = 12.sp)
                            }
                        }
                        Text(tr("اللون الفاتح: اللي اتصحّح منها", "اللون الفاتح: ما صُحِّح منها"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                item { Section("الجلسات") }
                if (sorted.isEmpty()) item { Text(tr("لسه مفيش جلسات", "لا توجد جلسات بعد"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(sorted, key = { it.id }) { s ->
                    val pagesText = if (s.pages.isEmpty()) "" else {
                        val a = s.pages.min(); val b = s.pages.max()
                        if (a == b) "صفحة ${a.toArabicDigits()}" else "الصفحات ${a.toArabicDigits()}–${b.toArabicDigits()}"
                    }
                    val rate = s.added.toDouble() / s.pages.size.coerceAtLeast(1)
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Row {
                                Text(fmt.format(Date(s.start)), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${s.minutes.toArabicDigits()} دقيقة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(pagesText, fontSize = 13.sp)
                            Text(
                                "الأخطاء: ${s.added.toArabicDigits()} • المصحَّح: ${s.resolved.toArabicDigits()} • المعدل: ${rate.ar1()} خطأ لكل صفحة",
                                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item { Section(tr("السور (الأكتر أخطاء في الصفحة الأول)", "السور (الأكثر أخطاءً في الصفحة أولًا)")) }
                if (surahStats.isEmpty()) item { Text(tr("لسه مفيش أخطاء", "لا توجد أخطاء بعد"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(surahStats, key = { "s${it.surah}" }) { st ->
                    val max = surahStats.first().perPage.coerceAtLeast(0.01)
                    Column(Modifier.padding(vertical = 5.dp)) {
                        Row {
                            Text("سورة ${vm.chapterName(st.surah)}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text("${st.perPage.ar1()} خطأ لكل صفحة", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((st.perPage / max).toFloat()).background(DashAccent.copy(alpha = 0.7f)))
                        }
                        Text(
                            tr("قائمة: ${st.active.toArabicDigits()} • اتصحّحت: ${st.resolved.toArabicDigits()}", "قائمة: ${st.active.toArabicDigits()} • مُصحَّحة: ${st.resolved.toArabicDigits()}"),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier, color: Color = DashAccent) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = color, maxLines = 1)
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Suppress("unused")
@Composable
private fun DotSmall(c: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(c))
