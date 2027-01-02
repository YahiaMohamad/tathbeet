package com.tathbeet.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * أخطاء ملف واحد (المصحف الشخصي، أو طالب، أو ما ورد من شيخ) وجلسات التسميع الخاصة به.
 * ملف التصدير:
 * { "format": "tathbeet-mistakes", "version": 1, "exportedAt": 0,
 *   "mistakes": [ { "id", "word": "6:2:11", "text", "page", "type": "FORGOT_WORD", "note", "at", "group", "resolved" } ] }
 * الاستيراد يدمج الأخطاء ولا يكرّر خطأً موجودًا.
 */
class MistakeStore(context: Context, fileName: String) {
    private val file = File(context.filesDir, fileName)
    private val _items = MutableStateFlow<List<Mistake>>(emptyList())
    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    val items: StateFlow<List<Mistake>> = _items
    val sessions: StateFlow<List<Session>> = _sessions

    /** الملف ضاع ومفيش نسخة: لا يُفهم خلو القائمة على أنه مسح */
    var loadFailed = false; private set

    init { load() }

    fun addAll(ms: List<Mistake>) = update { it + ms }
    fun remove(id: String) = update { list -> list.filterNot { it.id == id } }
    fun removeGroup(group: String) = update { list -> list.filterNot { it.group == group } }
    fun resolve(id: String, at: Long) = update { list -> list.map { if (it.id == id) it.copy(resolvedAt = at) else it } }
    fun resolveGroup(group: String, at: Long) = update { list -> list.map { if (it.group == group && it.resolvedAt == 0L) it.copy(resolvedAt = at) else it } }
    fun clear() { _sessions.value = emptyList(); update { emptyList() } }
    fun addSession(s: Session) { _sessions.value = _sessions.value + s; save() }

    /** يستبدل كل المحتوى (لما يرد من الشيخ) */
    fun replaceAll(ms: List<Mistake>, ss: List<Session>) {
        _items.value = ms; _sessions.value = ss; save()
    }

    fun deleteFile() = SafeFile.delete(file)

    /** الملف اترجّع من نسخة أقدم أو ضاع، ولسه محدش تعامل مع ده */
    val wasRecovered get() = SafeFile.recovered(file).exists()
    fun recoveryHandled() { SafeFile.recovered(file).delete() }

    fun exportJson(): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", 1)
        put("exportedAt", System.currentTimeMillis())
        put("mistakes", JSONArray().apply { _items.value.filter { it.from.isEmpty() }.forEach { put(toJson(it)) } })
    }.toString(2)

    /** يُرجع عدد الأخطاء الجديدة المضافة */
    fun importJson(text: String): Int {
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "not a tathbeet file" }
        val arr = root.getJSONArray("mistakes")
        val ids = _items.value.map { it.id }.toHashSet()
        val incoming = (0 until arr.length())
            .mapNotNull { fromJson(arr.getJSONObject(it)) }
            .filter { ids.add(it.id) }
        if (incoming.isNotEmpty()) update { it + incoming }
        return incoming.size
    }

    private fun update(f: (List<Mistake>) -> List<Mistake>) {
        _items.value = f(_items.value)
        save()
    }

    private fun save() {
        val root = JSONObject()
        root.put("mistakes", JSONArray().apply { _items.value.forEach { put(toJson(it)) } })
        root.put("sessions", encodeSessions(_sessions.value))
        // المساحة خلصت مثلًا: القديم بيفضل سليم، وهنحاول مع التغيير الجاي
        runCatching { SafeFile.write(file, root.toString()) }
    }

    private fun load() {
        val (data, result) = SafeFile.read(file) { raw ->
            val text = raw.trim()
            if (text.startsWith("[")) {
                // صيغة الإصدارات الأولى: قائمة أخطاء فقط
                val arr = JSONArray(text)
                (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) } to emptyList<Session>()
            } else {
                val root = JSONObject(text)
                val arr = root.optJSONArray("mistakes") ?: JSONArray()
                (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) } to decodeSessions(root.optString("sessions", ""))
            }
        }
        data?.let { _items.value = it.first; _sessions.value = it.second }
        loadFailed = result == SafeFile.Result.LOST
    }

    private fun toJson(m: Mistake) = JSONObject().apply {
        put("id", m.id); put("word", m.wordKey); put("text", m.wordText); put("page", m.page)
        put("type", m.type.name); put("note", m.note); put("at", m.createdAt)
        if (m.group.isNotEmpty()) put("group", m.group)
        if (m.from.isNotEmpty()) put("from", m.from)
        if (m.resolvedAt != 0L) put("resolved", m.resolvedAt)
    }

    private fun fromJson(o: JSONObject): Mistake? = runCatching {
        Mistake(
            id = o.getString("id"),
            wordKey = o.getString("word"),
            wordText = o.optString("text", ""),
            page = o.optInt("page", 1),
            type = MistakeType.valueOf(o.getString("type")),
            note = o.optString("note", ""),
            createdAt = o.optLong("at", 0L),
            group = o.optString("group", ""),
            from = o.optString("from", ""),
            resolvedAt = o.optLong("resolved", 0L),
        )
    }.getOrNull()

    companion object {
        const val FORMAT = "tathbeet-mistakes"

        /**
         * صيغة مضغوطة للمزامنة: سطر لكل خطأ، والحقول مفصولة بـ Tab.
         * الإصدارات الأحدث تضيف أعمدة في آخر السطر فقط، والأقدم تتجاهل ما لا تعرفه،
         * وأي نوع خطأ لا تعرفه نسخة قديمة يُتجاهل بدل أن يوقف التطبيق.
         */
        fun encodeMistakes(ms: List<Mistake>): String = ms.joinToString("\n") { m ->
            listOf(m.id, m.wordKey, m.page.toString(), m.type.name, m.createdAt.toString(), m.group,
                m.resolvedAt.toString(), m.wordText, m.note).joinToString("\t") { esc(it) }
        }

        fun decodeMistakes(text: String, from: String): List<Mistake> = text.lineSequence().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val f = line.split('\t').map { unesc(it) }
            runCatching {
                Mistake(
                    id = f[0], wordKey = f[1], page = f[2].toInt(), type = MistakeType.valueOf(f[3]),
                    createdAt = f[4].toLong(), group = f.getOrElse(5) { "" },
                    resolvedAt = f.getOrElse(6) { "0" }.toLongOrNull() ?: 0L,
                    wordText = f.getOrElse(7) { "" }, note = f.getOrElse(8) { "" }, from = from,
                )
            }.getOrNull()
        }.toList()

        /** حفظ قائمة حساب جانبًا: الأخطاء ثم فاصل ثم الجلسات */
        fun encodeState(ms: List<Mistake>, ss: List<Session>): String = encodeMistakes(ms) + "\u000C" + encodeSessions(ss)
        fun decodeState(text: String): Pair<List<Mistake>, List<Session>> =
            decodeMistakes(text.substringBefore('\u000C'), "") to decodeSessions(text.substringAfter('\u000C', ""))

        fun encodeSessions(ss: List<Session>): String = ss.joinToString("\n") { s ->
            listOf(s.id, s.start.toString(), s.end.toString(), s.added.toString(), s.resolved.toString(),
                s.pages.joinToString(",")).joinToString("\t")
        }

        fun decodeSessions(text: String): List<Session> = text.lineSequence().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val f = line.split('\t')
            runCatching {
                Session(f[0], f[1].toLong(), f[2].toLong(),
                    f.getOrElse(5) { "" }.split(',').mapNotNull { it.toIntOrNull() },
                    f[3].toInt(), f[4].toInt())
            }.getOrNull()
        }.toList()

        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
        private fun unesc(s: String): String {
            if (!s.contains('\\')) return s
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) { 't' -> sb.append('\t'); 'n' -> sb.append('\n'); else -> sb.append(s[i + 1]) }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }
    }
}
