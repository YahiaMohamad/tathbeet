package com.tathbeet.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * بيجيب نص المصحف كلمة بكلمة (مش صور) من Quran.com API، بترتيب صفحات مصحف المدينة (604 صفحة، 15 سطر)،
 * وبيحفظ كل صفحة على الجهاز فبعد أول مرة يشتغل من غير نت.
 */
class QuranRepository(context: Context) {
    private val root = File(context.filesDir, "quran").apply { mkdirs() }
    private val memory = ConcurrentHashMap<Int, PageData>()

    suspend fun page(p: Int): PageData = withContext(Dispatchers.IO) {
        memory[p] ?: run {
            val f = File(root, "page_$p.json")
            val cached = if (f.exists() && f.length() > 0) runCatching { parsePage(p, f.readText()) }.getOrNull() else null
            val data = cached ?: run {
                val json = String(httpBytes(pageUrl(p)), Charsets.UTF_8)
                parsePage(p, json).also { writeAtomic(f, json.toByteArray()) }
            }
            memory[p] = data
            data
        }
    }

    suspend fun chapters(): List<Chapter> = withContext(Dispatchers.IO) {
        val f = File(root, "chapters.json")
        val json = if (f.exists() && f.length() > 0) f.readText()
        else String(httpBytes(CHAPTERS_URL), Charsets.UTF_8).also { writeAtomic(f, it.toByteArray()) }
        val arr = JSONObject(json).getJSONArray("chapters")
        (0 until arr.length()).map { i ->
            val c = arr.getJSONObject(i)
            Chapter(c.getInt("id"), c.getString("name_arabic"), c.getJSONArray("pages").getInt(0))
        }
    }

    /** خط "Amiri Quran" (مفتوح المصدر) للرسم العثماني. لو فشل التحميل بنستخدم خط الجهاز. */
    suspend fun fontFile(): File? = withContext(Dispatchers.IO) {
        val f = File(root, "AmiriQuran-Regular.ttf")
        if (f.exists() && f.length() > 10_000) return@withContext f
        for (url in FONT_URLS) {
            try {
                val bytes = httpBytes(url)
                if (bytes.size > 10_000) {
                    writeAtomic(f, bytes); return@withContext f
                }
            } catch (_: Exception) {
            }
        }
        null
    }

    private fun parsePage(page: Int, json: String): PageData {
        val verses = JSONObject(json).getJSONArray("verses")
        val words = ArrayList<Word>()
        for (i in 0 until verses.length()) {
            val v = verses.getJSONObject(i)
            val (s, a) = v.getString("verse_key").split(":").map { it.toInt() }
            val ws = v.getJSONArray("words")
            for (j in 0 until ws.length()) {
                val w = ws.getJSONObject(j)
                val type = w.optString("char_type_name")
                if (type != "word" && type != "end") continue
                val pos = w.getInt("position")
                val text = when {
                    !w.isNull("text_uthmani") -> w.getString("text_uthmani")
                    !w.isNull("text") -> w.getString("text")
                    else -> ""
                }
                words += Word("$s:$a:$pos", s, a, pos, text, w.optInt("line_number", 0), type == "end")
            }
        }
        require(words.isNotEmpty()) { "empty page" }
        // احتياطي: لو الـ API مرجعش أرقام السطور، نقسم يدوي
        val fixed = if (words.map { it.line }.distinct().size <= 1 && words.size > 20)
            words.mapIndexed { i, w -> w.copy(line = i / 9 + 1) } else words
        return PageData(page, fixed)
    }

    private fun httpBytes(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Tathbeet-Android")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun writeAtomic(f: File, bytes: ByteArray) {
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
    }

    companion object {
        const val PAGE_COUNT = 604
        private const val API = "https://api.quran.com/api/v4"
        private const val CHAPTERS_URL = "$API/chapters?language=ar"
        private fun pageUrl(p: Int) =
            "$API/verses/by_page/$p?words=true&per_page=50&fields=text_uthmani&word_fields=text_uthmani,line_number,page_number"

        private val FONT_URLS = listOf(
            "https://raw.githubusercontent.com/google/fonts/main/ofl/amiriquran/AmiriQuran-Regular.ttf",
            "https://github.com/google/fonts/raw/main/ofl/amiriquran/AmiriQuran-Regular.ttf",
        )
    }
}
