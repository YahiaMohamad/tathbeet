package com.tathbeet.app

import android.util.Log
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = QuranRepository(app)
    val sync = Sync(app)
    val profiles = ProfileRepo(app)
    private val prefs = app.getSharedPreferences("app", 0)

    init { Insider.init(app) }

    var chapters by mutableStateOf<List<Chapter>>(emptyList()); private set
    var hafsFamily by mutableStateOf<FontFamily?>(null); private set
    var message by mutableStateOf<String?>(null)
    /** عدد الصفحات اللي على الموبايل فعلًا (بيتحسب من الملفات) */
    var downloadedPages by mutableIntStateOf(0); private set
    var mushafStyle by mutableIntStateOf(prefs.getInt("mushafStyle", 0)); private set
    fun chooseMushafStyle(id: Int) {
        mushafStyle = id; prefs.edit().putInt("mushafStyle", id).apply()
        choosePaper(MushafStyle.of(id).paper)
    }
    /** التسطيب الجديد بيتسأل عن الشكل مرة واحدة */
    var askStyle by mutableStateOf(false); private set
    fun styleChosen() { askStyle = false; prefs.edit().putBoolean("styleAsked", true).apply() }

    var downloading by mutableStateOf(false); private set
    /** أول تسطيب: التطبيق مايفتحش غير لما المصحف كله ينزل. اللي عنده صفحات من قبل بيكمّل في الخلفية */
    var needMushaf by mutableStateOf(false); private set
    private var downloadJob: Job? = null
    /** سبب وقوف التحميل (فاضي = مفيش مشكلة) */
    var downloadProblem by mutableStateOf(""); private set

    /** المظهر: 0 = زي الموبايل، 1 = فاتح، 2 = غامق */
    var themeMode by mutableIntStateOf(prefs.getInt("themeMode", 0)); private set
    fun chooseTheme(v: Int) { themeMode = v; prefs.edit().putInt("themeMode", v).apply() }
    /** صورة الشاشة اللي كان فيها المستخدم لما فتح الرأي (في الذاكرة بس) */
    var feedbackShot: Bitmap? = null
    /** سحب لتحت في «الأخطاء» */
    var pulling by mutableStateOf(false); private set
    fun pullRefresh() {
        viewModelScope.launch {
            pulling = true
            if (profiles.value.current != SELF) refreshStudentSelf(force = true) else refreshTeachers(force = true)
            delay(1200)
            pulling = false
        }
    }
    /** سؤال قبل الخروج من الحساب لو فيه حاجة لسه ماوصلتش */
    var unsentOnSignOut by mutableStateOf(false)
    var currentPage by mutableIntStateOf(prefs.getInt("page", 1)); private set
    /** لون الورق: 0 = أبيض، 1 = أصفر ورقي (الافتراضي)، 2 = كريمي فاتح */
    // ---------- التحديث من داخل التطبيق ----------
    private val updater = Updater(app)
    /** إصدار أحدث متاح (null = لا شيء أو أُجِّل) */
    var update by mutableStateOf<Updater.Release?>(null); private set
    /** تقدّم التنزيل 0..1 أثناء التنزيل، وإلا null */
    var updateProgress by mutableStateOf<Float?>(null); private set
    var checkingUpdate by mutableStateOf(false); private set
    private var pendingApk: File? = null
    /** بيتركّب دلوقتي: رسالة «هيتقفل» ظاهرة */
    var installing by mutableStateOf(false); private set

    /** مفتاح «النسخ التجريبية»، مقفول من الأول */
    var beta by mutableStateOf(prefs.getBoolean("beta", false)); private set
    fun chooseBeta(on: Boolean) {
        beta = on
        update = null
        prefs.edit().putBoolean("beta", on).remove("lastUpdateCheck").apply()
        checkUpdate(manual = false)
    }
    /** التطبيق اللي دوسنا على أيقونته المطفية: «تطبيقاتنا» تنزل لكارته */
    var appsFocus: String? = null

    /** التحقق تلقائيًا عند كل فتح للتطبيق (بفاصل 5 دقائق على الأكثر)، أو فورًا عند طلب المستخدم */
    fun checkUpdate(manual: Boolean) {
        if (checkingUpdate || updateProgress != null) return
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong("lastUpdateCheck", 0L) < 5 * 60_000L) return
        viewModelScope.launch {
            checkingUpdate = true
            try {
                val r = updater.newer(beta)
                prefs.edit().putLong("lastUpdateCheck", now).apply()
                update = r
                if (r != null && prefs.getInt("updateShownFor", 0) != r.build) {
                    prefs.edit().putInt("updateShownFor", r.build).apply()
                    Insider.count("update_shown")
                }
                if (manual && r == null) message = "انت على أحدث نسخة ✓"
            } catch (e: Exception) {
                if (manual) message = "معرفناش نشوف فيه تحديث ولا لأ، اتأكد من النت"
            } finally { checkingUpdate = false }
        }
    }

    fun dismissUpdate() { update = null }

    fun startUpdate() {
        val r = update ?: return
        if (updateProgress != null) return
        viewModelScope.launch {
            updateProgress = 0f
            Insider.count("update_tapped")
            try {
                val apk = updater.download(r) { updateProgress = it }
                update = null
                Insider.count("update_downloaded")
                installApk(apk)
            } catch (e: Exception) {
                Insider.count("update_failed")
                message = "التحديث منزلش، اتأكد من النت وجرّب تاني"
            } finally { updateProgress = null }
        }
    }

    private fun installApk(apk: File) {
        val app = getApplication<Application>()
        if (!updater.canInstall()) {
            // يلزم السماح للتطبيق بالتثبيت مرة واحدة، ثم نكمل عند العودة إليه
            pendingApk = apk
            message = "اسمح لـ«تثبيت» يثبّت التطبيقات، وارجع تاني عشان التحديث يكمل"
            app.startActivity(updater.unknownSourcesIntent())
            return
        }
        pendingApk = null
        SelfInstall.listener = { failure ->
            installing = false
            if (failure != null) { Insider.count("update_failed"); message = failure }
        }
        viewModelScope.launch {
            // أندرويد الأقدم من 12 بيعرض شاشة التأكيد دايمًا، فمنقولش إنه هيتقفل لوحده
            installing = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
            // نحفظ الجلسة قبل ما أندرويد يقفل التطبيق
            endSession(); flushPending()
            delay(2000)
            try {
                withContext(Dispatchers.IO) { SelfInstall.commit(app, apk) }
                startSession()
                delay(60_000)
                installing = false
            } catch (e: Exception) {
                installing = false
                startSession()
                // الطريقة القديمة لو الجلسة ماتعملتش
                app.startActivity(updater.installIntent(apk))
            }
        }
    }

    private fun resumePendingInstall() {
        val apk = pendingApk ?: return
        if (apk.exists() && updater.canInstall()) installApk(apk)
    }

    /** الشرح التعريفي عند أول فتح */
    var onboarded by mutableStateOf(prefs.getBoolean("onboarded", false)); private set
    fun finishOnboarding() { onboarded = true; prefs.edit().putBoolean("onboarded", true).apply() }

    var paperStyle by mutableIntStateOf(prefs.getInt("paperStyle", 1)); private set
    /** إظهار هيئة الكتاب (كعب الصفحة وحوافها) في عرض الصفحة الواحدة */
    var bookEdges by mutableStateOf(prefs.getBoolean("bookEdges", true)); private set
    fun choosePaper(v: Int) { paperStyle = v; prefs.edit().putInt("paperStyle", v).apply() }
    fun chooseBookEdges(v: Boolean) { bookEdges = v; prefs.edit().putBoolean("bookEdges", v).apply() }
    var refreshing by mutableStateOf(false); private set
    /** إيميل الحساب المسجَّل دخوله (فارغ = غير مسجَّل) */
    var accountEmail by mutableStateOf(sync.email); private set

    // ---------- الملفات: مصحفي، وكل طالب، وما ورد من كل شيخ ----------
    private val stores = HashMap<String, MistakeStore>()

    private fun storeFor(key: String): MistakeStore = stores.getOrPut(key) {
        MistakeStore(getApplication(), if (key == SELF) "mistakes.json" else "mistakes_${key.replace(Regex("[^A-Za-z0-9._-]"), "_")}.json")
    }
    private fun studentKey(id: String) = "s_$id"
    private fun teacherKey(linkId: String) = "t_$linkId"
    /** ما سجّله الطالب لنفسه، كما يراه شيخه */
    private fun selfKey(id: String) = "x_$id"
    private fun currentKey(): String = profiles.value.current.let { if (it == SELF) SELF else studentKey(it) }

    /** الملفات المعروضة الآن: مصحفي = أخطائي + ما ورد من مشايخي، أو ملف الطالب المختار */
    private val viewKeys = profiles.state.map { st ->
        if (st.current == SELF) listOf(SELF) + st.teachers.filter { it.status == "accepted" }.map { teacherKey(it.linkId) } else listOf(studentKey(st.current), selfKey(st.current))
    }.distinctUntilChanged()

    /** كل الأخطاء المعروضة بما فيها المصحَّحة (للإحصائيات) */
    val allMistakes: StateFlow<List<Mistake>> = viewKeys.flatMapLatest { keys ->
        combine(keys.map { storeFor(it).items }) { arr -> arr.flatMap { it } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** الأخطاء القائمة فقط (تُلوَّن في المصحف) */
    val visible: StateFlow<List<Mistake>> = allMistakes.map { l -> l.filter { it.resolvedAt == 0L } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sessions: StateFlow<List<Session>> = viewKeys.flatMapLatest { keys ->
        combine(keys.map { storeFor(it).sessions }) { arr -> arr.flatMap { it } }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---------- أخطاء «مصحفي» على الحساب ----------
    private val cloud = CloudSelf(
        app, sync, prefs, storeFor(SELF),
        onRemoteApplied = { markDirty(SELF); flushPending() },
        onError = { message = it },
    )
    var accountQuestion by mutableStateOf<CloudSelf.Question?>(null); private set

    private fun startCloud() {
        accountQuestion = cloud.question()
        cloud.start()
    }

    fun answerAccountQuestion(merge: Boolean) {
        accountQuestion = null
        cloud.switchAccount(merge)
        markDirty(SELF)
        flushPending()
    }

    /** هل يُمسح من الأجهزة الأخرى أيضًا؟ */
    val selfSynced: Boolean get() = profiles.value.current == SELF && sync.signedIn && cloud.mayShare

    init {
        viewModelScope.launch { storeFor(SELF).items.collect { cloud.onLocalChanged() } }
        initMushaf()
        loadMeta()
        // الشيخ لا يحتفظ إلا بطلاب قبِلهم (يُسقَط ما بقي من إصدارات سابقة)
        profiles.update { st ->
            val keep = st.students.filter { it.status == "accepted" && it.linkId.isNotEmpty() }
            st.copy(students = keep, current = if (keep.any { it.id == st.current }) st.current else SELF)
        }
    }

    fun loadMeta() {
        viewModelScope.launch {
            if (chapters.isEmpty()) runCatching { repo.chapters() }.onSuccess { chapters = it }
            if (hafsFamily == null) repo.hafsFont()?.let { f ->
                runCatching { FontFamily(Typeface.createFromFile(f)) }.onSuccess { hafsFamily = it }
            }
        }
    }

    fun setPage(p: Int) {
        currentPage = p.coerceIn(1, QuranRepository.PAGE_COUNT)
        prefs.edit().putInt("page", currentPage).apply()
        session?.pages?.add(currentPage)
    }

    fun chapterForPage(p: Int): Chapter? = chapters.lastOrNull { it.startPage <= p }
    fun chapterName(surah: Int): String = chapters.find { it.id == surah }?.name ?: "رقم ${surah.toArabicDigits()}"
    fun pageFamily(p: Int, tf: Typeface?): FontFamily? = tf?.let { FontFamily(it) }

    fun profileLabel(st: ProfileState = profiles.value): String =
        st.currentStudent?.let { "الطالب: ${it.name}" } ?: "مصحفي"

    // ---------- جلسات التسميع ----------
    private class ActiveSession(val key: String, val start: Long, val pages: MutableSet<Int>) {
        var added = 0
        var resolved = 0
    }
    private var session: ActiveSession? = null

    private fun startSession() {
        if (session == null) session = ActiveSession(currentKey(), System.currentTimeMillis(), mutableSetOf(currentPage))
    }

    private fun endSession() {
        val s = session ?: return
        session = null
        val end = System.currentTimeMillis()
        // تُحفظ الجلسة إن طالت دقيقة فأكثر أو سُجّل فيها شيء
        if (end - s.start >= 60_000 || s.added > 0 || s.resolved > 0) {
            storeFor(s.key).addSession(Session(newId(), s.start, end, s.pages.sorted(), s.added, s.resolved))
            markDirty(s.key)
        }
    }

    /** التطبيق ظهر أمام المستخدم */
    fun onForeground() {
        Insider.user(accountEmail)
        Insider.start()
        accountEmail = sync.email
        startSession()
        startCloud()
        refreshTeachers(force = false)
        refreshRequests()
        refreshStudents()
        resumePendingInstall()
        SelfInstall.showPending(getApplication())
        checkUpdate(manual = false)
        refreshStudentSelf()
        downloadMushaf()
    }

    /** التطبيق خرج من الشاشة: إنهاء الجلسة وإرسال ما لم يُرسَل */
    fun onBackground() {
        Insider.user(accountEmail)
        Insider.stop()
        endSession()
        flushPending()
        cloud.stop()
    }

    // ---------- تسجيل الأخطاء ----------
    private fun markDirty(key: String) {
        if (key == SELF) prefs.edit().putBoolean("selfDirty", true).apply()
        if (key.startsWith("s_")) profiles.updateStudent(key.removePrefix("s_")) { it.copy(dirty = true) }
    }

    /** تسجيل خطأ واحد على كلمة أو أكثر */
    fun addMistakes(targets: List<Pair<Word, Int>>, type: MistakeType, note: String) {
        val now = System.currentTimeMillis()
        val valid = targets.filter { (w, _) -> type != MistakeType.MISSED_WAQF || w.hasWaqfLazim() }
        // "نسيان بداية الآية" يُسجَّل دائمًا على أول كلمة في الآية
        val entries = valid.map { (w, p) ->
            val key = if (type == MistakeType.FORGOT_AYAH_START) "${w.surah}:${w.ayah}:1" else w.key
            Triple(key, w.text, p)
        }.distinctBy { it.first }
        if (entries.isEmpty()) return
        val group = if (entries.size > 1) newId() else ""
        storeFor(currentKey()).addAll(entries.map { (key, text, p) ->
            Mistake(newId(), key, text, p, type, note, now, group)
        })
        Insider.count(if (profiles.value.current == SELF) "mistake_self" else "mistake_sheikh")
        startSession()
        session?.let { it.added += entries.size }
        markDirty(currentKey())
    }

    /** خطأ سجّله الطالب لنفسه ويراه شيخه: يستطيع الشيخ حذفه أو تصحيحه، ويصل ذلك لجهاز الطالب */
    private fun isStudentOwn(m: Mistake) = m.from.startsWith("الطالب ") && profiles.value.current != SELF

    private fun hiddenKey(id: String) = "hid_$id"

    private fun studentSelfOp(ms: List<Mistake>, resolve: Boolean) {
        val id = profiles.value.current
        val st = profiles.value.students.firstOrNull { it.id == id && it.status == "accepted" } ?: return
        if (!sync.signedIn) { message = "ادخل بحساب جوجل الأول"; return }
        val ids = ms.map { it.id }.toSet()
        val at = if (resolve) System.currentTimeMillis() else 0L
        sync.sendSelfOps(st.linkId, ids.map { "$it|$at" }) { message = "الدعوة موصلتش للطالب، اتأكد من النت" }
        prefs.edit().putStringSet(hiddenKey(id), (prefs.getStringSet(hiddenKey(id), emptySet()).orEmpty() + ids)).apply()
        val store = storeFor(selfKey(id))
        store.replaceAll(store.items.value.filterNot { it.id in ids }, emptyList())
        Insider.count(if (resolve) "mistake_resolved" else "mistake_deleted")
        message = if (resolve) "اتصحّح، وهيظهر للطالب لما موبايله يحدّث" else "اتحذف، وهيظهر للطالب لما موبايله يحدّث"
    }

    private fun ownOnly(m: Mistake): Boolean {
        if (m.from.isNotEmpty()) {
            message = "الخطأ ده سجّله الشيخ ${m.from}، وبيتعدّل من موبايله"
            return false
        }
        return true
    }

    private fun groupOf(m: Mistake) = allMistakes.value.filter { it.group == m.group && it.resolvedAt == 0L }

    fun resolveMistake(m: Mistake) {
        if (isStudentOwn(m)) { studentSelfOp(listOf(m), true); return }
        if (!ownOnly(m)) return
        storeFor(currentKey()).resolve(m.id, System.currentTimeMillis())
        Insider.count("mistake_resolved")
        startSession(); session?.let { it.resolved++ }
        markDirty(currentKey())
    }

    fun resolveGroup(m: Mistake) {
        if (isStudentOwn(m)) { studentSelfOp(groupOf(m).ifEmpty { listOf(m) }, true); return }
        if (!ownOnly(m)) return
        val n = allMistakes.value.count { it.group == m.group && it.resolvedAt == 0L }
        storeFor(currentKey()).resolveGroup(m.group, System.currentTimeMillis())
        Insider.count("mistake_resolved")
        startSession(); session?.let { it.resolved += n }
        markDirty(currentKey())
    }

    fun deleteMistake(m: Mistake) {
        if (isStudentOwn(m)) { studentSelfOp(listOf(m), false); return }
        if (!ownOnly(m)) return
        Insider.count("mistake_deleted")
        storeFor(currentKey()).remove(m.id); markDirty(currentKey())
    }

    fun deleteGroup(m: Mistake) {
        if (isStudentOwn(m)) { studentSelfOp(groupOf(m).ifEmpty { listOf(m) }, false); return }
        if (!ownOnly(m)) return
        Insider.count("mistake_deleted")
        storeFor(currentKey()).removeGroup(m.group); markDirty(currentKey())
    }

    fun clearCurrent() {
        storeFor(currentKey()).clear(); markDirty(currentKey())
    }

    /** كل الكلمات بين كلمتين (شاملة لهما) من الصفحات المحمَّلة */
    fun wordsBetween(a: Pair<Word, Int>, b: Pair<Word, Int>): List<Pair<Word, Int>> {
        val (from, to) = if (wordOrder.compare(a.first, b.first) <= 0) a to b else b to a
        return (from.second..to.second).flatMap { p ->
            repo.cachedPage(p)?.words.orEmpty().map { it to p }
        }.filter { (w, _) ->
            !w.isEnd && wordOrder.compare(w, from.first) >= 0 && wordOrder.compare(w, to.first) <= 0
        }
    }

    // ---------- الملفات الشخصية ----------
    fun chooseRole(student: Boolean, teacher: Boolean) {
        profiles.update { it.copy(roleChosen = true, student = student, teacher = teacher) }
        if (student) refreshTeachers(force = true)
        if (teacher) refreshStudents(force = true)
    }

    fun setRole(student: Boolean, teacher: Boolean) = chooseRole(student, teacher)

    fun switchProfile(id: String) {
        if (id == profiles.value.current) return
        endSession()
        flushPending()
        profiles.update { it.copy(current = id) }
        startSession()
        refreshStudentSelf()
    }

    /** اسم الشيخ كما يظهر للطالب: اسم حساب جوجل */
    private fun myLabel(): String = profiles.value.myName.ifBlank { sync.displayName }

    // ---------- الشيخ: طلبات الانضمام ----------
    /** طلبات طلاب بانتظار قبول الشيخ */
    var requests by mutableStateOf<List<Sync.Remote>>(emptyList()); private set
    private var lastRequests = 0L
    private var requestsBusy = false

    /** يسأل الخادم عن الطلبات المعلَّقة فقط (قراءة لكل طلب معلَّق) */
    fun refreshRequests(force: Boolean = false, minGapMs: Long = 5 * 60_000) {
        if (!profiles.value.teacher || !sync.signedIn || requestsBusy) return
        val now = System.currentTimeMillis()
        if (!force && now - lastRequests < minGapMs) return
        lastRequests = now
        viewModelScope.launch {
            requestsBusy = true
            try {
                val known = profiles.value.students.map { it.linkId }.toSet()
                requests = sync.fetchRequests().filter { it.id !in known }
                if (force) message = if (requests.isEmpty()) "مفيش طلبات انضمام جديدة" else "عندك ${requests.size} طلب انضمام"
            } catch (e: Exception) {
                if (force) message = "التحديث منفعش، اتأكد من النت"
            } finally { requestsBusy = false }
        }
    }

    private var lastStudents = 0L
    private var studentsBusy = false

    /**
     * الشيخ: طلابه من الخادم. بيرجّع اللي مش على الجهاز (موبايل جديد أو مسح التطبيق)،
     * ويحدّث ملف أي طالب اتعدّل من موبايل تاني، طالما مفيش هنا تعديلات لسه ماتبعتتش.
     */
    fun refreshStudents(force: Boolean = false) {
        if (!profiles.value.teacher || !sync.signedIn || studentsBusy) return
        val now = System.currentTimeMillis()
        if (!force && now - lastStudents < 5 * 60_000) return
        studentsBusy = true
        viewModelScope.launch {
            try {
                for (r in sync.fetchStudents()) {
                    val known = profiles.value.students.firstOrNull { it.linkId == r.id }
                    val st = known ?: StudentProfile(newId(), r.studentName.ifBlank { r.studentEmail }, r.studentEmail, r.id, status = "accepted")
                    val store = storeFor(studentKey(st.id))
                    val lost = store.loadFailed || store.wasRecovered
                    val empty = store.items.value.isEmpty() && store.sessions.value.isEmpty()
                    val apply = known == null || lost ||
                        (!st.dirty && r.updatedAt > st.serverAt && (st.serverAt > 0 || empty))
                    if (apply) {
                        store.replaceAll(MistakeStore.decodeMistakes(r.mistakes, ""), MistakeStore.decodeSessions(r.sessions))
                        store.recoveryHandled()
                    }
                    val next = st.copy(serverAt = maxOf(st.serverAt, r.updatedAt), parts = if (apply) r.parts else st.parts)
                    profiles.update { p -> p.copy(students = if (known == null) p.students + next else p.students.map { if (it.id == next.id) next else it }) }
                }
                lastStudents = now
            } catch (e: Exception) {
                if (force) message = "طلابك لسه مارجعوش، اتأكد من النت"
            } finally { studentsBusy = false }
        }
    }

    /** قبول الطلب ينشئ ملف الطالب عند الشيخ؛ والرفض لا ينشئ شيئًا */
    fun answerRequest(r: Sync.Remote, accept: Boolean) {
        viewModelScope.launch {
            try {
                sync.answer(r.id, accept, myLabel())
                requests = requests.filterNot { it.id == r.id }
                if (accept) {
                    profiles.update { st ->
                        if (st.students.any { it.linkId == r.id }) st
                        else st.copy(students = st.students + StudentProfile(newId(), r.studentName.ifBlank { r.studentEmail }, r.studentEmail, r.id, status = "accepted"))
                    }
                    message = "${r.studentName.ifBlank { r.studentEmail }} بقى من طلابك"
                } else message = "رفضت الطلب"
            } catch (e: Exception) {
                message = "ردّك موصلش، اتأكد من النت"
            }
        }
    }

    fun renameStudent(id: String, name: String) {
        if (name.isBlank()) return
        profiles.updateStudent(id) { it.copy(name = name.trim(), dirty = true) }
    }

    /** يفصل الطالب: يُحذف ملفه من هذا الجهاز ومستند الربط من الخادم */
    fun deleteStudent(id: String) {
        val s = profiles.value.students.firstOrNull { it.id == id }
        if (s != null && s.linkId.isNotEmpty() && sync.signedIn) {
            viewModelScope.launch { runCatching { sync.deleteLink(s.linkId) } }
        }
        if (profiles.value.current == id) switchProfile(SELF)
        storeFor(studentKey(id)).deleteFile()
        stores.remove(studentKey(id))
        storeFor(selfKey(id)).deleteFile()
        stores.remove(selfKey(id))
        profiles.update { st -> st.copy(students = st.students.filterNot { it.id == id }) }
    }

    // ---------- الحساب ----------
    var signingIn by mutableStateOf(false); private set
    var signInError by mutableStateOf<String?>(null); private set

    fun signIn(activity: android.content.Context) {
        if (signingIn) return
        viewModelScope.launch {
            signingIn = true; signInError = null
            val err = sync.signInWithGoogle(activity)
            signingIn = false
            accountEmail = sync.email
            if (err != null) { Insider.count("signin_failed"); signInError = err; message = err; return@launch }
            Insider.user(sync.email)
            Insider.count("signin_ok")
            message = "دخلت بحساب ${sync.email}"
            startCloud()
            flushPending()
            refreshTeachers(force = true)
            refreshRequests(force = false, minGapMs = 0)
            refreshStudents(force = true)
        }
    }

    fun signOut(activity: android.content.Context, anyway: Boolean = false) {
        unsentOnSignOut = false
        viewModelScope.launch {
            endSession(); flushPending()
            if (!anyway && !sync.allSent()) { unsentOnSignOut = true; startSession(); return@launch }
            cloud.stop()
            sync.signOut(activity)
            accountEmail = ""
            Insider.user("")
            requests = emptyList()
            message = "خرجت من الحساب"
        }
    }

    // ---------- المزامنة ----------
    /** الشيخ: إرسال كل ملف طالب فيه تعديلات لم تُرسَل (كتابة واحدة لكل ملف) */
    fun flushPending(): Int {
        if (!sync.signedIn) return 0
        var sent = 0
        for (st in profiles.value.students.filter { it.dirty && it.linkId.isNotEmpty() && it.status == "accepted" }) {
            val store = storeFor(studentKey(st.id))
            // ملف ضاع: ماينفعش الفاضي يتكتب فوق اللي على الخادم
            if (store.loadFailed || store.wasRecovered) continue
            val ms = store.items.value
            val parts = sync.push(
                st.linkId, myLabel(), st.name,
                MistakeStore.encodeMistakes(ms), MistakeStore.encodeSessions(store.sessions.value),
                ms.count { it.resolvedAt == 0L }, st.parts,
                // اترفضت: تتبعت تاني، ومايتكتبش فوقها من الخادم
                onFail = { profiles.updateStudent(st.id) { it.copy(dirty = true) } },
            ) ?: continue
            profiles.updateStudent(st.id) { it.copy(dirty = false, lastSentAt = System.currentTimeMillis(), parts = parts) }
            sent++
        }
        // الطالب: أخطاؤه الشخصية تظهر لشيوخه المرتبطين (كتابة لكل شيخ، ولا شيء إن لم يتغيّر)
        val accepted = profiles.value.teachers.filter { it.status == "accepted" }
        if (accepted.isNotEmpty() && cloud.mayShare && prefs.getBoolean("selfDirty", false)) {
            val own = storeFor(SELF).items.value.filter { it.from.isEmpty() && it.resolvedAt == 0L }.sortedByDescending { it.createdAt }
            val lines = ArrayList<Mistake>()
            var bytes = 0
            for (m in own) {
                val n = MistakeStore.encodeMistakes(listOf(m)).toByteArray().size + 1
                if (bytes + n > 800_000) break
                bytes += n; lines += m
            }
            val data = MistakeStore.encodeMistakes(lines)
            accepted.forEach { sync.pushSelf(it.linkId, data, lines.size) }
            prefs.edit().putBoolean("selfDirty", false).apply()
        }
        return sent
    }

    private val selfFetchedAt = HashMap<String, Long>()

    /** الشيخ: جلب ما سجّله الطالب المعروض لنفسه (قراءة مستند واحد، وبحد أدنى دقيقتين بين مرة وأخرى) */
    fun refreshStudentSelf(force: Boolean = false) {
        val id = profiles.value.current
        if (id == SELF || !sync.signedIn) return
        val st = profiles.value.students.firstOrNull { it.id == id && it.status == "accepted" } ?: return
        val now = System.currentTimeMillis()
        if (!force && now - (selfFetchedAt[id] ?: 0L) < 2 * 60_000) return
        selfFetchedAt[id] = now
        viewModelScope.launch {
            try {
                val data = sync.fetchSelf(st.linkId)
                val all = MistakeStore.decodeMistakes(data, "الطالب ${st.name}")
                // ما طلب الشيخ حذفه ولم يطبّقه جهاز الطالب بعد يبقى مخفيًّا
                val hidden = prefs.getStringSet(hiddenKey(id), emptySet()).orEmpty() intersect all.map { it.id }.toSet()
                prefs.edit().putStringSet(hiddenKey(id), hidden).apply()
                storeFor(selfKey(id)).replaceAll(all.filterNot { it.id in hidden }, emptyList())
                if (force) message = "أخطاء ${st.name} اتحدّثت"
            } catch (e: Exception) {
                if (force) message = "التحديث منفعش، اتأكد من النت"
            }
        }
    }

    fun sendNow() {
        if (!sync.ready) { message = "الإرسال مش متاح في النسخة دي"; return }
        if (!sync.signedIn) { message = "ادخل بحساب جوجل الأول"; return }
        endSession()
        val n = flushPending()
        startSession()
        message = if (n > 0) "اتبعت للطالب" else "مفيش تعديلات جديدة تتبعت"
    }

    private fun applyRemote(linkId: String, r: Sync.Remote) {
        storeFor(teacherKey(linkId)).replaceAll(
            MistakeStore.decodeMistakes(r.mistakes, r.teacherName),
            MistakeStore.decodeSessions(r.sessions),
        )
    }

    private var lastRefresh = 0L

    /** الطالب: جلب حالة طلباته وما أرسله المشايخ (استعلام واحد) */
    fun refreshTeachers(force: Boolean, minGapMs: Long = 5 * 60_000) {
        // من لا يحفظ عند شيخ لا يحتاج الاستعلام أصلًا (توفيرًا للقراءات)
        if (!profiles.value.student || !sync.signedIn || refreshing) return
        val now = System.currentTimeMillis()
        if (!force && now - lastRefresh < minGapMs) return
        lastRefresh = now
        viewModelScope.launch {
            refreshing = true
            try {
                val mine = sync.fetchMine()
                val mineIds = mine.map { it.id }.toSet()
                // ما ألغاه الشيخ (حُذف من الخادم) يُزال هنا أيضًا
                for (t in profiles.value.teachers.filter { it.status != "pending" && it.linkId !in mineIds }) unlinkLocal(t.linkId)
                var updated = 0
                var accepted = 0
                var newlyAccepted = false
                var opsApplied = false
                for (r in mine) {
                    val known = profiles.value.teachers.find { it.linkId == r.id }
                    if (r.status == "accepted") {
                        accepted++
                        if (known == null || known.status != "accepted" || r.updatedAt > known.updatedAt) { applyRemote(r.id, r); updated++ }
                        if (r.selfOps.isNotEmpty()) {
                            // الشيخ حذف أو صحّح أخطاء سجّلتها لنفسي: تُطبَّق هنا ثم تُحدَّث نسخته
                            val own = storeFor(SELF)
                            // ما لم يصل هذا الجهازَ بعد يبقى طلبه حتى يطبّقه
                            val done = r.selfOps.filter { cloud.knows(it.substringBefore('|')) }
                            for (op in done) {
                                val id = op.substringBefore('|'); val at = op.substringAfter('|', "0").toLongOrNull() ?: 0L
                                if (at == 0L) own.remove(id) else own.resolve(id, at)
                            }
                            sync.clearSelfOps(r.id, done)
                            prefs.edit().putBoolean("selfDirty", true).apply()
                            opsApplied = true
                        }
                        if (known?.status != "accepted") { prefs.edit().putBoolean("selfDirty", true).apply(); newlyAccepted = true }
                    }
                    val link = TeacherLink(r.id, r.teacherName, if (r.status == "accepted") r.updatedAt else (known?.updatedAt ?: 0L), r.teacherEmail, r.status)
                    profiles.update { st -> st.copy(teachers = st.teachers.filterNot { it.linkId == r.id } + link) }
                }
                if (newlyAccepted || opsApplied) flushPending()
                if (opsApplied) message = "الشيخ عدّل على أخطائك اللي مسجّلها لنفسك"
                if (force || updated > 0) message = when {
                    updated > 0 -> "فيه جديد وصل من الشيخ"
                    else -> "مفيش جديد من الشيخ"
                }
            } catch (e: Exception) {
                if (force) message = "التحديث منفعش، اتأكد من النت"
            } finally {
                refreshing = false
            }
        }
    }

    /** الطالب: طلب الانضمام لشيخ بإيميله */
    fun addTeacher(rawEmail: String): Boolean {
        val e = rawEmail.trim().lowercase()
        if (!Regex("^[^@\\s/]+@[^@\\s/]+\\.[^@\\s/]+$").matches(e)) {
            message = "اكتب إيميل جوجل صح للشيخ"; return false
        }
        if (!sync.signedIn) { message = "ادخل بحساب جوجل الأول"; return false }
        if (e == sync.email) { message = "ده إيميلك انت، اكتب إيميل الشيخ"; return false }
        if (profiles.value.teachers.any { it.teacherEmail == e }) { message = "انت بعت طلب للشيخ ده قبل كده"; return false }
        val id = sync.requestTeacher(myLabel(), e) { err ->
            message = "الطلب متبعتش: ${err.message?.take(80).orEmpty()}"
        } ?: return false
        profiles.update { it.copy(teachers = it.teachers + TeacherLink(id, "", 0, e, "pending")) }
        message = "الطلب راح للشيخ، ومستنيين يقبله"
        return true
    }

    /** الطالب: إعادة الطلب بعد رفضه */
    fun reRequestTeacher(linkId: String) {
        val t = profiles.value.teachers.firstOrNull { it.linkId == linkId } ?: return
        viewModelScope.launch {
            try {
                sync.reRequest(myLabel(), t.teacherEmail)
                profiles.update { st -> st.copy(teachers = st.teachers.map { if (it.linkId == linkId) it.copy(status = "pending") else it }) }
                message = "الطلب اتبعت للشيخ تاني، ومستنيين يقبله"
            } catch (e: Exception) {
                message = "الطلب متبعتش تاني: ${e.message?.take(80).orEmpty()}"
            }
        }
    }

    /** الطالب: إلغاء طلب أو فصل شيخ (يُحذف من الخادم أيضًا) */
    fun unlinkTeacher(linkId: String) {
        if (sync.signedIn) viewModelScope.launch { runCatching { sync.deleteLink(linkId) } }
        unlinkLocal(linkId)
    }

    private fun unlinkLocal(linkId: String) {
        storeFor(teacherKey(linkId)).deleteFile()
        stores.remove(teacherKey(linkId))
        profiles.update { st -> st.copy(teachers = st.teachers.filterNot { it.linkId == linkId }) }
    }

    // ---------- المصحف ----------
    private fun initMushaf() {
        val missing = repo.missingPages().size
        downloadedPages = QuranRepository.PAGE_COUNT - missing
        if (!prefs.contains("mushafGate")) prefs.edit().putBoolean("mushafGate", downloadedPages == 0).apply()
        needMushaf = missing > 0 && prefs.getBoolean("mushafGate", false)
        if (!prefs.contains("styleAsked")) prefs.edit().putBoolean("styleAsked", !needMushaf).apply()
        askStyle = !prefs.getBoolean("styleAsked", true)
    }

    /** ينزّل الناقص بس */
    fun downloadMushaf() {
        if (downloading || downloadedPages >= QuranRepository.PAGE_COUNT) return
        downloading = true
        downloadJob = viewModelScope.launch {
            try {
                val missing = withContext(Dispatchers.IO) { repo.missingPages() }
                downloadedPages = QuranRepository.PAGE_COUNT - missing.size
                if (missing.isNotEmpty() && repo.freeBytes() < bytesNeeded(missing.size)) {
                    downloadProblem = "المساحة مش كفاية. فضّي حوالي ${MUSHAF_MB.toArabicDigits()} ميجا."
                    return@launch
                }
                downloadProblem = ""
                repo.fetchBasics()
                loadMeta()
                var failed = 0
                for (chunk in missing.chunked(6)) {
                    val ok = chunk.map { p -> async { repo.fetch(p) } }.awaitAll().count { it }
                    downloadedPages += ok
                    failed += chunk.size - ok
                    // من غير نت كل المجموعة بتفشل، فنقف بدل ما نلف على الباقي
                    if (ok == 0) break
                }
                if (failed > 0) downloadProblem = "مفيش نت دلوقتي. هنكمّل من مكاننا أول ما يرجع."
                if (downloadedPages >= QuranRepository.PAGE_COUNT) {
                    needMushaf = false
                    prefs.edit().putBoolean("mushafGate", false).apply()
                }
            } finally {
                downloading = false
            }
        }
    }

    fun exportIntent(): Intent? {
        val store = storeFor(currentKey())
        if (store.items.value.isEmpty()) {
            message = "لسه مفيش أخطاء متسجّلة"; return null
        }
        val ctx = getApplication<Application>()
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val f = File(dir, "tathbeet_$stamp.json")
        f.writeText(store.exportJson())
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "ابعت ملف الأخطاء").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!
                        .bufferedReader().use { it.readText() }
                }
                val n = storeFor(currentKey()).importJson(text)
                if (n > 0) markDirty(currentKey())
                message = if (n == 0) "الأخطاء دي موجودة أصلًا" else "الأخطاء اللي اتضافت: ${n.toArabicDigits()}"
            } catch (e: Exception) {
                message = "الملف ده مش ملف أخطاء"
            }
        }
    }
}
