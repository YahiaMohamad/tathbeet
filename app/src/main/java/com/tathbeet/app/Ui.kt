@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.tathbeet.app

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.Canvas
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

internal var PaperColor by mutableStateOf(Color(0xFFFFFBF0))
internal val Paper: Color get() = PaperColor
internal val SelectColor = Color(0xFF00897B)
/** الحبر والأخضر فوق ورق المصحف: ثابتين حتى في الوضع الغامق */
internal val Ink = Color(0xFF1A1A1A)
internal val PaperGreen = Color(0xFF1B6B55)

/** الكلمات المحدَّدة أثناء السحب: المفتاح ← ترتيبها (١، ٢، ٣…) */
internal val LocalSelected = staticCompositionLocalOf<Map<String, Int>> { emptyMap() }

/** الآية اللي البحث وصّل لها ("سورة:آية")، بتتعلّم كام ثانية */
internal val LocalFound = compositionLocalOf<String?> { null }

/** مواضع الكلمات الظاهرة على الشاشة، لمعرفة الكلمة التي تحت الإصبع أثناء السحب */
internal class WordRegistry {
    class Entry(val word: Word, val page: Int, val rect: Rect)
    val entries = HashMap<String, Entry>()
    fun hit(p: Offset): Entry? = entries.values.firstOrNull { !it.rect.isEmpty && it.rect.contains(p) }
}
internal val LocalRegistry = staticCompositionLocalOf { WordRegistry() }
private val FoundColor = Color(0x66E8C14A)

private const val BASMALA = "بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ"

@Composable
internal fun MushafPager(
    vm: AppViewModel,
    twoPage: Boolean,
    byKey: Map<String, List<Mistake>>,
    jumpTo: Int?,
    onJumpDone: () -> Unit,
    onTap: (Word, Int) -> Unit,
) {
    val total = QuranRepository.PAGE_COUNT
    val count = if (twoPage) total / 2 else total
    fun indexOf(p: Int) = if (twoPage) (p - 1) / 2 else p - 1
    val state = key(twoPage) { rememberPagerState(initialPage = indexOf(vm.currentPage)) { count } }

    LaunchedEffect(state, twoPage) {
        snapshotFlow { state.currentPage }.collect { i ->
            val p = if (twoPage) i * 2 + 1 else i + 1
            if (!(twoPage && vm.currentPage in p..p + 1)) vm.setPage(p)
        }
    }
    LaunchedEffect(jumpTo) {
        val p = jumpTo ?: return@LaunchedEffect
        state.scrollToPage(indexOf(p))
        vm.setPage(p)
        onJumpDone()
    }

    // الاتجاه من اليمين لليسار: الصفحة التالية على اليسار كما في المصحف
    HorizontalPager(state = state, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { i ->
        if (twoPage) {
            // الصفحتان متجاورتان كالكتاب المفتوح بنسبة صفحة المصحف، فلا تتسع الكلمات على الشاشة العريضة
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val pageW = minOf(maxWidth / 2, maxHeight * 0.74f)
                Row(Modifier.fillMaxHeight()) {
                    // أول عنصر يكون على اليمين: الصفحة الفردية يمينًا والزوجية يسارًا
                    MushafPage(i * 2 + 1, vm, byKey, onTap, Modifier.width(pageW).fillMaxHeight(), edges = vm.bookEdges)
                    MushafPage(i * 2 + 2, vm, byKey, onTap, Modifier.width(pageW).fillMaxHeight(), edges = vm.bookEdges)
                }
            }
        } else {
            MushafPage(i + 1, vm, byKey, onTap, Modifier.fillMaxSize(), edges = vm.bookEdges)
        }
    }
}

/**
 * هيئة الكتاب: الصفحة الفردية يمين الكتاب فكعبها على يسارها، والزوجية العكس.
 * ظل متدرّج عند الكعب وخطّان رفيعان، وحافّة أوراق على الجانب الخارجي.
 */
private fun Modifier.bookEdge(page: Int): Modifier = drawBehind {
    val spineLeft = page % 2 == 1
    val w = 22.dp.toPx()
    val x0 = if (spineLeft) 0f else size.width - w
    val shadow = Color(0x30000000)
    drawRect(
        brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
            colors = if (spineLeft) listOf(shadow, Color.Transparent) else listOf(Color.Transparent, shadow),
            startX = x0, endX = x0 + w,
        ),
        topLeft = Offset(x0, 0f), size = Size(w, size.height),
    )
    // الخطّان الغليظان على الحافّة الخارجية: يمين الصفحة الفردية ويسار الزوجية
    val outerRight = spineLeft
    val ox1 = if (outerRight) size.width - 4.dp.toPx() else 4.dp.toPx()
    drawLine(Color(0x55000000), Offset(ox1, 0f), Offset(ox1, size.height), 1.5.dp.toPx())
    val ox2 = if (outerRight) size.width - 8.dp.toPx() else 8.dp.toPx()
    drawLine(Color(0x33000000), Offset(ox2, 0f), Offset(ox2, size.height), 1.dp.toPx())
}

/** رقم الصفحة، ومعه ألوان أنواع الأخطاء الموجودة في الصفحة دي بس (من غير ما ياخد سطر زيادة) */
@Composable
private fun PageFooter(page: Int, byKey: Map<String, List<Mistake>>) {
    val types = remember(page, byKey) {
        val here = byKey.values.asSequence().flatten().filter { it.page == page }.map { it.type }.toSet()
        MistakeType.entries.filter { it in here }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(page.toArabicDigits(), fontFamily = DigitFont, modifier = if (types.isEmpty()) Modifier.weight(1f) else Modifier.padding(end = 10.dp),
            textAlign = TextAlign.Center, fontSize = 12.sp, color = Color(0xFF6B6B6B))
        if (types.isNotEmpty()) Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            types.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(t.color, 8); Spacer(Modifier.width(3.dp)); Text(t.label, fontSize = 11.sp, color = Ink, maxLines = 1)
                }
            }
        }
    }
}

private sealed interface Slot {
    data class Header(val surah: Int) : Slot
    data object Basmala : Slot
    data class Line(val words: List<Word>) : Slot
    data object Empty : Slot
}

/**
 * يبني أسطر الصفحة كما في المصحف: 15 سطرًا (8 في الصفحتين الأولى والثانية).
 * الأسطر الخالية من الكلمات هي مواضع أسماء السور والبسملة.
 */
private fun buildSlots(data: PageData, counts: Map<Int, Int>): List<Slot> {
    val total = if (data.page <= 2) 8 else 15
    val slots = MutableList<Slot>(total) { Slot.Empty }
    data.words.groupBy { it.line }.forEach { (ln, ws) -> if (ln in 1..total) slots[ln - 1] = Slot.Line(ws) }
    val lastWordLine = slots.indexOfLast { it is Slot.Line }
    for (i in 0 until total) {
        if (slots[i] !is Slot.Empty) continue
        val next = (i + 1 until total).firstOrNull { slots[it] is Slot.Line }
        if (next != null) {
            val first = (slots[next] as Slot.Line).words.first()
            if (first.ayah == 1 && first.position == 1) {
                slots[i] = if (i == next - 1 && hasBasmalaLine(first.surah)) Slot.Basmala else Slot.Header(first.surah)
            }
        } else if (i > lastWordLine && data.words.last().let { counts[it.surah] == it.ayah }) {
            // سورة تبدأ في الصفحة التالية ويقع اسمها (وبسملتها) في آخر هذه الصفحة
            val s = data.words.last().surah + 1
            if (s <= 114) slots[i] = if (i == lastWordLine + 1 || !hasBasmalaLine(s)) Slot.Header(s) else Slot.Basmala
        }
    }
    return slots
}

@Composable
internal fun MushafPage(
    page: Int,
    vm: AppViewModel,
    byKey: Map<String, List<Mistake>>,
    onTap: (Word, Int) -> Unit,
    modifier: Modifier,
    edges: Boolean = false,
) {
    var reload by remember { mutableIntStateOf(0) }
    val result by produceState<Result<Pair<PageData, FontFamily?>>?>(null, page, reload) {
        value = runCatching { vm.repo.page(page) to vm.pageFamily(page, vm.repo.pageTypeface(page)) }
    }
    val look = LocalMushafStyle.current
    val framed = look.frame != null
    // الإطار بياخد مساحته جوه حافة الكتاب
    val outer = if (framed && edges) modifier.bookEdge(page).padding(horizontal = 10.dp) else if (edges) modifier.bookEdge(page) else modifier
    Column(
        outer.mushafFrame(look).padding(
            horizontal = if (look.headerInfo) 20.dp else if (framed) 12.dp else if (edges) 14.dp else 8.dp,
            vertical = if (look.headerInfo) 16.dp else if (framed) 12.dp else 4.dp,
        ),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val r = result
            when {
                r == null -> CircularProgressIndicator(color = PaperGreen)
                r.isFailure -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("الصفحة محمّلتش، اتأكد من النت", "لم تُحمَّل الصفحة، تأكّد من الإنترنت"), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { reload++; vm.loadMeta() }) { Text(tr("جرّب تاني", "أعد المحاولة")) }
                }
                else -> {
                    val (data, family) = r.getOrThrow()
                    PageContent(data, family, vm, byKey, onTap)
                }
            }
        }
        PageFooter(page, byKey)
    }
}

@Composable
private fun PageContent(
    data: PageData,
    pageFamily: FontFamily?,
    vm: AppViewModel,
    byKey: Map<String, List<Mistake>>,
    onTap: (Word, Int) -> Unit,
) {
    // إن لم يتوفر خط الصفحة يُعرض النص العثماني بخط حفص
    val glyphMode = pageFamily != null
    val wordFamily = if (glyphMode) pageFamily!! else vm.hafsFamily ?: FontFamily.Serif
    val hafs = vm.hafsFamily ?: FontFamily.Serif
    val shown: (Word) -> String = { if (glyphMode && it.glyph.isNotEmpty()) it.glyph else it.text }
    val counts = remember(vm.chapters) { vm.chapters.associate { it.id to it.versesCount } }
    val slots = remember(data, counts) { buildSlots(data, counts) }
    val opening = data.page <= 2
    val look = LocalMushafStyle.current
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val measurer = rememberTextMeasurer()
        val widthPx = constraints.maxWidth.toFloat() * (if (opening) 0.78f else 1f)
        val slotHPx = constraints.maxHeight.toFloat() / 15f

        // حجم خط واحد للصفحة يجعل أطول سطر يملأ العرض ولا يتجاوز ارتفاع السطر
        val sizing = remember(slots, wordFamily, glyphMode, widthPx, slotHPx) {
            val base = 20f
            val style = TextStyle(fontFamily = wordFamily, fontSize = base.sp)
            val layouts = slots.map { s ->
                if (s is Slot.Line) measurer.measure(s.words.joinToString(" ") { shown(it) }, style).size else null
            }
            val maxW = layouts.maxOfOrNull { it?.width ?: 0 }?.toFloat()?.coerceAtLeast(1f) ?: 1f
            val sampleH = layouts.firstNotNullOfOrNull { it }?.height?.toFloat()?.coerceAtLeast(1f) ?: 1f
            val byWidth = base * (widthPx * 0.98f / maxW)
            val byHeight = base * (slotHPx * 1.25f / sampleH)
            val size = minOf(byWidth, byHeight).coerceIn(8f, 72f)
            size to layouts.map { !opening && (it?.width ?: 0) > maxW * 0.72f }
        }
        val style = TextStyle(fontFamily = wordFamily, fontSize = sizing.first.sp, color = Ink)
        val hafsStyle = TextStyle(fontFamily = hafs, fontSize = (sizing.first * 0.85f).sp, color = Ink)
        val lineW = with(density) { widthPx.toDp() }
        val lineH = with(density) { slotHPx.toDp() }

        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = if (opening) Arrangement.Center else Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            slots.forEachIndexed { idx, slot ->
                Box(Modifier.width(lineW).height(lineH), contentAlignment = Alignment.Center) {
                    when (slot) {
                        is Slot.Header -> if (look.headerInfo) BoxWithConstraints(
                            Modifier.fillMaxWidth().fillMaxHeight(0.96f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(R.drawable.surah_header), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                            Text("سُورَةُ ${vm.chapterName(slot.surah)}", style = hafsStyle.copy(color = look.headerText), maxLines = 1)
                            vm.chapters.firstOrNull { it.id == slot.surah }?.let { info ->
                                // الخانة البيضا في الرسمة من ٠٫٢٨ لحد ٠٫٧٢ من العرض
                                val inset = maxWidth * 0.285f
                                val cell = Modifier.width(maxWidth * 0.08f).fillMaxHeight()
                                HeaderInfo("ترتيبها", info.id, look, Modifier.align(Alignment.CenterStart).padding(start = inset).then(cell))
                                HeaderInfo("آياتها", info.versesCount, look, Modifier.align(Alignment.CenterEnd).padding(end = inset).then(cell))
                            }
                        } else Box(
                            Modifier.fillMaxWidth().fillMaxHeight(0.82f)
                                .border(BorderStroke(if (look.frame != null) 2.dp else 1.dp, look.gold), RoundedCornerShape(6.dp))
                                .background(look.headerFill, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text("سُورَةُ ${vm.chapterName(slot.surah)}", style = hafsStyle.copy(color = look.headerText), maxLines = 1) }

                        Slot.Basmala -> Text(BASMALA, style = hafsStyle, maxLines = 1)

                        is Slot.Line -> {
                        // أماكن الكلمات في السطر، عشان المتعلّم مع بعض يترسم كتلة واحدة من غير فواصل
                        val rects = remember(slot) { mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
                        val selection = LocalSelected.current
                        val found = LocalFound.current
                        val runs = markRuns(slot.words) { markKey(it, byKey[it.key], it.key in selection, found) }
                        Row(
                            Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)
                                .drawBehind { runs.forEach { drawRun(it, rects, byKey, FoundColor) } },
                            horizontalArrangement = if (sizing.second[idx]) Arrangement.SpaceBetween
                            else Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            slot.words.forEach { w ->
                                WordText(w, shown(w), data.page, style, byKey[w.key], onTap, Modifier.onPlaced { rects[w.key] = it.boundsInParent() })
                            }
                        }
                        }

                        Slot.Empty -> Unit
                    }
                }
            }
        }
    }
}

/** جنب اسم السورة: العنوان فوق والرقم تحته */
@Composable
private fun HeaderInfo(label: String, value: Int, look: MushafStyle, modifier: Modifier) {
    val size = with(LocalDensity.current) { 6.5.dp.toSp() }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label, color = look.headerText, fontSize = size, lineHeight = size, maxLines = 1, softWrap = false)
        Text(value.toArabicDigits(), color = look.headerText, fontSize = size * 1.3f, lineHeight = size * 1.3f, fontFamily = DigitFont, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun AyahNumber(ayah: Int, look: MushafStyle, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val digits = ayah.toArabicDigits()
        val density = LocalDensity.current
        if (look.marker == AyahMarker.ORNAMENT) {
            // طول الزخرفة على قد مكان العلامة المطبوعة
            val high = minOf(constraints.maxHeight * 0.82f, constraints.maxWidth * 1.45f)
            val dp = with(density) { high.toDp() }
            Image(painterResource(R.drawable.ayah_ornament), null, Modifier.requiredSize(dp * 0.75f, dp))
            val size = with(density) { (high * if (digits.length > 2) 0.25f else 0.34f).toSp() }
            Text(digits, color = look.headerText, fontSize = size, lineHeight = size, fontFamily = DigitFont, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        } else {
            val radius = minOf(constraints.maxWidth * 0.5f, constraints.maxHeight * 0.3f)
            Canvas(Modifier.matchParentSize()) { ayahOrnament(look, radius) }
            val size = with(density) { (radius * if (digits.length > 2) 0.8f else 1.05f).toSp() }
            Text(digits, color = look.headerText, fontSize = size, lineHeight = size, fontFamily = DigitFont, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun WordText(
    w: Word,
    shown: String,
    page: Int,
    style: TextStyle,
    mistakes: List<Mistake>?,
    onTap: (Word, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selection = LocalSelected.current
    val order = selection[w.key]
    val registry = LocalRegistry.current
    DisposableEffect(w.key) { onDispose { registry.entries.remove(w.key) } }
    Box(
        modifier
            .onGloballyPositioned { registry.entries[w.key] = WordRegistry.Entry(w, page, it.boundsInRoot()) }
            .then(if (mistakes != null) Modifier.clickable { onTap(w, page) } else Modifier),
    ) {
        val look = LocalMushafStyle.current
        val drawn = w.isEnd && look.marker != AyahMarker.PRINT
        // العلامة المطبوعة بتفضل حاجزة مكانها وهي مخفية، فتوزيع السطر مايتغيّرش
        Text(
            shown, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
            style = (if (drawn) style.copy(color = Color.Transparent) else if (w.isEnd) style.copy(color = look.frame ?: style.color) else style).let {
                if (look.boldText && !drawn) it.copy(shadow = Shadow(it.color, Offset(with(LocalDensity.current) { 0.45.dp.toPx() }, 0f), 0.01f)) else it
            },
        )
        if (drawn) AyahNumber(w.ayah, look, Modifier.matchParentSize())
        // عدد الكلمات المحددة، مرة واحدة على آخر كلمة وصلها السحب
        if (order != null && order == selection.size && order > 1) Box(
            Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-6).dp)
                .size(16.dp).clip(CircleShape).background(SelectColor),
            contentAlignment = Alignment.Center,
        ) { Text(order.toArabicDigits(), color = Color.White, fontSize = 9.sp, lineHeight = 9.sp, fontFamily = FontFamily.Default) }
    }
}

@Composable
internal fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

@Composable
internal fun AddMistakeSheet(
    targets: List<Pair<Word, Int>>,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onSave: (MistakeType, String) -> Unit,
) {
    var type by remember { mutableStateOf<MistakeType?>(null) }
    var note by remember { mutableStateOf("") }
    val words = remember(targets) { targets.map { it.first }.sortedWith(wordOrder) }
    val first = words.first()
    // الوقف اللازم لا يُسجَّل إلا على كلمة عليها علامته
    val waqfAllowed = words.all { it.hasWaqfLazim() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), ) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).imePadding().verticalScroll(rememberScrollState())) {
            Text(
                words.joinToString(" ") { it.text }, Modifier.fillMaxWidth(),
                fontFamily = vm.hafsFamily ?: FontFamily.Serif, fontSize = if (words.size == 1) 36.sp else 26.sp,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append("سورة ${vm.chapterName(first.surah)}، الآية ${first.ayah.toArabicDigits()}")
                    if (words.size > 1) append(" • عدد الكلمات: ${words.size.toArabicDigits()}")
                },
                Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
            )
            Spacer(Modifier.height(4.dp))
            Text("نوع الخطأ", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            MistakeType.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { t ->
                        val sel = type == t
                        val enabled = t != MistakeType.MISSED_WAQF || waqfAllowed
                        Surface(
                            onClick = { type = t },
                            enabled = enabled,
                            modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.35f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) t.color else t.color.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, t.color),
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Dot(if (sel) Color.White else t.color, 12)
                                Spacer(Modifier.width(8.dp))
                                Text(t.label, color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            if (!waqfAllowed) Text(
                if (words.size == 1) tr("الكلمة دي مفيش عليها علامة وقف لازم.", "ليس على هذه الكلمة علامة وقف لازم.") else tr("فيه كلمات من اللي علّمتها مفيش عليها علامة وقف لازم.", "بعض الكلمات التي علّمتها ليس عليها علامة وقف لازم."),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            type?.let { Text(it.hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (type == MistakeType.TASHKEEL) tr("الغلط كان إيه بالظبط؟", "ما الخطأ تحديدًا؟") else "ملاحظة (اختيارية)") },
                placeholder = { Text(type?.hint ?: "") },
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = { type?.let { onSave(it, note.trim()) } }, enabled = type != null, modifier = Modifier.fillMaxWidth()) {
                Text("سجّل الخطأ")
            }
        }
    }
}

@Composable
internal fun DetailSheet(
    word: Word, list: List<Mistake>, vm: AppViewModel,
    onDismiss: () -> Unit, onDelete: (Mistake) -> Unit,
    onDeleteGroup: (Mistake) -> Unit, groupMembers: (String) -> List<Mistake>,
    onResolve: (Mistake) -> Unit, onResolveGroup: (Mistake) -> Unit,
    onAddAnother: () -> Unit,
) {
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val family = vm.hafsFamily ?: FontFamily.Serif
    // أخطاء الكلمة نفسها أولًا، ثم أخطاء العبارات التي تقع الكلمة ضمنها (تسجيل واحد على عدة كلمات)
    val own = list.filter { it.group.isEmpty() || groupMembers(it.group).size <= 1 }
    val phrases = list.filter { it.group.isNotEmpty() && groupMembers(it.group).size > 1 }.distinctBy { it.group }
    ModalBottomSheet(onDismissRequest = onDismiss, ) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState())) {
            if (own.isNotEmpty()) {
                Text(word.text, Modifier.fillMaxWidth(), fontFamily = family, fontSize = 34.sp, textAlign = TextAlign.Center)
                Text(tr("عدد الأخطاء في الكلمة دي: ${own.size.toArabicDigits()}", "عدد الأخطاء في هذه الكلمة: ${own.size.toArabicDigits()}"), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                own.sortedByDescending { it.createdAt }.forEach { m ->
                    MistakeRow(m, fmt, onResolve = { onResolve(m) }, onDelete = { onDelete(m) })
                    HorizontalDivider()
                }
            }
            phrases.forEach { m ->
                val members = groupMembers(m.group).sortedWith(compareBy({ keyPart(it.wordKey, 0) }, { keyPart(it.wordKey, 1) }, { keyPart(it.wordKey, 2) }))
                if (own.isNotEmpty()) Spacer(Modifier.height(20.dp))
                Text(
                    members.joinToString(" ") { it.wordText }, Modifier.fillMaxWidth(),
                    fontFamily = family, fontSize = 26.sp, textAlign = TextAlign.Center,
                )
                Text("خطأ واحد على عبارة من ${members.size.toArabicDigits()} كلمات", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                MistakeRow(m, fmt, onResolve = { onResolveGroup(m) }, onDelete = { onDeleteGroup(m) })
                HorizontalDivider()
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAddAnother, modifier = Modifier.fillMaxWidth()) { Text(tr("ضيف خطأ تاني على الكلمة دي", "أضف خطأً آخر على هذه الكلمة")) }
        }
    }
}

private fun keyPart(key: String, i: Int): Int = key.split(':').getOrNull(i)?.toIntOrNull() ?: 0

@Composable
private fun MistakeRow(m: Mistake, fmt: SimpleDateFormat, onResolve: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(m.type.color, 14)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.type.label, color = m.type.color, fontWeight = FontWeight.Bold)
            if (m.note.isNotBlank()) Text(m.note)
            if (m.createdAt > 0) Text(fmt.format(Date(m.createdAt)), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (m.from.isNotEmpty()) Text(if (m.from.startsWith("الطالب ")) "سجّله ${m.from} لنفسه" else "من الشيخ ${m.from}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
        if (m.from.isEmpty() || m.from.startsWith("الطالب ")) {
            // «تم التصحيح»: يختفي من المصحف ويُحسب في الإحصائيات. «امسح»: لخطأ سُجّل بالخطأ
            IconButton(onClick = onResolve) { Icon(Icons.Default.Check, tr("اتصحّح", "صُحِّح"), tint = Color(0xFF2E7D32)) }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, tr("امسح", "احذف"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
internal fun IndexSheet(vm: AppViewModel, onDismiss: () -> Unit, onGo: (page: Int, ayah: String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // أسماء السور بتنزل مرة؛ من غيرها البحث بالأرقام والأجزاء شغال برضه
    val names = remember(vm.chapters) { vm.chapters.associate { it.id to it.name } }
    val hits = remember(query, names, Lang.formal) { smartSearch(query, vm.quranIndex, names) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it.take(40) },
                label = { Text(tr("دوّر: سورة، آية، ربع، جزء، صفحة", "ابحث: سورة، آية، ربع، جزء، صفحة")) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("search"),
            )
            Spacer(Modifier.height(8.dp))
            if (query.isEmpty()) Text(
                "مثلًا: البقرة ١٥٠ • الربع ٣٤ • الجزء ٢٥",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (vm.chapters.isEmpty()) {
                Text(tr("محتاج نت عشان أسماء السور تنزل. جرّب لما يكون فيه.", "يلزم الإنترنت لتنزيل أسماء السور. أعد المحاولة عند توفّره."))
                TextButton(onClick = { vm.loadMeta() }) { Text(tr("جرّب تاني", "أعد المحاولة")) }
            }
            LazyColumn {
                if (query.isNotBlank()) {
                    if (hits.isEmpty()) item { Text(tr("مفيش نتيجة بالشكل ده.", "لا توجد نتيجة مطابقة."), Modifier.padding(vertical = 12.dp)) }
                    items(hits) { h ->
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(h.title) },
                            supportingContent = if (h.subtitle.isEmpty()) null else ({ Text(h.subtitle) }),
                            modifier = Modifier.clickable { onGo(h.page, h.ayah) }.testTag("hit"),
                        )
                    }
                } else items(vm.chapters, key = { it.id }) { c ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text("${c.id.toArabicDigits()}. سورة ${c.name}") },
                        trailingContent = { Text("صفحة ${c.startPage.toArabicDigits()}", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clickable { onGo(c.startPage, null) },
                    )
                }
            }
        }
    }
}

/** للبحث: من غير تشكيل وبهمزات موحّدة */
internal fun plainArabic(s: String): String = s.trim()
    .filterNot { it in '\u064B'..'\u065F' || it == '\u0670' || it == 'ـ' }
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا').replace('ة', 'ه').replace('ى', 'ي')

/** خط أرقام الآيات والصفحات (أميري، رخصة OFL) */
internal val DigitFont = FontFamily(Font(R.font.amiri_digits))
