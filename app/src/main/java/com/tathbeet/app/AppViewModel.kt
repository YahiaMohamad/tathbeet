package com.tathbeet.app

import android.util.Log
import android.app.Application
import android.content.Intent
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

    var chapters by mutableStateOf<List<Chapter>>(emptyList()); private set
    var hafsFamily by mutableStateOf<FontFamily?>(null); private set
    var message by mutableStateOf<String?>(null)
    var downloadProgress by mutableStateOf<Int?>(null); private set
    var currentPage by mutableIntStateOf(prefs.getInt("page", 1)); private set
    var refreshing by mutableStateOf(false); private set
    /** إيميل الحساب المسجَّل دخوله (فارغ = غير مسجَّل) */
    var accountEmail by mutableStateOf(sync.email); private set
    /** دعوات من مشايخ بانتظار القبول */
    var invites by mutableStateOf<List<Sync.Remote>>(emptyList()); private set

    // ---------- الملفات: مصحفي، وكل طالب، وما ورد من كل شيخ ----------
    private val stores = HashMap<String, MistakeStore>()

    private fun storeFor(key: String): MistakeStore = stores.getOrPut(key) {
        MistakeStore(getApplication(), if (key == SELF) "mistakes.json" else "mistakes_${key.replace(Regex("[^A-Za-z0-9._-]"), "_")}.json")
    }
    private fun studentKey(id: String) = "s_$id"
    private fun teacherKey(linkId: String) = "t_$linkId"
    private fun currentKey(): String = profiles.value.current.let { if (it == SELF) SELF else studentKey(it) }

    /** الملفات المعروضة الآن: مصحفي = أخطائي + ما ورد من مشايخي، أو ملف الطالب المختار */
    private val viewKeys = profiles.state.map { st ->
        if (st.current == SELF) listOf(SELF) + st.teachers.map { teacherKey(it.linkId) } else listOf(studentKey(st.current))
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

    init {
        loadMeta()
        // لا ملف لطالب لم يقبل بعد (قد يكون محفوظًا من إصدار سابق)
        profiles.value.let { st ->
            if (st.current != SELF && st.students.firstOrNull { it.id == st.current }?.status != "accepted") {
                profiles.update { it.copy(current = SELF) }
            }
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
        accountEmail = sync.email
        startSession()
        ensureInvites()
        refreshTeachers(force = false)
        refreshStatuses(force = false)
    }

    /** التطبيق خرج من الشاشة: إنهاء الجلسة وإرسال ما لم يُرسَل */
    fun onBackground() {
        endSession()
        flushPending()
    }

    // ---------- تسجيل الأخطاء ----------
    private fun markDirty(key: String) {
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
        startSession()
        session?.let { it.added += entries.size }
        markDirty(currentKey())
    }

    private fun ownOnly(m: Mistake): Boolean {
        if (m.from.isNotEmpty()) {
            message = "هذا الخطأ مسجَّل من الشيخ ${m.from}، ويُعدَّل من جهازه"
            return false
        }
        return true
    }

    fun resolveMistake(m: Mistake) {
        if (!ownOnly(m)) return
        storeFor(currentKey()).resolve(m.id, System.currentTimeMillis())
        startSession(); session?.let { it.resolved++ }
        markDirty(currentKey())
    }

    fun resolveGroup(m: Mistake) {
        if (!ownOnly(m)) return
        val n = allMistakes.value.count { it.group == m.group && it.resolvedAt == 0L }
        storeFor(currentKey()).resolveGroup(m.group, System.currentTimeMillis())
        startSession(); session?.let { it.resolved += n }
        markDirty(currentKey())
    }

    fun deleteMistake(m: Mistake) {
        if (!ownOnly(m)) return
        storeFor(currentKey()).remove(m.id); markDirty(currentKey())
    }

    fun deleteGroup(m: Mistake) {
        if (!ownOnly(m)) return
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
    }

    fun setRole(student: Boolean, teacher: Boolean) = chooseRole(student, teacher)

    fun switchProfile(id: String) {
        if (id == profiles.value.current) return
        endSession()
        flushPending()
        profiles.update { it.copy(current = id) }
        startSession()
    }

    /** اسم الشيخ كما يظهر للطالب: اسم حساب جوجل */
    private fun myLabel(): String = profiles.value.myName.ifBlank { sync.displayName }

    fun addStudent(name: String, email: String): Boolean {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanName.isEmpty()) return false
        if (!Regex("^[^@\\s/]+@[^@\\s/]+\\.[^@\\s/]+$").matches(cleanEmail)) {
            message = "اكتب إيميل جوجل صحيحًا للطالب"; return false
        }
        if (profiles.value.students.any { it.email == cleanEmail }) {
            message = "هذا الطالب مضاف بالفعل"; return false
        }
        if (cleanEmail == sync.email) {
            message = "هذا إيميلك أنت، اكتب إيميل الطالب"; return false
        }
        val id = newId()
        // لا يُنشأ ملف للطالب قبل موافقته: تُحفظ دعوة فقط، ويظهر في «طلابي» بعد القبول
        profiles.update { it.copy(students = it.students + StudentProfile(id, cleanName, cleanEmail)) }
        ensureInvites()
        message = "أُرسلت الدعوة إلى $cleanName، وسيظهر في «طلابي» بعد موافقته"
        return true
    }

    /** ينشئ دعوات الطلاب الذين لم تُنشأ لهم بعد (يلزم تسجيل الدخول) */
    fun ensureInvites() {
        if (!sync.signedIn) return
        for (st in profiles.value.students.filter { it.linkId.isEmpty() && it.email.isNotEmpty() }) {
            val id = sync.createInvite(myLabel(), st.name, st.email) { e ->
                // الرفض غالبًا لأن الدعوة موجودة من قبل لنفس الإيميل
                message = "تعذّر إرسال الدعوة إلى ${st.name}: ${e.message?.take(80).orEmpty()}"
            } ?: continue
            profiles.updateStudent(st.id) { it.copy(linkId = id, dirty = true) }
        }
    }

    fun renameStudent(id: String, name: String) {
        if (name.isBlank()) return
        profiles.updateStudent(id) { it.copy(name = name.trim(), dirty = true) }
    }

    fun deleteStudent(id: String) {
        val s = profiles.value.students.firstOrNull { it.id == id }
        // دعوة لم تُقبل: تُلغى من الخادم أيضًا حتى لا تصل الطالب
        if (s != null && s.status != "accepted" && s.linkId.isNotEmpty() && sync.signedIn) {
            viewModelScope.launch { runCatching { sync.cancelInvite(s.linkId) } }
        }
        if (profiles.value.current == id) switchProfile(SELF)
        storeFor(studentKey(id)).deleteFile()
        stores.remove(studentKey(id))
        profiles.update { st -> st.copy(students = st.students.filterNot { it.id == id }) }
    }

    /** رسالة دعوة يرسلها الشيخ لطالبه (واتساب مثلًا) */
    fun inviteIntent(st: StudentProfile): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                "أضفتك طالبًا في تطبيق «تثبيت الحفظ».\n" +
                    "نزّل التطبيق وادخل بحساب جوجل ${st.email} وسيصلك طلب الربط.\n" +
                    "https://github.com/YahiaMohamad/tathbeet/releases/latest",
            )
        },
        "إرسال الدعوة",
    )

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
            if (err != null) { signInError = err; message = err; return@launch }
            message = "تم تسجيل الدخول: ${sync.email}"
            ensureInvites()
            flushPending()
            refreshTeachers(force = true)
        }
    }

    fun signOut(activity: android.content.Context) {
        viewModelScope.launch {
            endSession(); flushPending()
            sync.signOut(activity)
            accountEmail = ""
            invites = emptyList()
            message = "تم تسجيل الخروج"
        }
    }

    // ---------- المزامنة ----------
    /** الشيخ: إرسال كل ملف طالب فيه تعديلات لم تُرسَل (كتابة واحدة لكل ملف) */
    fun flushPending(): Int {
        if (!sync.signedIn) return 0
        ensureInvites()
        var sent = 0
        // لا يُرسَل ملف إلا لطالب قبِل الدعوة
        for (st in profiles.value.students.filter { it.dirty && it.linkId.isNotEmpty() && it.status == "accepted" }) {
            val store = storeFor(studentKey(st.id))
            val ms = store.items.value
            val parts = sync.push(
                st.linkId, myLabel(), st.name,
                MistakeStore.encodeMistakes(ms), MistakeStore.encodeSessions(store.sessions.value),
                ms.count { it.resolvedAt == 0L }, st.parts,
            ) ?: continue
            profiles.updateStudent(st.id) { it.copy(dirty = false, lastSentAt = System.currentTimeMillis(), parts = parts) }
            sent++
        }
        return sent
    }

    fun sendNow() {
        if (!sync.ready) { message = "المزامنة غير مفعّلة بعد في هذا الإصدار"; return }
        if (!sync.signedIn) { message = "سجّل الدخول بحساب جوجل أولًا من «الحسابات والربط»"; return }
        endSession()
        val n = flushPending()
        startSession()
        message = if (n > 0) "تم الإرسال، ويصل للطالب فور اتصال الجهاز بالإنترنت" else "لا توجد تعديلات جديدة للإرسال"
        refreshStatuses()
    }

    private var statusBusy = false
    private var lastStatusCheck = 0L

    /**
     * الشيخ: يسأل الخادم عن حالة دعوات من لم يقبل بعد (لا قراءات إن قبِل الجميع).
     * إن قبِل طالب جديد أُرسل إليه ما تراكم عنده.
     */
    fun refreshStatuses(force: Boolean = true) {
        val waiting = profiles.value.students.filter { it.linkId.isNotEmpty() && it.status != "accepted" }
        if (waiting.isEmpty() || !sync.signedIn || statusBusy) return
        val now = System.currentTimeMillis()
        if (!force && now - lastStatusCheck < 30_000) return
        lastStatusCheck = now
        viewModelScope.launch {
            statusBusy = true
            try {
                val map = sync.fetchStatuses()
                var accepted = false
                for (s in waiting) {
                    val v = map[s.linkId] ?: continue
                    if (v != s.status) {
                        profiles.updateStudent(s.id) { it.copy(status = v) }
                        if (v == "accepted") accepted = true
                    }
                }
                if (accepted) flushPending()
            } catch (e: Exception) {
                Log.e("Tathbeet", "status refresh failed", e)
            } finally { statusBusy = false }
        }
    }

    /** الشيخ: إعادة دعوة طالب رفض أو لم تصله الدعوة */
    fun reinviteStudent(id: String) {
        val s = profiles.value.students.firstOrNull { it.id == id } ?: return
        if (!sync.signedIn) { message = "سجّل الدخول بحساب جوجل أولًا"; return }
        viewModelScope.launch {
            try {
                sync.reinvite(myLabel(), s.name, s.email)
                profiles.updateStudent(id) { it.copy(status = "pending") }
                message = "أُعيدت الدعوة إلى ${s.name}، وبانتظار موافقته"
            } catch (e: Exception) {
                message = "تعذّرت إعادة الدعوة: ${e.message?.take(80).orEmpty()}"
            }
        }
    }

    private fun applyRemote(linkId: String, r: Sync.Remote) {
        storeFor(teacherKey(linkId)).replaceAll(
            MistakeStore.decodeMistakes(r.mistakes, r.teacherName),
            MistakeStore.decodeSessions(r.sessions),
        )
    }

    private var lastRefresh = 0L

    /** الطالب: جلب الدعوات وما أرسله المشايخ (استعلام واحد) */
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
                invites = mine.filter { it.status == "pending" }
                var updated = 0
                for (r in mine.filter { it.status == "accepted" }) {
                    val known = profiles.value.teachers.find { it.linkId == r.id }
                    if (known == null || r.updatedAt > known.updatedAt) {
                        applyRemote(r.id, r)
                        profiles.update { st ->
                            val t = TeacherLink(r.id, r.teacherName, r.updatedAt)
                            st.copy(teachers = st.teachers.filterNot { it.linkId == r.id } + t)
                        }
                        updated++
                    }
                }
                if (force) message = when {
                    updated > 0 -> "وصلت تحديثات من الشيخ"
                    invites.isNotEmpty() -> "لديك دعوة من شيخ بانتظار القبول"
                    else -> "لا جديد من الشيخ"
                } else if (updated > 0) message = "وصلت تحديثات من الشيخ"
            } catch (e: Exception) {
                if (force) message = "تعذّر التحديث، تحقّق من الاتصال بالإنترنت"
            } finally {
                refreshing = false
            }
        }
    }

    fun respondToInvite(r: Sync.Remote, accept: Boolean) {
        viewModelScope.launch {
            try {
                sync.respond(r.id, accept)
                invites = invites.filterNot { it.id == r.id }
                message = if (accept) "تم الربط مع الشيخ ${r.teacherName}" else "تم رفض الدعوة"
                if (accept) refreshTeachers(force = true)
            } catch (e: Exception) {
                message = "تعذّر الرد على الدعوة، تحقّق من الاتصال بالإنترنت"
            }
        }
    }

    fun unlinkTeacher(linkId: String) {
        storeFor(teacherKey(linkId)).deleteFile()
        stores.remove(teacherKey(linkId))
        profiles.update { st -> st.copy(teachers = st.teachers.filterNot { it.linkId == linkId }) }
    }

    // ---------- التنزيل والتصدير ----------
    fun downloadAll() {
        if (downloadProgress != null) return
        viewModelScope.launch {
            downloadProgress = 0
            var failed = 0
            var done = 0
            (1..QuranRepository.PAGE_COUNT).chunked(6).forEach { chunk ->
                val results = chunk.map { p -> async { runCatching { repo.page(p) }.isSuccess && repo.pageTypeface(p) != null } }.awaitAll()
                failed += results.count { !it }
                done += chunk.size
                downloadProgress = done
            }
            downloadProgress = null
            message = if (failed == 0) "تم تنزيل المصحف كاملًا، ويمكن استخدامه الآن دون اتصال"
            else "تعذّر تنزيل $failed صفحة، أعد المحاولة"
        }
    }

    fun exportIntent(): Intent? {
        val store = storeFor(currentKey())
        if (store.items.value.isEmpty()) {
            message = "لا توجد أخطاء مسجّلة بعد"; return null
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
        return Intent.createChooser(send, "إرسال ملف الأخطاء").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
                message = if (n == 0) "هذه الأخطاء موجودة مسبقًا" else "تم استيراد الأخطاء: ${n.toArabicDigits()}"
            } catch (e: Exception) {
                message = "هذا الملف ليس ملف أخطاء صالحًا"
            }
        }
    }
}
