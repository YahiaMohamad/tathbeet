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

private var PaperColor by mutableStateOf(Color(0xFFFFFBF0))
private val Paper: Color get() = PaperColor
private val SelectColor = Color(0xFF00897B)

/** الكلمات المحدَّدة أثناء السحب: المفتاح ← ترتيبها (١، ٢، ٣…) */
private val LocalSelected = staticCompositionLocalOf<Map<String, Int>> { emptyMap() }

/** مواضع الكلمات الظاهرة على الشاشة، لمعرفة الكلمة التي تحت الإصبع أثناء السحب */
private class WordRegistry {
    class Entry(val word: Word, val page: Int, val rect: Rect)
    val entries = HashMap<String, Entry>()
    fun hit(p: Offset): Entry? = entries.values.firstOrNull { !it.rect.isEmpty && it.rect.contains(p) }
}
private val LocalRegistry = staticCompositionLocalOf { WordRegistry() }
private val Ink = Color(0xFF1A1A1A)
private val Accent = Color(0xFF1B5E20)
private const val BASMALA = "بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ"

@Composable
fun AppRoot(vm: AppViewModel) {
    SideEffect { PaperColor = when (vm.paperStyle) { 0 -> Color.White; 2 -> Color(0xFFFFFBF0); else -> Color(0xFFF8EBC8) } }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Accent, surface = Paper, background = Paper)) {
            MainScreen(vm)
        }
    }
}

@Composable
fun MainScreen(vm: AppViewModel) {
    val mistakes by vm.visible.collectAsState()
    val profileState by vm.profiles.state.collectAsState()
    var showProfiles by remember { mutableStateOf(false) }
    var showDashboard by remember { mutableStateOf(false) }
    var showAddTeacher by remember { mutableStateOf(false) }
    val byKey = remember(mistakes) { mistakes.groupBy { it.wordKey } }
    var addTarget by remember { mutableStateOf<List<Pair<Word, Int>>?>(null) }
    // التحديد بالسحب مثل واتساب: ضغطة مطوّلة على كلمة ثم سحب الإصبع على ما بعدها
    var dragSel by remember { mutableStateOf<List<Pair<Word, Int>>>(emptyList()) }
    val selectedKeys = remember(dragSel) { dragSel.mapIndexed { i, (w, _) -> w.key to i + 1 }.toMap() }
    val registry = remember { WordRegistry() }
    val haptic = LocalHapticFeedback.current
    var detailTarget by remember { mutableStateOf<Pair<Word, Int>?>(null) }
    var showIndex by remember { mutableStateOf(false) }
    var showList by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var replayIntro by rememberSaveable { mutableStateOf(false) }
    var skipLogin by rememberSaveable { mutableStateOf(false) }
    val showIntro = replayIntro || (!vm.onboarded && !profileState.roleChosen)
    val needLogin = vm.sync.googleReady && vm.accountEmail.isEmpty() && !skipLogin && !showIntro
    // عرض التحديث بعد الشرح وتسجيل الدخول واختيار الدور، حتى لا تتراكم النوافذ
    val startupDone = !showIntro && !needLogin && profileState.roleChosen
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
                    // الضغط على العنوان يفتح الحسابات (مصحفي / الطلاب / المشايخ)
                    Column(Modifier.clickable { showProfiles = true }) {
                        Text(if (chapterName != null) "سورة $chapterName" else "تثبيت الحفظ", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            "${vm.profileLabel(profileState)} ▾ • صفحة ${page.toArabicDigits()}",
                            fontSize = 12.sp,
                            color = if (profileState.currentStudent != null) SelectColor else Color.Gray,
                        )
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
                            DropdownMenuItem(text = { Text("لوحة المتابعة") },
                                onClick = { menuOpen = false; showDashboard = true })
                            DropdownMenuItem(text = { Text("قائمة الأخطاء (${mistakes.size.toArabicDigits()})") },
                                onClick = { menuOpen = false; showList = true })
                            if (profileState.current != SELF) DropdownMenuItem(text = { Text("تحديث أخطاء الطالب") },
                                onClick = { menuOpen = false; vm.refreshStudentSelf(force = true) })
                            DropdownMenuItem(text = { Text("الحسابات والربط") },
                                onClick = { menuOpen = false; showProfiles = true })
                            DropdownMenuItem(text = { Text("استيراد ملف أخطاء") },
                                onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) })
                            DropdownMenuItem(text = { Text("تنزيل المصحف كاملًا للعمل دون اتصال") },
                                onClick = { menuOpen = false; vm.downloadAll() })
                            DropdownMenuItem(text = { Text("الإعدادات") },
                                onClick = { menuOpen = false; showSettings = true })
                            DropdownMenuItem(text = { Text("حذف جميع الأخطاء", color = Color(0xFFC62828)) },
                                onClick = { menuOpen = false; confirmClear = true })
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                profileState.currentStudent?.let { st -> SendBar(st, vm.sync.ready, vm.accountEmail.isNotEmpty(), onSend = { vm.sendNow() }, onSignIn = { vm.signIn(ctx) }) }
                BottomStrip(vm.downloadProgress)
            }
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            // الجهاز اللوحي في الوضع الأفقي: صفحتان متجاورتان
            val twoPage = maxWidth > maxHeight && maxWidth >= 600.dp
            var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            CompositionLocalProvider(LocalSelected provides selectedKeys, LocalRegistry provides registry) {
                Box(
                    Modifier.fillMaxSize()
                        .onGloballyPositioned { rootCoords = it }
                        .pointerInput(Unit) {
                            fun hitAt(local: Offset) = rootCoords?.let { registry.hit(it.localToRoot(local)) }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                // ننتظر الضغطة المطوّلة؛ إن تحرّك الإصبع أو رُفع قبلها فهي ليست لنا (تقليب أو ضغطة عادية)
                                val notLong = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                                        if (!c.pressed) return@withTimeoutOrNull true
                                        if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                                    }
                                    @Suppress("UNREACHABLE_CODE") true
                                }
                                if (notLong != null) return@awaitEachGesture
                                val anchor = hitAt(down.position)?.takeIf { !it.word.isEnd } ?: return@awaitEachGesture
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val start = anchor.word to anchor.page
                                dragSel = listOf(start)
                                var last = anchor.word.key
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    c.consume() // حتى لا تتقلب الصفحة ولا تُحسب ضغطة عادية
                                    if (!c.pressed) break
                                    val h = hitAt(c.position) ?: continue
                                    if (h.word.key != last) {
                                        last = h.word.key
                                        val range = vm.wordsBetween(start, h.word to h.page)
                                        if (range.size != dragSel.size) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        // الترتيب يبدأ من الكلمة التي بدأ منها السحب
                                        dragSel = if (wordOrder.compare(h.word, anchor.word) >= 0) range else range.reversed()
                                    }
                                }
                                if (dragSel.isNotEmpty()) addTarget = dragSel
                                dragSel = emptyList()
                            }
                        },
                ) {
                    MushafPager(
                        vm = vm, twoPage = twoPage, byKey = byKey,
                        jumpTo = jumpTo, onJumpDone = { jumpTo = null },
                        onTap = { w, p -> if (byKey.containsKey(w.key)) detailTarget = w to p },
                    )
                }
            }
        }
    }

    addTarget?.let { targets ->
        AddMistakeSheet(
            targets, vm,
            onDismiss = { addTarget = null },
            onSave = { t, note -> vm.addMistakes(targets, t, note); addTarget = null },
        )
    }
    detailTarget?.let { (w, p) ->
        val list = byKey[w.key].orEmpty()
        LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) detailTarget = null }
        if (list.isNotEmpty()) DetailSheet(
            w, list, vm,
            onDismiss = { detailTarget = null },
            onDelete = { vm.deleteMistake(it) },
            onDeleteGroup = { m -> vm.deleteGroup(m) },
            onResolve = { vm.resolveMistake(it) },
            onResolveGroup = { m -> vm.resolveGroup(m) },
            groupMembers = { g -> mistakes.filter { it.group == g } },
            onAddAnother = { detailTarget = null; addTarget = listOf(w to p) },
        )
    }
    if (showIndex) IndexSheet(vm, onDismiss = { showIndex = false }, onGo = { showIndex = false; jumpTo = it })
    if (showList) MistakesListSheet(mistakes, vm, onDismiss = { showList = false }, onGo = { showList = false; jumpTo = it })
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("حذف جميع أخطاء «${vm.profileLabel(profileState)}»؟") },
        text = { Text((if (vm.selfSynced) "تُمسح من حسابك ومن أجهزتك الأخرى أيضًا. " else "") + "لا يمكن استعادتها إلا من ملف مُصدَّر سابقًا.") },
        confirmButton = { TextButton(onClick = { vm.clearCurrent(); confirmClear = false }) { Text("حذف") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("إلغاء") } },
    )

    vm.accountQuestion?.let { q ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("أخطاء من حساب آخر") },
            text = {
                Text(
                    "على هذا الهاتف أخطاء (${q.count.toArabicDigits()}) تتبع الحساب ${q.oldEmail}.\n" +
                        "هل تضيفها إلى الحساب ${q.newEmail}؟ إن اخترت «لا» فستبقى محفوظة لصاحبها، وتظهر عند دخوله مرة أخرى.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.answerAccountQuestion(true) }) { Text("أضِفها") } },
            dismissButton = { TextButton(onClick = { vm.answerAccountQuestion(false) }) { Text("لا") } },
        )
    }

    vm.update?.takeIf { startupDone }?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("تحديث جديد") },
            text = {
                Text(
                    "يتوفر إصدار أحدث (رقم ${r.build.toArabicDigits()})" +
                        if (r.size > 0) "، حجمه نحو ${(r.size / 1_048_576).coerceAtLeast(1).toInt().toArabicDigits()} ميغابايت." else ".",
                )
            },
            confirmButton = { TextButton(onClick = { vm.startUpdate() }) { Text("تحديث الآن") } },
            dismissButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text("لاحقًا") } },
        )
    }
    vm.updateProgress?.let { p ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("جارٍ تنزيل التحديث") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(p * 100).toInt().toArabicDigits()}٪", color = Color.Gray)
                }
            },
            confirmButton = {},
        )
    }
    if (showSettings) AlertDialog(
        onDismissRequest = { showSettings = false },
        title = { Text("الإعدادات") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("لون الورق", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = vm.paperStyle == 1, onClick = { vm.choosePaper(1) }, label = { Text("أصفر ورقي") })
                    FilterChip(selected = vm.paperStyle == 2, onClick = { vm.choosePaper(2) }, label = { Text("كريمي") })
                    FilterChip(selected = vm.paperStyle == 0, onClick = { vm.choosePaper(0) }, label = { Text("أبيض") })
                }
                Spacer(Modifier.height(4.dp))
                Text("التحديث", fontWeight = FontWeight.Bold)
                Text("الإصدار ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE.toArabicDigits()})", fontSize = 12.sp, color = Color.Gray)
                OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, enabled = !vm.checkingUpdate) {
                    Text(if (vm.checkingUpdate) "جارٍ التحقق…" else "التحقق من التحديث")
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { showSettings = false; replayIntro = true }) { Text("إعادة شرح التطبيق") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("هيئة الكتاب", fontWeight = FontWeight.Bold)
                        Text("كعب الصفحة وحوافها في عرض الصفحة الواحدة، لتعرف أهي صفحة يمين أم يسار.", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(checked = vm.bookEdges, onCheckedChange = { vm.chooseBookEdges(it) })
                }
            }
        },
        confirmButton = { TextButton(onClick = { showSettings = false }) { Text("تم") } },
    )
    if (showDashboard) DashboardDialog(vm, vm.profileLabel(profileState), onDismiss = { showDashboard = false })
    if (showProfiles) ProfilesSheet(
        vm, profileState,
        onDismiss = { showProfiles = false },
        onAddTeacher = { showProfiles = false; showAddTeacher = true },
        onSignIn = { vm.signIn(ctx) },
        onSignOut = { vm.signOut(ctx) },
    )
    if (showAddTeacher) AddTeacherDialog(onDismiss = { showAddTeacher = false }) { email ->
        if (vm.addTeacher(email)) showAddTeacher = false
    }
    // أول ما يراه المستخدم الجديد: شرح قصير لفكرة التطبيق، ثم تسجيل الدخول
    if (showIntro) Onboarding(onDone = { vm.finishOnboarding(); replayIntro = false })
    // أول ما يراه المستخدم: تسجيل الدخول بجوجل (قبل اختيار الدور أو إضافة أي طالب)
    if (needLogin) LoginGate(
        busy = vm.signingIn, error = vm.signInError,
        onSignIn = { vm.signIn(ctx) },
        onSkip = { skipLogin = true },
    )
    if (!needLogin && !showIntro && !profileState.roleChosen) RoleDialog(
        onChoose = { role ->
            // «لاحقًا» (0): تظهر الخيارات كلها حتى يختار من «الحسابات والربط»
            vm.chooseRole(student = role == 1 || role == 3 || role == 0, teacher = role == 2 || role == 3 || role == 0)
            when (role) {
                1, 2, 3 -> showProfiles = true
            }
        },
    )
    // طلب انضمام من طالب بانتظار قرار الشيخ
    val request = vm.requests.firstOrNull()
    if (request != null && profileState.roleChosen && profileState.teacher && !needLogin) AlertDialog(
        onDismissRequest = {},
        title = { Text("طلب انضمام من ${request.studentName.ifBlank { request.studentEmail }}") },
        text = { Text("يطلب الطالب ${request.studentName} (${request.studentEmail}) أن يحفظ عندك، فتُنشأ له صفحة ملف عندك وتصله أخطاؤه وتقدّمه. هل تقبل؟") },
        confirmButton = { TextButton(onClick = { vm.answerRequest(request, true) }) { Text("قبول") } },
        dismissButton = { TextButton(onClick = { vm.answerRequest(request, false) }) { Text("رفض") } },
    )
}

@Composable
private fun MushafPager(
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
private fun MushafPage(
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
    Column((if (edges) modifier.bookEdge(page) else modifier).padding(horizontal = if (edges) 14.dp else 8.dp, vertical = 4.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val r = result
            when {
                r == null -> CircularProgressIndicator(color = Accent)
                r.isFailure -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("تعذّر تحميل الصفحة، تحقّق من الاتصال بالإنترنت", textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { reload++; vm.loadMeta() }) { Text("إعادة المحاولة") }
                }
                else -> {
                    val (data, family) = r.getOrThrow()
                    PageContent(data, family, vm, byKey, onTap)
                }
            }
        }
        Text(page.toArabicDigits(), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 12.sp, color = Color.Gray)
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
                        is Slot.Header -> Box(
                            Modifier.fillMaxWidth().fillMaxHeight(0.82f)
                                .border(BorderStroke(1.dp, Color(0xFFB59F5B)), RoundedCornerShape(6.dp))
                                .background(Color(0xFFF3EBD2), RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text("سُورَةُ ${vm.chapterName(slot.surah)}", style = hafsStyle.copy(color = Accent), maxLines = 1) }

                        Slot.Basmala -> Text(BASMALA, style = hafsStyle, maxLines = 1)

                        is Slot.Line -> Row(
                            Modifier.fillMaxWidth().wrapContentHeight(unbounded = true),
                            horizontalArrangement = if (sizing.second[idx]) Arrangement.SpaceBetween
                            else Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            slot.words.forEach { w ->
                                WordText(w, shown(w), data.page, style, byKey[w.key], onTap)
                            }
                        }

                        Slot.Empty -> Unit
                    }
                }
            }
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
) {
    val types = mistakes?.map { it.type }?.distinct().orEmpty()
    val order = LocalSelected.current[w.key]
    val selected = order != null
    val registry = LocalRegistry.current
    DisposableEffect(w.key) { onDispose { registry.entries.remove(w.key) } }
    Box(
        Modifier
            .onGloballyPositioned { registry.entries[w.key] = WordRegistry.Entry(w, page, it.boundsInRoot()) }
            .drawBehind {
                if (selected) {
                    drawRect(SelectColor.copy(alpha = 0.25f))
                    drawRect(SelectColor, style = Stroke(1.5.dp.toPx()))
                } else if (types.isNotEmpty()) {
                    drawRect(mistakes!!.last().type.color.copy(alpha = 0.30f))
                    // إن كان على الكلمة أكثر من نوع: شريط سفلي بألوان كل الأنواع
                    val barH = 3.dp.toPx()
                    val segW = size.width / types.size
                    types.forEachIndexed { i, t ->
                        drawRect(t.color, Offset(i * segW, size.height - barH), Size(segW, barH))
                    }
                }
            }
            .clickable { onTap(w, page) },
    ) {
        Text(shown, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
        // رقم الكلمة في التحديد مثل واتساب
        if (order != null) Box(
            Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-6).dp)
                .size(16.dp).clip(CircleShape).background(SelectColor),
            contentAlignment = Alignment.Center,
        ) { Text(order.toArabicDigits(), color = Color.White, fontSize = 9.sp, lineHeight = 9.sp, fontFamily = FontFamily.Default) }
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
                Text("جارٍ تنزيل المصحف… ${progress.toArabicDigits()} / ٦٠٤", Modifier.padding(horizontal = 8.dp), fontSize = 11.sp)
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
private fun AddMistakeSheet(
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
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Paper) {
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
                Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color.Gray, fontSize = 13.sp,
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
                                Text(t.label, color = if (sel) Color.White else Ink, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            if (!waqfAllowed) Text(
                if (words.size == 1) "لا توجد علامة وقف لازم على هذه الكلمة." else "بعض الكلمات المحدَّدة ليس عليها علامة وقف لازم.",
                fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp),
            )
            type?.let { Text(it.hint, fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (type == MistakeType.TASHKEEL) "ما الخطأ تحديدًا؟" else "ملاحظة (اختيارية)") },
                placeholder = { Text(type?.hint ?: "") },
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = { type?.let { onSave(it, note.trim()) } }, enabled = type != null, modifier = Modifier.fillMaxWidth()) {
                Text("تسجيل الخطأ")
            }
        }
    }
}

@Composable
private fun DetailSheet(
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Paper) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).verticalScroll(rememberScrollState())) {
            if (own.isNotEmpty()) {
                Text(word.text, Modifier.fillMaxWidth(), fontFamily = family, fontSize = 34.sp, textAlign = TextAlign.Center)
                Text("عدد الأخطاء في هذه الكلمة: ${own.size.toArabicDigits()}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color.Gray)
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
                Text("خطأ واحد على عبارة من ${members.size.toArabicDigits()} كلمات", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color.Gray)
                Spacer(Modifier.height(8.dp))
                MistakeRow(m, fmt, onResolve = { onResolveGroup(m) }, onDelete = { onDeleteGroup(m) })
                HorizontalDivider()
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onAddAnother, modifier = Modifier.fillMaxWidth()) { Text("إضافة خطأ آخر على هذه الكلمة") }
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
            if (m.createdAt > 0) Text(fmt.format(Date(m.createdAt)), fontSize = 11.sp, color = Color.Gray)
            if (m.from.isNotEmpty()) Text(if (m.from.startsWith("الطالب ")) "سجّله ${m.from} لنفسه" else "من الشيخ ${m.from}", fontSize = 11.sp, color = SelectColor)
        }
        if (m.from.isEmpty() || m.from.startsWith("الطالب ")) {
            // «تم التصحيح»: يختفي من المصحف ويُحسب في الإحصائيات. «حذف»: لخطأ سُجّل بالخطأ
            IconButton(onClick = onResolve) { Icon(Icons.Default.Check, "تم التصحيح", tint = Color(0xFF2E7D32)) }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "حذف", tint = Color.Gray) }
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
                Button(onClick = { pageText.toIntOrNull()?.takeIf { it in 1..QuranRepository.PAGE_COUNT }?.let(onGo) }) { Text("انتقال") }
            }
            Spacer(Modifier.height(8.dp))
            if (vm.chapters.isEmpty()) {
                Text("يحتاج الفهرس إلى الاتصال بالإنترنت في المرة الأولى فقط")
                TextButton(onClick = { vm.loadMeta() }) { Text("إعادة المحاولة") }
            }
            LazyColumn {
                items(vm.chapters, key = { it.id }) { c ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Paper),
                        headlineContent = { Text("${c.id.toArabicDigits()}. سورة ${c.name}") },
                        trailingContent = { Text("صفحة ${c.startPage.toArabicDigits()}", color = Color.Gray) },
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
            if (shown.isEmpty()) Text("لا توجد أخطاء", Modifier.padding(16.dp), color = Color.Gray)
            LazyColumn {
                items(shown, key = { it.id }) { m ->
                    val (s, a) = m.sortKey.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 0 } }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Paper),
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
}


// ======================= الحسابات والربط =======================

@Composable
private fun SendBar(st: StudentProfile, syncReady: Boolean, signedIn: Boolean, onSend: () -> Unit, onSignIn: () -> Unit) {
    if (!st.dirty && st.linkId.isNotEmpty() && st.status == "accepted") return
    Surface(color = Color(0xFFE0F2F1)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    !syncReady -> "المزامنة غير مفعّلة؛ الأخطاء محفوظة على هذا الجهاز"
                    !signedIn -> "سجّل الدخول بحساب جوجل لإرسال أخطاء ${st.name} إليه"
                    st.linkId.isEmpty() -> "جارٍ تجهيز دعوة ${st.name}…"
                    st.status == "declined" -> "رفض ${st.name} الدعوة. أعِد إرسالها من «الحسابات والربط»"
                    st.status != "accepted" -> "بانتظار موافقة ${st.name} على الدعوة؛ أخطاؤه محفوظة هنا ولا تُرسَل قبل قبوله"
                    else -> "تعديلات لم تُرسَل إلى ${st.name}، وتُرسَل تلقائيًا عند الانتقال أو الخروج"
                },
                fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            if (syncReady) TextButton(onClick = if (signedIn) onSend else onSignIn) {
                Text(if (!signedIn) "تسجيل الدخول" else if (st.status != "accepted" && st.linkId.isNotEmpty()) "تحديث الحالة" else "إرسال الآن")
            }
        }
    }
}

@Composable
private fun ProfilesSheet(
    vm: AppViewModel,
    st: ProfileState,
    onDismiss: () -> Unit,
    onAddTeacher: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf<StudentProfile?>(null) }
    var confirmUnlink by remember { mutableStateOf<TeacherLink?>(null) }
    LaunchedEffect(Unit) {
        vm.refreshTeachers(force = false, minGapMs = 30_000)
        if (st.teacher) vm.refreshRequests(force = false, minGapMs = 30_000)
    }
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Paper) {
        LazyColumn(Modifier.fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            item {
                // الحساب
                Surface(shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("الحساب", fontWeight = FontWeight.Bold)
                        when {
                            !vm.sync.ready -> Text("المزامنة بين الأجهزة غير مفعّلة في هذا الإصدار.", fontSize = 12.sp, color = Color.Gray)
                            vm.accountEmail.isNotEmpty() -> {
                                Text(vm.accountEmail, fontSize = 14.sp)
                                if (st.teacher) Text("يكتب طالبك هذا الإيميل ليطلب أن يحفظ عندك.", fontSize = 11.sp, color = Color.Gray)
                                TextButton(onClick = onSignOut, contentPadding = PaddingValues(0.dp)) { Text("تسجيل الخروج") }
                            }
                            else -> {
                                Text("سجّل الدخول بحساب جوجل لتربط حسابك بالشيخ أو بطلابك.", fontSize = 12.sp, color = Color.Gray)
                                Button(onClick = onSignIn, enabled = vm.sync.googleReady && !vm.signingIn, modifier = Modifier.padding(top = 6.dp)) { Text(if (vm.signingIn) "جارٍ تسجيل الدخول…" else "الدخول بحساب جوجل") }
                                vm.signInError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // الدور: يمكن اختيار الاثنين معًا
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = st.student, onClick = { vm.setRole(!st.student, st.teacher) }, label = { Text("أحفظ عند شيخ") })
                    FilterChip(selected = st.teacher, onClick = { vm.setRole(st.student, !st.teacher) }, label = { Text("أُحفِّظ طلابًا") })
                }
                Spacer(Modifier.height(4.dp))
                ProfileRow("مصحفي", if (st.student) "أخطائي وما يرسله لي مشايخي" else "أخطائي", st.current == SELF) { vm.switchProfile(SELF); onDismiss() }
                if (st.teacher) Text("طلابي", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            items(if (st.teacher) st.students else emptyList(), key = { it.id }) { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ProfileRow(
                            s.name,
                            s.email + if (s.dirty) " • تعديلات لم تُرسَل" else "",
                            st.current == s.id,
                        ) { vm.switchProfile(s.id); onDismiss() }
                    }
                    IconButton(onClick = { confirmDelete = s }) { Icon(Icons.Default.Delete, "حذف الطالب", tint = Color.Gray) }
                }
            }
            if (st.teacher && vm.requests.isNotEmpty()) {
                item { Text("طلبات انضمام", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                items(vm.requests, key = { "req" + it.id }) { r ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFFFF3E0), modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(r.studentName.ifBlank { r.studentEmail }, fontWeight = FontWeight.SemiBold)
                            Text(r.studentEmail, fontSize = 12.sp, color = Color.Gray)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                Button(onClick = { vm.answerRequest(r, true) }) { Text("قبول") }
                                OutlinedButton(onClick = { vm.answerRequest(r, false) }) { Text("رفض") }
                            }
                        }
                    }
                }
            }
            item {
                if (st.student) Text("مشايخي", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                if (st.student && st.teachers.isEmpty()) {
                    Text("اكتب إيميل جوجل الخاص بشيخك ليصله طلبك، فإذا قبِل وصلتك أخطاؤك وتقدّمك.", fontSize = 13.sp, color = Color.Gray)
                }
            }
            items(if (st.student) st.teachers else emptyList(), key = { it.linkId }) { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(if (t.teacherName.isNotBlank()) "الشيخ ${t.teacherName}" else t.teacherEmail, fontWeight = FontWeight.Medium)
                        Text(
                            when {
                                t.status == "pending" -> "${t.teacherEmail} • بانتظار قبول الشيخ"
                                t.status == "declined" -> "${t.teacherEmail} • رفض الطلب"
                                t.updatedAt > 0 -> "آخر تحديث: ${fmt.format(java.util.Date(t.updatedAt))}"
                                else -> "لم يرسل شيئًا بعد"
                            },
                            fontSize = 12.sp, color = Color.Gray,
                        )
                    }
                    if (t.status == "declined") IconButton(onClick = { vm.reRequestTeacher(t.linkId) }) { Icon(Icons.Default.Refresh, "إعادة الطلب") }
                    IconButton(onClick = { confirmUnlink = t }) { Icon(Icons.Default.Delete, if (t.status == "accepted") "فصل الشيخ" else "إلغاء الطلب", tint = Color.Gray) }
                }
            }
            item {
                if (st.student) OutlinedButton(onClick = onAddTeacher, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("إضافة شيخ") }
            }
        }
    }
    confirmUnlink?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmUnlink = null },
            title = { Text(if (t.status == "accepted") "فصل الشيخ؟" else "إلغاء الطلب؟") },
            text = { Text(if (t.status == "accepted") "تُحذف الأخطاء الواردة منه من هذا الجهاز ويُفصل ارتباطك به." else "يُحذف الطلب ولا يصل الشيخ بعد ذلك.") },
            confirmButton = { TextButton(onClick = { vm.unlinkTeacher(t.linkId); confirmUnlink = null }) { Text("نعم") } },
            dismissButton = { TextButton(onClick = { confirmUnlink = null }) { Text("إلغاء") } },
        )
    }
    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("حذف الطالب ${s.name}؟") },
            text = { Text("تُحذف أخطاؤه وجلساته من هذا الجهاز ويُفصل ارتباطه بك.") },
            confirmButton = { TextButton(onClick = { vm.deleteStudent(s.id); confirmDelete = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun ProfileRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) SelectColor.copy(alpha = 0.12f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, SelectColor) else null,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, color = Color.Gray)
        }
    }
}

@Composable
private fun AddTeacherDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة شيخ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    email, { email = it }, label = { Text("إيميل جوجل للشيخ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                Text("يصل الشيخَ طلبُك عند فتحه التطبيق بهذا الإيميل، فإذا قبِل ظهرتَ في «طلابي» عنده.", fontSize = 12.sp, color = Color.Gray)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(email) }, enabled = email.isNotBlank()) { Text("إرسال الطلب") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun LoginGate(busy: Boolean, error: String?, onSignIn: () -> Unit, onSkip: () -> Unit) {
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
                Text("تثبيت الحفظ", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(SLOGAN, fontSize = 15.sp, color = Green)
                Spacer(Modifier.height(12.dp))
                Text(
                    "سجِّل الدخول بحساب جوجل أولًا؛ به يرتبط الشيخ بطلابه ويصل الطالبَ ملفُّه.",
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Color.Gray,
                )
                Spacer(Modifier.height(28.dp))
                Button(onClick = onSignIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "جارٍ تسجيل الدخول…" else "تسجيل الدخول بحساب جوجل")
                }
                if (error != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = onSkip) { Text("المتابعة بلا حساب (مصحفي فقط)", fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun RoleDialog(onChoose: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = { onChoose(0) },
        title = { Text("كيف ستستخدم التطبيق؟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("يمكنك تغيير ذلك في أي وقت من «الحسابات والربط».", fontSize = 12.sp, color = Color.Gray)
                OutlinedButton(onClick = { onChoose(1) }, modifier = Modifier.fillMaxWidth()) { Text("أحفظ عند شيخ") }
                OutlinedButton(onClick = { onChoose(2) }, modifier = Modifier.fillMaxWidth()) { Text("أُحفِّظ طلابًا") }
                OutlinedButton(onClick = { onChoose(3) }, modifier = Modifier.fillMaxWidth()) { Text("الاثنان معًا") }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(0) }) { Text("لاحقًا") } },
    )
}


// ---------- الشرح التعريفي ----------
private val Green = Color(0xFF1B5E20)
private val GreenSoft = Color(0xFFE3F1E5)

private const val SLOGAN = "حتى لا يتفلَّت"

/** آية تشرح الاسم؛ كلمة «لِنُثَبِّتَ» وحدها بلون التطبيق */
@Composable
private fun SloganVerse() {
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append("﴿ كَذَٰلِكَ ")
            pushStyle(androidx.compose.ui.text.SpanStyle(color = Green, fontWeight = FontWeight.Bold))
            append("لِنُثَبِّتَ")
            pop()
            append(" بِهِ فُؤَادَكَ ۖ وَرَتَّلْنَاهُ تَرْتِيلًا ﴾")
        },
        fontSize = 22.sp, lineHeight = 38.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center,
    )
    Text("الفرقان: ٣٢", fontSize = 12.sp, color = Color.Gray)
    Spacer(Modifier.height(16.dp))
}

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
            .border(1.5.dp, Green, RoundedCornerShape(10.dp)).padding(12.dp),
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
private fun Onboarding(onDone: () -> Unit) {
    val slides = remember {
        listOf(
            IntroSlide(
                "تثبيت الحفظ",
                "رفيقك لمراجعة حفظ القرآن وتثبيته على مصحف المدينة، صفحةً صفحة وكلمةً كلمة.",
                emptyList(),
            ) { IntroCircle { MiniMushaf() } },
            IntroSlide(
                "سجِّل الخطأ بلمسة",
                "أثناء الاستماع، حدِّد الكلمة التي أخطأ فيها القارئ ثم اختر نوع الخطأ.",
                listOf("اضغط مطوّلًا على الكلمة", "اسحب لتحديد عدة كلمات، فتُحسب خطأً واحدًا على العبارة", "عند تصحيح الخطأ يختفي من المصحف ويُحسب في الإحصائيات"),
            ) {
                IntroCircle {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ", fontSize = 22.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(SelectColor.copy(alpha = 0.3f)).padding(horizontal = 8.dp, vertical = 2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MistakeType.entries.take(4).forEach { Dot(it.color, 22) }
                        }
                    }
                }
            },
            IntroSlide(
                "أنواع الأخطاء بألوان ثابتة",
                "لكل نوع لون لا يتغيّر، فتعرف نوع الخطأ بنظرة واحدة.",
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
                "يطلب الطالب الانضمام إلى شيخه بإيميل جوجل، ويقبل الشيخ أو يرفض.",
                listOf("بعد القبول يرى الشيخ أخطاء الطالب ويتابع تقدّمه", "يسجّل الطالب أخطاءه لنفسه فتظهر لشيخه أيضًا", "يستطيع الشيخ حذف أي خطأ أو تصحيحه", "التطبيق يعمل بلا حساب أيضًا لمصحفك الخاص"),
            ) {
                IntroCircle {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PersonBadge("طالب", Color(0xFF00897B))
                        Text("⟵ طلب", fontSize = 13.sp, color = Color.Gray)
                        PersonBadge("شيخ", Green)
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
                    TextButton(onClick = onDone, modifier = Modifier.alpha(if (last) 0f else 1f)) { Text("تخطّي", color = Color.Gray) }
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
                            Spacer(Modifier.height(20.dp))
                            SloganVerse()
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(s.body, textAlign = TextAlign.Center, color = Color.Gray)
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
                    if (pager.currentPage > 0) OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }) { Text("السابق") }
                    else Spacer(Modifier.width(88.dp))
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                        repeat(slides.size) { k ->
                            Box(
                                Modifier.padding(3.dp).height(8.dp).width(if (k == pager.currentPage) 22.dp else 8.dp)
                                    .clip(CircleShape).background(if (k == pager.currentPage) Green else Color(0xFFC8D6CA)),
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
