package com.tathbeet.app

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

    // ---------- الملفات: مصحفي، وكل طالب، وما ورد من كل شيخ ----------
    private val stores = HashMap<String, MistakeStore>()

    private fun storeFor(key: String): MistakeStore = stores.getOrPut(key) {
        MistakeStore(getApplication(), if (key == SELF) "mistakes.json" else "mistakes_$key.json")
    }
    private fun studentKey(id: String) = "s_$id"
    private fun teacherKey(code: String) = "t_$code"
    private fun currentKey(): String = profiles.value.current.let { if (it == SELF) SELF else studentKey(it) }

    /** الملفات المعروضة الآن: مصحفي = أخطائي + ما ورد من مشايخي، أو ملف الطالب المختار */
    private val viewKeys = profiles.state.map { st ->
        if (st.current == SELF) listOf(SELF) + st.teachers.map { teacherKey(it.code) } else listOf(studentKey(st.current))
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
        startSession()
        refreshTeachers(force = false)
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
    fun chooseRole() = profiles.update { it.copy(roleChosen = true) }

    fun switchProfile(id: String) {
        if (id == profiles.value.current) return
        endSession()
        flushPending()
        profiles.update { it.copy(current = id) }
        startSession()
    }

    fun addStudent(name: String, myName: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        if (myName.isNotBlank()) profiles.update { it.copy(myName = myName.trim()) }
        val id = newId()
        profiles.update { it.copy(students = it.students + StudentProfile(id, clean)) }
        switchProfile(id)
        createCode(id)
    }

    fun createCode(studentId: String) {
        val st = profiles.value.students.find { it.id == studentId } ?: return
        if (st.code.isNotEmpty()) return
        if (!sync.ready) {
            message = "سيظهر كود الربط بعد تفعيل المزامنة في إصدار قادم"
            return
        }
        viewModelScope.launch {
            runCatching { sync.createLink(profiles.value.myName, st.name) }
                .onSuccess { code ->
                    profiles.updateStudent(studentId) { it.copy(code = code, dirty = true) }
                    message = "كود الربط للطالب ${st.name}: ${LinkCode.display(code)}"
                }
                .onFailure { message = "تعذّر إنشاء كود الربط الآن، تحقّق من الاتصال وأعد المحاولة" }
        }
    }

    fun renameStudent(id: String, name: String) {
        if (name.isBlank()) return
        profiles.updateStudent(id) { it.copy(name = name.trim(), dirty = true) }
    }

    fun deleteStudent(id: String) {
        if (profiles.value.current == id) switchProfile(SELF)
        storeFor(studentKey(id)).deleteFile()
        stores.remove(studentKey(id))
        profiles.update { st -> st.copy(students = st.students.filterNot { it.id == id }) }
    }

    fun shareCodeIntent(st: StudentProfile): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                "كود الربط في تطبيق «تثبيت الحفظ»: ${LinkCode.display(st.code)}\n" +
                    "من القائمة اختر «الحسابات والربط» ثم «الربط بشيخ» واكتب الكود.\n" +
                    "تنزيل التطبيق: https://github.com/YahiaMohamad/tathbeet/releases/latest",
            )
        },
        "إرسال كود الربط",
    )

    // ---------- المزامنة ----------
    /** الشيخ: إرسال كل ملف طالب فيه تعديلات لم تُرسَل (كتابة واحدة لكل ملف) */
    fun flushPending(): Int {
        if (!sync.ready) return 0
        var sent = 0
        for (st in profiles.value.students.filter { it.dirty && it.code.isNotEmpty() }) {
            val store = storeFor(studentKey(st.id))
            val ms = store.items.value
            val parts = sync.push(
                st.code, profiles.value.myName, st.name,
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
        val st = profiles.value.currentStudent
        if (st != null && st.code.isEmpty()) { createCode(st.id); return }
        endSession()
        val n = flushPending()
        startSession()
        message = if (n > 0) "تم الإرسال، ويصل للطالب فور اتصال الجهاز بالإنترنت" else "لا توجد تعديلات جديدة للإرسال"
    }

    /** الطالب: الربط بشيخ عن طريق الكود */
    fun joinTeacher(input: String, onDone: () -> Unit) {
        val code = LinkCode.normalize(input)
        if (code.length != LinkCode.LENGTH) { message = "الكود ستة حروف، تحقّق منه"; return }
        if (!sync.ready) { message = "المزامنة غير مفعّلة بعد في هذا الإصدار"; return }
        if (profiles.value.teachers.any { it.code == code }) { message = "أنت مرتبط بهذا الشيخ بالفعل"; onDone(); return }
        viewModelScope.launch {
            try {
                val r = sync.join(code)
                applyRemote(code, r)
                profiles.update { it.copy(teachers = it.teachers + TeacherLink(code, r.teacherName, r.updatedAt), current = SELF) }
                message = "تم الربط مع الشيخ ${r.teacherName}"
                onDone()
            } catch (e: Sync.LinkError) {
                message = when (e.reason) {
                    Sync.LinkError.Reason.NOT_FOUND -> "لا يوجد كود بهذه الحروف"
                    Sync.LinkError.Reason.TAKEN -> "هذا الكود مستخدم على جهاز آخر"
                }
            } catch (e: Exception) {
                message = "تعذّر الربط، تحقّق من الاتصال بالإنترنت"
            }
        }
    }

    private fun applyRemote(code: String, r: Sync.Remote) {
        storeFor(teacherKey(code)).replaceAll(
            MistakeStore.decodeMistakes(r.mistakes, r.teacherName),
            MistakeStore.decodeSessions(r.sessions),
        )
    }

    private var lastRefresh = 0L

    /** الطالب: جلب ما أرسله المشايخ (قراءة واحدة لكل شيخ) */
    fun refreshTeachers(force: Boolean) {
        val teachers = profiles.value.teachers
        if (!sync.ready || teachers.isEmpty() || refreshing) return
        val now = System.currentTimeMillis()
        if (!force && now - lastRefresh < 2 * 60_000) return
        lastRefresh = now
        viewModelScope.launch {
            refreshing = true
            var updated = 0
            var failed = false
            for (t in teachers) {
                try {
                    val r = sync.fetch(t.code) ?: continue
                    if (r.updatedAt > t.updatedAt) {
                        applyRemote(t.code, r)
                        profiles.update { st ->
                            st.copy(teachers = st.teachers.map {
                                if (it.code == t.code) it.copy(teacherName = r.teacherName, updatedAt = r.updatedAt) else it
                            })
                        }
                        updated++
                    }
                } catch (e: Exception) {
                    failed = true
                }
            }
            refreshing = false
            if (force) message = when {
                failed -> "تعذّر التحديث، تحقّق من الاتصال بالإنترنت"
                updated > 0 -> "وصلت تحديثات من الشيخ"
                else -> "لا جديد من الشيخ"
            } else if (updated > 0) message = "وصلت تحديثات من الشيخ"
        }
    }

    fun unlinkTeacher(code: String) {
        storeFor(teacherKey(code)).deleteFile()
        stores.remove(teacherKey(code))
        profiles.update { st -> st.copy(teachers = st.teachers.filterNot { it.code == code }) }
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
