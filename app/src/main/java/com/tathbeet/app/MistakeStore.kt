package com.tathbeet.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تخزين الأخطاء + التصدير والاستيراد.
 * صيغة الملف:
 * { "format": "tathbeet-mistakes", "version": 1, "exportedAt": 0,
 *   "mistakes": [ { "id", "word": "6:2:11", "text", "page", "type": "FORGOT_WORD", "note", "at" } ] }
 * الاستيراد يدمج الأخطاء ولا يكرّر خطأً موجودًا.
 */
class MistakeStore(context: Context) {
    private val file = File(context.filesDir, "mistakes.json")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Mistake>> = _items

    fun add(m: Mistake) = update { it + m }
    fun remove(id: String) = update { list -> list.filterNot { it.id == id } }
    fun removeGroup(group: String) = update { list -> list.filterNot { it.group == group } }
    fun addAll(ms: List<Mistake>) = update { it + ms }
    fun clear() = update { emptyList() }

    fun exportJson(): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", 1)
        put("exportedAt", System.currentTimeMillis())
        put("mistakes", JSONArray().apply { _items.value.forEach { put(toJson(it)) } })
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
        val n = f(_items.value)
        _items.value = n
        val arr = JSONArray().apply { n.forEach { put(toJson(it)) } }
        file.writeText(arr.toString())
    }

    private fun load(): List<Mistake> = runCatching {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun toJson(m: Mistake) = JSONObject().apply {
        put("id", m.id); put("word", m.wordKey); put("text", m.wordText); put("page", m.page)
        put("type", m.type.name); put("note", m.note); put("at", m.createdAt)
        if (m.group.isNotEmpty()) put("group", m.group)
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
        )
    }.getOrNull()

    companion object {
        const val FORMAT = "tathbeet-mistakes"
    }
}
