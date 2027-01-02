@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.tathbeet.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LoginGate(busy: Boolean, error: String?, onSignIn: () -> Unit, onSkip: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("تثبيت", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(SLOGAN, fontSize = 15.sp, color = Green)
                Spacer(Modifier.height(12.dp))
                Text(
                    tr("سجّل دخول بجوجل عشان الشيخ يرتبط بطلابه، وأخطاءك تبقى معاك على أي موبايل. ولو اشتكيت من حاجة أو طلبت ميزة نقدر نوصلك على طول. ولو مش عايز، عادي، تقدر تبلّغنا من غير ما نعرف انت مين.", "سجّل الدخول بجوجل ليرتبط الشيخ بطلابه، وتبقى أخطاؤك معك على أي هاتف. وإن أبلغت عن مشكلة أو طلبت ميزة استطعنا الوصول إليك. وإن لم ترغب فلا بأس، يمكنك مراسلتنا دون أن نعرف من أنت."),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(28.dp))
                Button(onClick = onSignIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) tr("بندخّلك…", "جارٍ الدخول…") else "ادخل بحساب جوجل")
                }
                if (error != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = onSkip) { Text(tr("تخطّي (مصحفي بس)", "تخطَّ (مصحفي فقط)"), fontSize = 13.sp) }
            }
        }
    }
}

@Composable
internal fun RoleDialog(onChoose: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = { onChoose(0) },
        title = { Text(tr("هتستخدم التطبيق إزاي؟", "كيف ستستخدم التطبيق؟")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("تقدر تغيّر ده في أي وقت من تاب «الشيخ والطلاب».", "يمكنك تغيير ذلك في أي وقت من قسم «الشيخ والطلاب»."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { onChoose(1) }, modifier = Modifier.fillMaxWidth()) { Text("أحفظ عند شيخ") }
                OutlinedButton(onClick = { onChoose(2) }, modifier = Modifier.fillMaxWidth()) { Text(tr("بحفّظ طلاب", "أُحفِّظ طلابًا")) }
                OutlinedButton(onClick = { onChoose(3) }, modifier = Modifier.fillMaxWidth()) { Text(tr("الاتنين", "كلاهما")) }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(0) }) { Text(tr("بعدين", "لاحقًا")) } },
    )
}


// ---------- الشرح التعريفي ----------
private val Green: Color @Composable get() = MaterialTheme.colorScheme.primary
private val GreenSoft: Color @Composable get() = MaterialTheme.colorScheme.secondaryContainer

internal const val SLOGAN = "حتى لا يتفلَّت"

private class IntroSlide(val title: String, val body: String, val points: List<String>, val art: @Composable () -> Unit)

@Composable
private fun IntroCircle(content: @Composable () -> Unit) {
    Box(Modifier.size(190.dp).clip(CircleShape).background(GreenSoft), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun MiniMushaf() {
    val marks = mapOf(1 to MistakeType.entries[0].color, 5 to MistakeType.entries[1].color, 9 to MistakeType.entries[3].color)
    Column(
        Modifier.size(width = 130.dp, height = 150.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFFBF0))
            .border(1.5.dp, PaperGreen, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        repeat(6) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(4) { col ->
                    val c = marks[row * 4 + col] ?: Color(0xFFBDBDBD)
                    Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(c))
                }
            }
        }
    }
}

@Composable
private fun PersonBadge(label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(label.take(1), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 12.sp)
    }
}

@Composable
internal fun Onboarding(onDone: () -> Unit) {
    val slides = remember(Lang.formal) {
        listOf(
            IntroSlide(
                "تثبيت",
                tr("بيساعدك تراجع حفظك وتثبّته على مصحف المدينة، صفحة صفحة وكلمة كلمة.", "يساعدك على مراجعة حفظك وتثبيته على مصحف المدينة، صفحة صفحة وكلمة كلمة."),
                listOf(tr("حد يسمّع لك أو انت تسمّع لغيرك", "يسمع لك غيرك أو تسمع أنت لغيرك"), tr("الغلط بيتسجّل على الكلمة نفسها", "يُسجَّل الخطأ على الكلمة نفسها"), tr("ترجع له وتراجعه لحد ما يثبت", "ترجع إليه وتراجعه حتى يثبت")),
            ) { IntroCircle { MiniMushaf() } },
            IntroSlide(
                "سجّل الخطأ بلمسة",
                tr("وانت بتسمع، علّم على الكلمة اللي غلط فيها واختار نوع الخطأ.", "أثناء السماع، علّم على الكلمة التي أخطأ فيها واختر نوع الخطأ."),
                listOf(tr("دوس مطوّلًا على الكلمة", "اضغط مطوّلًا على الكلمة"), tr("اسحب على كذا كلمة، وتتحسب خطأ واحد", "اسحب على عدة كلمات لتُحسب خطأً واحدًا"), tr("لما تصحّح الخطأ بيختفي من المصحف ويتحسب في الإحصائيات", "عند تصحيح الخطأ يختفي من المصحف ويُحتسب في الإحصاءات")),
            ) {
                IntroCircle {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ", fontSize = 22.sp, fontFamily = FontFamily.Serif, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(SelectColor.copy(alpha = 0.3f)).padding(horizontal = 8.dp, vertical = 2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MistakeType.entries.take(4).forEach { Dot(it.color, 22) }
                        }
                    }
                }
            },
            IntroSlide(
                "أنواع الأخطاء بألوان ثابتة",
                tr("كل نوع ليه لون ثابت، فتعرف الخطأ من نظرة.", "لكل نوع لون ثابت، فتعرف الخطأ بنظرة."),
                MistakeType.entries.map { it.label },
            ) {
                IntroCircle {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MistakeType.entries.chunked(4).forEach { rowItems ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { rowItems.forEach { Dot(it.color, 26) } }
                        }
                    }
                }
            },
            IntroSlide(
                "اربط الطالب بشيخه",
                tr("الطالب يبعت طلب لشيخه بإيميل جوجل، والشيخ يقبل أو يرفض.", "يرسل الطالب طلبًا إلى شيخه ببريد جوجل، والشيخ يقبل أو يرفض."),
                listOf(tr("بعد القبول الشيخ يشوف أخطاء الطالب ويتابع تقدّمه", "بعد القبول يرى الشيخ أخطاء الطالب ويتابع تقدّمه"), tr("الأخطاء اللي الطالب يسجّلها لنفسه بتظهر لشيخه كمان", "الأخطاء التي يسجّلها الطالب لنفسه تظهر لشيخه أيضًا"), tr("الشيخ يقدر يحذف أي خطأ أو يصحّحه", "يستطيع الشيخ حذف أي خطأ أو تصحيحه"), tr("التطبيق شغال من غير حساب كمان لمصحفك انت", "يعمل التطبيق من دون حساب أيضًا لمصحفك أنت")),
            ) {
                IntroCircle {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PersonBadge("طالب", Color(0xFF00897B))
                        Text("⟵ طلب", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PersonBadge("شيخ", PaperGreen)
                    }
                }
            },
        )
    }
    val pager = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == slides.lastIndex
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    TextButton(onClick = onDone, modifier = Modifier.alpha(if (last) 0f else 1f)) { Text("تخطّي", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                HorizontalPager(pager, modifier = Modifier.weight(1f).fillMaxWidth()) { i ->
                    val s = slides[i]
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        s.art()
                        Spacer(Modifier.height(24.dp))
                        Text(s.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        if (i == 0) {
                            Spacer(Modifier.height(4.dp))
                            Text(SLOGAN, fontSize = 17.sp, color = Green, textAlign = TextAlign.Center)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(s.body, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            s.points.forEachIndexed { k, p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (i == 2) Dot(MistakeType.entries[k].color, 14)
                                    else Icon(Icons.Default.Check, null, tint = Green, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(p, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (pager.currentPage > 0) OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) { Text("رجوع") }
                    else Spacer(Modifier.width(88.dp))
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                        repeat(slides.size) { k ->
                            Box(
                                Modifier.padding(3.dp).height(8.dp).width(if (k == pager.currentPage) 22.dp else 8.dp)
                                    .clip(CircleShape).background(if (k == pager.currentPage) Green else MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                    }
                    Button(
                        onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                        colors = ButtonDefaults.buttonColors(containerColor = Green),
                    ) { Text(if (last) "ابدأ" else "التالي") }
                }
            }
        }
    }
}
