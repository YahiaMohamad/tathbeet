@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.tathbeet.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Paper = Color(0xFFFFFBF0)
private val Ink = Color(0xFF1A1A1A)
private val Accent = Color(0xFF1B5E20)
private const val BASMALA = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"

private fun Word.display(fontLoaded: Boolean) =
    if (isEnd) (if (fontLoaded) "۝$text" else "($text)") else text

@Composable
fun AppRoot(vm: AppViewModel) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Accent, surface = Paper, background = Paper)) {
            MainScreen(vm)
        }
    }
}

@Composable
fun MainScreen(vm: AppViewModel) {
    val mistakes by vm.store.items.collectAsState()
    val byKey = remember(mistakes) { mistakes.groupBy { it.wordKey } }
    var addTarget by remember { mutableStateOf<Pair<Word, Int>?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<Word, Int>?>(null) }
    var showIndex by remember { mutableStateOf(false) }
    var showList by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }

    LaunchedEffect(vm.message) {
        val m = vm.message ?: return@LaunchedEffect
        vm.message = null
        snackbar.showSnackbar(m)
    }

    val page = vm.currentPage
    val chapterName = vm.chapterForPage(page)?.name

    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper),
                title = {
                    Column {
                        Text(if (chapterName != null) "سورة $chapterName" else "تثبيت", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("صفحة ${page.toArabicDigits()}", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { showIndex = true }) { Icon(Icons.Default.Menu, "الفهرس") }
                },
                actions = {
                    IconButton(onClick = { vm.exportIntent()?.let { ctx.startActivity(it) } }) {
                        Icon(Icons.Default.Share, "تصدير الأخطاء")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "المزيد") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("قائمة الأخطاء (${mistakes.size.toArabicDigits()})") },
                                onClick = { menuOpen = false; showList = true })
                            DropdownMenuItem(text = { Text("استيراد ملف أخطاء") },
                                onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) })
                            DropdownMenuItem(text = { Text("تحميل المصحف كله (أوفلاين)") },
                                onClick = { menuOpen = false; vm.downloadAll() })
                            DropdownMenuItem(text = { Text("مسح كل الأخطاء", color = Color(0xFFC62828)) },
                                onClick = { menuOpen = false; confirmClear = true })
                        }
                    }
                },
            )
        },
        bottomBar = { BottomStrip(vm.downloadProgress) },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            // تابلت بالعرض = صفحتين جنب بعض
            val twoPage = maxWidth > maxHeight && maxWidth >= 600.dp
            MushafPager(
                vm = vm, twoPage = twoPage, byKey = byKey,
                jumpTo = jumpTo, onJumpDone = { jumpTo = null },
                onLongPress = { w, p -> addTarget = w to p },
                onTap = { w, p -> detailTarget = w to p },
            )
        }
    }

    addTarget?.let { (w, p) ->
        AddMistakeSheet(w, vm, onDismiss = { addTarget = null }, onSave = { t, note ->
            vm.addMistake(w, p, t, note); addTarget = null
        })
    }
    detailTarget?.let { (w, p) ->
        val list = byKey[w.key].orEmpty()
        LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) detailTarget = null }
        if (list.isNotEmpty()) DetailSheet(
            w, list, vm,
            onDismiss = { detailTarget = null },
            onDelete = { vm.store.remove(it.id) },
            onAddAnother = { detailTarget = null; addTarget = w to p },
        )
    }
    if (showIndex) IndexSheet(vm, onDismiss = { showIndex = false }, onGo = { showIndex = false; jumpTo = it })
    if (showList) MistakesListSheet(mistakes, vm, onDismiss = { showList = false }, onGo = { showList = false; jumpTo = it })
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("مسح كل الأخطاء؟") },
        text = { Text("مش هينفع ترجعهم تاني إلا لو معاك ملف متصدّر.") },
        confirmButton = { TextButton(onClick = { vm.store.clear(); confirmClear = false }) { Text("امسح") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("إلغاء") } },
    )
}

@Composable
private fun MushafPager(
    vm: AppViewModel,
    twoPage: Boolean,
    byKey: Map<String, List<Mistake>>,
    jumpTo: Int?,
    onJumpDone: () -> Unit,
    onLongPress: (Word, Int) -> Unit,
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

    // الاتجاه RTL: الصفحة الجاية على الشمال زي المصحف بالظبط
    HorizontalPager(state = state, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { i ->
        if (twoPage) {
            Row(Modifier.fillMaxSize()) {
                // في RTL أول عنصر بيبقى على اليمين: الفردي يمين والزوجي شمال
                MushafPage(i * 2 + 1, vm, byKey, onLongPress, onTap, Modifier.weight(1f))
                VerticalDivider(color = Color(0xFFD7CCA8))
                MushafPage(i * 2 + 2, vm, byKey, onLongPress, onTap, Modifier.weight(1f))
            }
        } else {
            MushafPage(i + 1, vm, byKey, onLongPress, onTap, Modifier.fillMaxSize())
        }
    }
}

private sealed interface PageRow {
    data class Header(val surah: Int) : PageRow
    data object Basmala : PageRow
    data class Line(val words: List<Word>) : PageRow
}

@Composable
private fun MushafPage(
    page: Int,
    vm: AppViewModel,
    byKey: Map<String, List<Mistake>>,
    onLongPress: (Word, Int) -> Unit,
    onTap: (Word, Int) -> Unit,
    modifier: Modifier,
) {
    var reload by remember { mutableIntStateOf(0) }
    val result by produceState<Result<PageData>?>(null, page, reload) {
        value = runCatching { vm.repo.page(page) }
    }
    Column(modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val r = result
            when {
                r == null -> CircularProgressIndicator(color = Accent)
                r.isFailure -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("مقدرتش أحمّل الصفحة — اتأكد من النت", textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { reload++; vm.loadMeta() }) { Text("حاول تاني") }
                }
                else -> PageContent(r.getOrThrow(), vm, byKey, onLongPress, onTap)
            }
        }
        Text(page.toArabicDigits(), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 12.sp, color = Color.Gray)
    }
}

@Composable
private fun PageContent(
    data: PageData,
    vm: AppViewModel,
    byKey: Map<String, List<Mistake>>,
    onLongPress: (Word, Int) -> Unit,
    onTap: (Word, Int) -> Unit,
) {
    val loaded = vm.fontFamily != null
    val ff = vm.fontFamily ?: FontFamily.Serif
    val rows = remember(data) {
        buildList {
            data.words.groupBy { it.line }.toSortedMap().values.forEach { ws ->
                val f = ws.first()
                if (!f.isEnd && f.ayah == 1 && f.position == 1) {
                    add(PageRow.Header(f.surah))
                    if (f.surah != 1 && f.surah != 9) add(PageRow.Basmala)
                }
                add(PageRow.Line(ws))
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val gapPx = with(density) { 4.dp.toPx() }

        // حجم خط واحد للصفحة كلها يخلي أطول سطر يملا العرض ومفيش حاجة تطلع برا
        val sizing = remember(rows, ff, loaded, widthPx, heightPx) {
            val base = 20f
            val style = TextStyle(fontFamily = ff, fontSize = base.sp)
            val lineWidths = rows.map { r ->
                if (r is PageRow.Line) r.words.sumOf { measurer.measure(it.display(loaded), style).size.width }
                    .toFloat() + gapPx * (r.words.size - 1) else 0f
            }
            val maxW = lineWidths.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            val byWidth = base * (widthPx * 0.97f / maxW)
            val sampleH = measurer.measure(BASMALA, style).size.height.toFloat().coerceAtLeast(1f)
            val byHeight = base * ((heightPx / rows.size.coerceAtLeast(1)) * 0.95f / sampleH)
            val size = minOf(byWidth, byHeight).coerceIn(10f, 64f)
            val scale = size / base
            // السطر القصير (آخر السورة مثلاً) يتوسّط بدل ما يتمط
            val justify = lineWidths.map { it * scale > widthPx * 0.8f }
            size to justify
        }
        val style = TextStyle(fontFamily = ff, fontSize = sizing.first.sp, color = Ink)

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            rows.forEachIndexed { idx, r ->
                when (r) {
                    is PageRow.Header -> Box(
                        Modifier.fillMaxWidth()
                            .border(BorderStroke(1.dp, Color(0xFFB59F5B)), RoundedCornerShape(8.dp))
                            .background(Color(0xFFF3EBD2), RoundedCornerShape(8.dp))
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("سورة ${vm.chapterName(r.surah)}", style = style.copy(fontSize = (sizing.first * 0.9f).sp, color = Accent)) }

                    PageRow.Basmala -> Text(BASMALA, Modifier.fillMaxWidth(), style = style, textAlign = TextAlign.Center, maxLines = 1)

                    is PageRow.Line -> Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (sizing.second[idx]) Arrangement.SpaceBetween
                        else Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        r.words.forEach { w ->
                            WordText(w, data.page, style, loaded, byKey[w.key], onLongPress, onTap)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WordText(
    w: Word,
    page: Int,
    style: TextStyle,
    loaded: Boolean,
    mistakes: List<Mistake>?,
    onLongPress: (Word, Int) -> Unit,
    onTap: (Word, Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val types = mistakes?.map { it.type }?.distinct().orEmpty()
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .drawBehind {
                if (types.isNotEmpty()) {
                    drawRect(mistakes!!.last().type.color.copy(alpha = 0.28f))
                    // لو على الكلمة أكتر من نوع خطأ: شريط ملوّن تحت بكل الأنواع
                    val barH = 3.dp.toPx()
                    val segW = size.width / types.size
                    types.forEachIndexed { i, t ->
                        drawRect(t.color, Offset(i * segW, size.height - barH), Size(segW, barH))
                    }
                }
            }
            .combinedClickable(
                onClick = { if (mistakes != null) onTap(w, page) },
                onLongClick = {
                    if (!w.isEnd) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress(w, page)
                    }
                },
            )
            .padding(horizontal = 1.dp),
    ) {
        Text(w.display(loaded), style = if (w.isEnd) style.copy(color = Accent) else style, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

@Composable
private fun BottomStrip(progress: Int?) {
    Surface(color = Paper, shadowElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding()) {
            if (progress != null) {
                LinearProgressIndicator(progress = { progress / QuranRepository.PAGE_COUNT.toFloat() }, Modifier.fillMaxWidth(), color = Accent)
                Text("بيحمّل المصحف… ${progress.toArabicDigits()} / ٦٠٤", Modifier.padding(horizontal = 8.dp), fontSize = 11.sp)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MistakeType.entries.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(t.color); Spacer(Modifier.width(4.dp)); Text(t.label, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMistakeSheet(word: Word, vm: AppViewModel, onDismiss: () -> Unit, onSave: (MistakeType, String) -> Unit) {
    var type by remember { mutableStateOf<MistakeType?>(null) }
    var note by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Paper) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).imePadding().verticalScroll(rememberScrollState())) {
            Text(word.text, Modifier.fillMaxWidth(), fontFamily = vm.fontFamily ?: FontFamily.Serif, fontSize = 36.sp, textAlign = TextAlign.Center)
            Text("سورة ${vm.chapterName(word.surah)} • آية ${word.ayah.toArabicDigits()}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color.Gray, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            Text("نوع الخطأ", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            MistakeType.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { t ->
                        val sel = type == t
                        Surface(
                            onClick = { type = t },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) t.color else t.color.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, t.color),
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Dot(if (sel) Color.White else t.color, 12)
                                Spacer(Modifier.width(8.dp))
                                Text(t.label, color = if (sel) Color.White else Ink, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            type?.let { Text(it.hint, fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (type == MistakeType.TASHKEEL) "الغلط إيه بالظبط؟" else "ملاحظة (اختياري)") },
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
private fun DetailSheet(
    word: Word, list: List<Mistake>, vm: AppViewModel,
    onDismiss: () -> Unit, onDelete: (Mistake) -> Unit, onAddAnother: () -> Unit,
) {
    val fmt = remember { SimpleDateFormat("d/M/yyyy", Locale("ar")) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Paper) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState())) {
            Text(word.text, Modifier.fillMaxWidth(), fontFamily = vm.fontFamily ?: FontFamily.Serif, fontSize = 34.sp, textAlign = TextAlign.Center)
            Text("اتغلط فيها ${list.size.toArabicDigits()} مرة", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color.Gray)
            Spacer(Modifier.height(8.dp))
            list.sortedByDescending { it.createdAt }.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(m.type.color, 14)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.type.label, color = m.type.color, fontWeight = FontWeight.Bold)
                        if (m.note.isNotBlank()) Text(m.note)
                        if (m.createdAt > 0) Text(fmt.format(Date(m.createdAt)), fontSize = 11.sp, color = Color.Gray)
                    }
                    IconButton(onClick = { onDelete(m) }) { Icon(Icons.Default.Delete, "مسح", tint = Color.Gray) }
                }
                HorizontalDivider()
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAddAnother, modifier = Modifier.fillMaxWidth()) { Text("سجّل خطأ تاني على الكلمة دي") }
        }
    }
}

@Composable
private fun IndexSheet(vm: AppViewModel, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var pageText by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Paper) {
        Column(Modifier.fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = pageText, onValueChange = { s -> pageText = s.filter { it.isDigit() }.take(3) },
                    label = { Text("رقم الصفحة") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { pageText.toIntOrNull()?.takeIf { it in 1..QuranRepository.PAGE_COUNT }?.let(onGo) }) { Text("روح") }
            }
            Spacer(Modifier.height(8.dp))
            if (vm.chapters.isEmpty()) {
                Text("الفهرس محتاج نت أول مرة بس")
                TextButton(onClick = { vm.loadMeta() }) { Text("حاول تاني") }
            }
            LazyColumn {
                items(vm.chapters, key = { it.id }) { c ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Paper),
                        headlineContent = { Text("${c.id.toArabicDigits()}. سورة ${c.name}") },
                        trailingContent = { Text("ص ${c.startPage.toArabicDigits()}", color = Color.Gray) },
                        modifier = Modifier.clickable { onGo(c.startPage) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MistakesListSheet(mistakes: List<Mistake>, vm: AppViewModel, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var filter by remember { mutableStateOf<MistakeType?>(null) }
    val shown = remember(mistakes, filter) {
        mistakes.filter { filter == null || it.type == filter }
            .sortedWith { a, b ->
                val x = a.sortKey; val y = b.sortKey
                (0 until minOf(x.size, y.size)).map { x[it].compareTo(y[it]) }.firstOrNull { it != 0 } ?: 0
            }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Paper) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            Text("قائمة الأخطاء", Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("الكل ${mistakes.size.toArabicDigits()}") })
                MistakeType.entries.forEach { t ->
                    FilterChip(
                        selected = filter == t,
                        onClick = { filter = if (filter == t) null else t },
                        label = { Text("${t.label} ${mistakes.count { it.type == t }.toArabicDigits()}") },
                        leadingIcon = { Dot(t.color) },
                    )
                }
            }
            if (shown.isEmpty()) Text("مفيش أخطاء هنا الحمد لله", Modifier.padding(16.dp), color = Color.Gray)
            LazyColumn {
                items(shown, key = { it.id }) { m ->
                    val (s, a) = m.sortKey.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 0 } }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Paper),
                        leadingContent = { Dot(m.type.color, 14) },
                        headlineContent = { Text(m.wordText, fontFamily = vm.fontFamily ?: FontFamily.Serif, fontSize = 22.sp) },
                        supportingContent = {
                            Text(buildString {
                                append("${m.type.label} • ${vm.chapterName(s)} ${a.toArabicDigits()} • ص ${m.page.toArabicDigits()}")
                                if (m.note.isNotBlank()) append("\n${m.note}")
                            })
                        },
                        modifier = Modifier.clickable { onGo(m.page) },
                    )
                }
            }
        }
    }
}
