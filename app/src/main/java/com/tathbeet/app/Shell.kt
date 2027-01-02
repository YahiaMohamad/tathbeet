@file:OptIn(ExperimentalMaterial3Api::class)

package com.tathbeet.app

import androidx.compose.foundation.background
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.drawToBitmap

/** الأقسام الأربعة. screen = اسم الشاشة في الأرقام (زي الأول) */
internal enum class Tab(val label: String, val screen: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    MUSHAF("المصحف", "main", Icons.AutoMirrored.Outlined.MenuBook, Icons.AutoMirrored.Filled.MenuBook),
    MISTAKES("الأخطاء", "list", Icons.Outlined.ErrorOutline, Icons.Filled.Error),
    FOLLOW("المتابعة", "dashboard", Icons.Outlined.BarChart, Icons.Filled.BarChart),
    PEOPLE("الشيخ والطلاب", "accounts", Icons.Outlined.Group, Icons.Filled.Group),
}

@Composable
fun AppRoot(vm: AppViewModel, splash: Boolean = false) {
    var opening by remember { mutableStateOf(splash) }
    LaunchedEffect(Unit) { if (opening) { delay(1_400); opening = false } }
    // لازم يتقري هنا مش جوه SideEffect، وإلا تغيير لون الورق مايظهرش غير لما التطبيق يتفتح تاني
    val paper = vm.paperStyle
    SideEffect { PaperColor = when (paper) { 0 -> androidx.compose.ui.graphics.Color.White; 2 -> androidx.compose.ui.graphics.Color(0xFFFFFBF0); else -> androidx.compose.ui.graphics.Color(0xFFF8EBC8) } }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (opening) Splash() else TathbeetTheme(vm.themeMode) {
            if (!opening) Surface(Modifier.fillMaxSize()) { MainScreen(vm) }
        }
    }
}

@Composable
private fun MainScreen(vm: AppViewModel) {
    val profileState by vm.profiles.state.collectAsState()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = Tab.entries[tabIndex]
    // الصفحات المفتوحة فوق التابات، آخرها الظاهرة
    var stack by rememberSaveable { mutableStateOf("") }
    val pages = stack.split(',').filter { it.isNotEmpty() }
    val page = pages.lastOrNull()
    fun open(name: String) { stack = (pages + name).joinToString(",") }
    fun back() { stack = pages.dropLast(1).joinToString(",") }
    var choosingStyle by rememberSaveable { mutableStateOf(false) }
    var replayIntro by rememberSaveable { mutableStateOf(false) }
    var skipLogin by rememberSaveable { mutableStateOf(false) }
    var showIndex by rememberSaveable { mutableStateOf(false) }
    val showIntro = replayIntro || (!vm.onboarded && !profileState.roleChosen)
    val needLogin = vm.sync.googleReady && vm.accountEmail.isEmpty() && !skipLogin && !showIntro
    // عرض التحديث بعد الشرح وتسجيل الدخول واختيار الدور، حتى لا تتراكم النوافذ
    val ready = !showIntro && !needLogin && profileState.roleChosen
    val pickStyle = ready && (vm.askStyle || choosingStyle)
    val gate = vm.needMushaf && ready && !pickStyle
    val startupDone = ready && !pickStyle && !vm.needMushaf
    val screenName = when {
        showIntro -> "onboarding"
        needLogin -> "signin"
        page == "about" || page == "apps" -> "publisher"
        page != null -> page
        showIndex -> "index"
        else -> tab.screen
    }
    LaunchedEffect(screenName) { Insider.screen(screenName) }
    val snackbar = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val view = LocalView.current
    // صورة الشاشة قبل ما يتفتح الرأي، في الذاكرة بس
    fun feedback() {
        vm.feedbackShot = runCatching { view.drawToBitmap(Bitmap.Config.ARGB_8888) }.getOrNull()
        open("feedback")
    }

    LaunchedEffect(vm.message) {
        val m = vm.message ?: return@LaunchedEffect
        vm.message = null
        snackbar.showSnackbar(m)
    }
    // الرجوع من أي قسم يرجّع للمصحف، ومن المصحف يخرج
    BackHandler(enabled = page == null && tabIndex != 0) { tabIndex = 0 }
    BackHandler(enabled = page != null) { back() }

    val saved = rememberSaveableStateHolder()
    if (page == null) {
        saved.SaveableStateProvider("tabs") {
            Tabs(
                vm, profileState, tab,
                onTab = { tabIndex = it.ordinal },
                snackbar = snackbar,
                showIndex = showIndex, onIndex = { showIndex = it },
                onFeedback = ::feedback, onSettings = { open("settings") },
            )
        }
    } else saved.SaveableStateProvider(page) {
        when (page) {
            "settings" -> PageScaffold(SETTINGS_LABEL, ::back, ::feedback, snackbar) { m ->
                SettingsPage(vm, onFeedback = ::feedback, onApps = { vm.appsFocus = null; open("apps") }, onApp = { vm.appsFocus = it; open("apps") }, onAbout = { open("about") }, onIntro = { replayIntro = true }, onStyle = { choosingStyle = true }, modifier = m)
            }
            "apps" -> PageScaffold("تطبيقاتنا", ::back, ::feedback, snackbar) { AppsPage(it, focus = vm.appsFocus) }
            "about" -> PageScaffold("عن الناشر", ::back, ::feedback, snackbar) { AboutPage(it) }
            else -> PageScaffold(FEEDBACK_LABEL, ::back, null, snackbar) { FeedbackPage(vm, onSent = ::back, modifier = it) }
        }
    }

    Dialogs(vm, profileState, startupDone)
    if (gate) MushafGate(vm)
    if (pickStyle) StylePicker(vm, onDone = { vm.styleChosen(); choosingStyle = false })

    // أول ما يراه المستخدم الجديد: شرح قصير لفكرة التطبيق، ثم تسجيل الدخول
    if (showIntro && vm.askRegister) RegisterPicker(vm::chooseFormal)
    else if (showIntro) Onboarding(onDone = { vm.finishOnboarding(); replayIntro = false })
    if (needLogin) LoginGate(
        busy = vm.signingIn, error = vm.signInError,
        onSignIn = { vm.signIn(ctx) },
        onSkip = { skipLogin = true; Insider.count("signin_skipped") },
    )
    if (!needLogin && !showIntro && !profileState.roleChosen) RoleDialog(
        onChoose = { role ->
            // «بعدين» (0): تظهر الخيارات كلها حتى يختار من تاب «الشيخ والطلاب»
            vm.chooseRole(student = role == 1 || role == 3 || role == 0, teacher = role == 2 || role == 3 || role == 0)
            if (role != 0) tabIndex = Tab.PEOPLE.ordinal
        },
    )
}

@Composable
private fun Tabs(
    vm: AppViewModel,
    state: ProfileState,
    tab: Tab,
    onTab: (Tab) -> Unit,
    snackbar: SnackbarHostState,
    showIndex: Boolean,
    onIndex: (Boolean) -> Unit,
    onFeedback: () -> Unit,
    onSettings: () -> Unit,
) {
    // عرض 600dp أو أكتر: الأقسام على الجنب
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    // دوسة على مكان فاضي في المصحف تخفي الشريطين وترجّعهم
    var bare by rememberSaveable { mutableStateOf(false) }
    val hidden = bare && tab == Tab.MUSHAF
    val ctx = LocalContext.current
    val tabState = rememberSaveableStateHolder()
    val onMushaf = tab == Tab.MUSHAF
    if (onMushaf) FullScreen(hidden)
    // في المصحف المساحات ثابتة حتى والأشرطة مخفية، وفي الباقي الافتراضي
    val all = if (onMushaf) steadyBars() else ScaffoldDefaults.contentWindowInsets
    val content = if (wide) all.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End) else all
    Row(Modifier.fillMaxSize().background(if (hidden) Paper else MaterialTheme.colorScheme.background)) {
        if (wide) Keep(hidden, { bare = false }) { NavigationRail(
            windowInsets = all.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
        ) {
            Tab.entries.forEach { t ->
                NavigationRailItem(
                    selected = t == tab, onClick = { onTab(t) },
                    icon = { Icon(if (t == tab) t.selectedIcon else t.icon, null) },
                    label = { Text(t.label, maxLines = 1) },
                    modifier = Modifier.testTag("tab_" + t.screen),
                )
            }
        } }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = if (hidden) Paper else MaterialTheme.colorScheme.background,
            contentWindowInsets = content,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                Keep(hidden, { bare = false }) { CappedFont(1.15f) {
                    TopAppBar(
                        windowInsets = content.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        title = {
                            if (tab == Tab.MUSHAF) MushafTitle(vm, state) { onIndex(true) }
                            else Text(tab.label, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        },
                        actions = {
                            if (tab == Tab.MUSHAF) IconButton(onClick = { onIndex(true) }) { Icon(Icons.Outlined.Search, tr("دوّر على سورة أو صفحة", "ابحث عن سورة أو صفحة")) }
                            FeedbackAction(onFeedback)
                            SettingsAction(onSettings)
                        },
                    )
                } }
            },
            bottomBar = {
                Keep(hidden, { bare = false }) { Column(if (wide) Modifier.windowInsetsPadding(content.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)) else Modifier) {
                    if (tab == Tab.MUSHAF) state.currentStudent?.let { st ->
                        SendBar(st, vm.sync.ready, vm.accountEmail.isNotEmpty(), onSend = { vm.sendNow() }, onSignIn = { vm.signIn(ctx) })
                    }
                    if (!wide) CappedFont(1f) { NavigationBar(
                        windowInsets = content.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = t == tab, onClick = { onTab(t) },
                                icon = { Icon(if (t == tab) t.selectedIcon else t.icon, null) },
                                label = { Text(t.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("tab_" + t.screen),
                            )
                        }
                    } }
                } }
            },
        ) { pad ->
            val body = Modifier.padding(pad).fillMaxSize()
            tabState.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.MUSHAF -> Mushaf(vm, showIndex, onIndex, onBare = { bare = !bare }, modifier = body)
                    Tab.MISTAKES -> MistakesTab(vm, state, onGo = { vm.setPage(it); onTab(Tab.MUSHAF) }, modifier = body)
                    Tab.FOLLOW -> DashboardTab(vm, state, body)
                    Tab.PEOPLE -> PeopleTab(vm, state, onPicked = { onTab(Tab.MUSHAF) }, onSignIn = { vm.signIn(ctx) }, modifier = body)
                }
            }
        }
    }
}

/**
 * الشريط المخفي بيفضل واخد مكانه، فصفحة المصحف ماتتحركش ولا تتمط.
 * بيبقى شفاف ومقفول، ودوسة على مكانه ترجّعه.
 */
@Composable
private fun Keep(hidden: Boolean, onShow: () -> Unit, content: @Composable () -> Unit) {
    Box {
        Box(if (hidden) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier) { content() }
        if (hidden) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onShow() } })
    }
}

/** السورة والصفحة (دوسة تفتح الفهرس)، وتحتها «مصحفي أو طالب» لما يكون فيه طلاب */
@Composable
private fun MushafTitle(vm: AppViewModel, state: ProfileState, onIndex: () -> Unit) {
    val page = vm.currentPage
    val surah = vm.chapterForPage(page)?.name?.let { "سورة $it" } ?: "تثبيت"
    Column {
        if (state.hasChoice()) {
            Text("$surah • ${page.toArabicDigits()}", Modifier.clickable(onClick = onIndex), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ProfileSwitch(vm, state)
        } else Column(Modifier.clickable(onClick = onIndex)) {
            Text(surah, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("صفحة ${page.toArabicDigits()}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Mushaf(vm: AppViewModel, showIndex: Boolean, onIndex: (Boolean) -> Unit, onBare: () -> Unit, modifier: Modifier) {
    val mistakes by vm.visible.collectAsState()
    val byKey = remember(mistakes) { mistakes.groupBy { it.wordKey } }
    var addTarget by remember { mutableStateOf<List<Pair<Word, Int>>?>(null) }
    // التحديد بالسحب مثل واتساب: ضغطة مطوّلة على كلمة ثم سحب الإصبع على ما بعدها
    var dragSel by remember { mutableStateOf<List<Pair<Word, Int>>>(emptyList()) }
    val selectedKeys = remember(dragSel) { dragSel.mapIndexed { i, (w, _) -> w.key to i + 1 }.toMap() }
    val registry = remember { WordRegistry() }
    val haptic = LocalHapticFeedback.current
    var detailTarget by remember { mutableStateOf<Pair<Word, Int>?>(null) }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    var found by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(found) { if (found != null) { delay(3500); found = null } }

    CompositionLocalProvider(LocalContentColor provides Ink) {
        BoxWithConstraints(modifier.then(Modifier)) {
            // الجهاز اللوحي في الوضع الأفقي: صفحتان متجاورتان
            val twoPage = maxWidth > maxHeight && maxWidth >= 600.dp
            var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            CompositionLocalProvider(LocalSelected provides selectedKeys, LocalRegistry provides registry, LocalFound provides found) {
                Surface(color = Paper, modifier = Modifier.fillMaxSize()) { CompositionLocalProvider(LocalMushafStyle provides MushafStyle.of(vm.mushafStyle)) {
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
                            }
                            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onBare)
                            .testTag("page"),
                    ) {
                        // حجم خط المصحف محسوب على الشاشة نفسها، فخط الموبايل الكبير كان بيركّب الكلمات
                        CappedFont(1f) {
                            MushafPager(
                                vm = vm, twoPage = twoPage, byKey = byKey,
                                jumpTo = jumpTo, onJumpDone = { jumpTo = null },
                                onTap = { w, p -> if (byKey.containsKey(w.key)) detailTarget = w to p },
                            )
                        }
                    }
                }
            } }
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
    if (showIndex) IndexSheet(vm, onDismiss = { onIndex(false) }, onGo = { p, ayah -> onIndex(false); jumpTo = p; found = ayah })
}

/** الأسئلة القصيرة: تحديث، حساب تاني، طلب انضمام، خروج */
@Composable
private fun Dialogs(vm: AppViewModel, state: ProfileState, startupDone: Boolean) {
    val ctx = LocalContext.current
    vm.accountQuestion?.let { q ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(tr("أخطاء من حساب تاني", "أخطاء من حساب آخر")) },
            text = {
                Text(
                    tr("على الموبايل ده أخطاء (${q.count.toArabicDigits()}) بتاعة الحساب ${q.oldEmail}.\n", "على هذا الهاتف أخطاء (${q.count.toArabicDigits()}) تخص الحساب ${q.oldEmail}.\n") +
                        tr("تضيفها للحساب ${q.newEmail}؟ لو قلت «لا» هتفضل محفوظة لصاحبها، وتظهر لما يدخل تاني.", "أتضيفها إلى الحساب ${q.newEmail}؟ إن اخترت «لا» بقيت محفوظة لصاحبها، وتظهر عند دخوله مجددًا."),
                )
            },
            confirmButton = { TextButton(onClick = { vm.answerAccountQuestion(true) }) { Text(tr("ضيفها", "أضفها")) } },
            dismissButton = { TextButton(onClick = { vm.answerAccountQuestion(false) }) { Text("لا") } },
        )
    }
    vm.update?.takeIf { startupDone }?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.dismissUpdate() },
            title = { Text("تحديث جديد") },
            text = {
                Text(
                    tr("فيه إصدار أحدث (رقم ${r.build})", "يوجد إصدار أحدث (رقم ${r.build})") +
                        if (r.size > 0) tr("، حجمه حوالي ${(r.size / 1_048_576).coerceAtLeast(1).toInt().toArabicDigits()} ميجا.", "، حجمه نحو ${(r.size / 1_048_576).coerceAtLeast(1).toInt().toArabicDigits()} ميجابايت.") else ".",
                )
            },
            confirmButton = { TextButton(onClick = { vm.startUpdate() }) { Text(tr("حدّث دلوقتي", "حدّث الآن")) } },
            dismissButton = { TextButton(onClick = { vm.dismissUpdate() }) { Text(tr("بعدين", "لاحقًا")) } },
        )
    }
    if (vm.installing) AlertDialog(
        onDismissRequest = {},
        title = { Text(tr("بيتحدّث دلوقتي", "يجري التحديث الآن")) },
        text = { Text(tr("التطبيق هيتقفل. افتحه تاني بعد ثواني.", "سيُغلق التطبيق. افتحه مجددًا بعد ثوانٍ.")) },
        confirmButton = {},
    )
    vm.updateProgress?.let { p ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(tr("التحديث بينزل", "يجري تنزيل التحديث")) },
            text = {
                Column {
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("${(p * 100).toInt().toArabicDigits()}٪", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {},
        )
    }
    if (vm.unsentOnSignOut) AlertDialog(
        onDismissRequest = { vm.unsentOnSignOut = false },
        title = { Text(tr("لسه فيه حاجات ماوصلتش", "توجد بيانات لم تصل بعد")) },
        text = { Text(tr("فيه حاجات لسه ماوصلتش لحسابك. افتح النت دقيقة قبل ما تخرج.", "بعض البيانات لم تصل إلى حسابك بعد. اتصل بالإنترنت دقيقة قبل الخروج.")) },
        confirmButton = { TextButton(onClick = { vm.unsentOnSignOut = false }) { Text(tr("استنى", "انتظر")) } },
        dismissButton = { TextButton(onClick = { vm.signOut(ctx, anyway = true) }) { Text(tr("اخرج برضه", "اخرج على أي حال")) } },
    )
    // طلب انضمام من طالب بانتظار قرار الشيخ
    val request = vm.requests.firstOrNull()
    if (request != null && state.roleChosen && state.teacher && startupDone) AlertDialog(
        onDismissRequest = {},
        title = { Text("طلب انضمام من ${request.studentName.ifBlank { request.studentEmail }}") },
        text = { Text(tr("الطالب ${request.studentName} (${request.studentEmail}) عايز يحفظ عندك. لو قبلت هيتعمل له ملف عندك، وتوصله أخطاءه وتقدّمه. تقبل؟", "يريد الطالب ${request.studentName} (${request.studentEmail}) أن يحفظ عندك. إن قبلت أُنشئ له ملف لديك، ووصلته أخطاؤه وتقدّمه. أتقبل؟")) },
        confirmButton = { TextButton(onClick = { vm.answerRequest(request, true) }) { Text("اقبل") } },
        dismissButton = { TextButton(onClick = { vm.answerRequest(request, false) }) { Text("ارفض") } },
    )
}
