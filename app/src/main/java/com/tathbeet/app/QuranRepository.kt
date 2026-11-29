package com.tathbeet.app

import android.content.Context
import android.graphics.Typeface
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * يجلب المصحف من Quran.com بترتيب مصحف المدينة (طبعة QCF V2: 604 صفحات، 15 سطرًا)،
 * مع خط خاص بكل صفحة من مجمّع الملك فهد، فتظهر الصفحة بشكلها المطبوع تمامًا.
 * كل ما يُنزَّل يُحفظ على الجهاز، فلا يحتاج إلى الإنترنت بعد أول مرة.
 */
class QuranRepository(context: Context) {
    private val root = File(context.filesDir, "mushaf_v2").apply { mkdirs() }
    private val fontsDir = File(root, "fonts").apply { mkdirs() }
    private val pages = ConcurrentHashMap<Int, PageData>()
    private val typefaces = LruCache<Int, Typeface>(24)

    init {
        // حذف بيانات الإصدار الأول (نص وخط مختلفان)
        File(context.filesDir, "quran").deleteRecursively()
    }

    suspend fun page(p: Int): PageData = withContext(Dispatchers.IO) {
        pages[p] ?: run {
            val f = File(root, "page_$p.json")
            val cached = if (f.exists() && f.length() > 0) runCatching { parsePage(p, f.readText()) }.getOrNull() else null
            val data = cached ?: run {
                val json = String(httpBytes(pageUrl(p)), Charsets.UTF_8)
                parsePage(p, json).also { writeAtomic(f, json.toByteArray()) }
            }
            pages[p] = data
            data
        }
    }

    /** خط الصفحة؛ يرجع null إن تعذّر تنزيله فيُعرض النص العثماني العادي بدلًا منه. */
    suspend fun pageTypeface(p: Int): Typeface? = withContext(Dispatchers.IO) {
        typefaces.get(p) ?: run {
            val f = downloadOnce(File(fontsDir, "p$p.ttf"), PAGE_FONT_URLS.map { it.replace("{P}", p.toString()) })
            f?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }?.also { typefaces.put(p, it) }
        }
    }

    /** خط حفص العثماني (Unicode) لأسماء السور والبسملة والقوائم. */
    suspend fun hafsFont(): File? = withContext(Dispatchers.IO) {
        downloadOnce(File(fontsDir, "UthmanicHafs.ttf"), HAFS_FONT_URLS)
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

    private fun downloadOnce(target: File, urls: List<String>): File? {
        if (target.exists() && target.length() > 1_000) return target
        for (url in urls) {
            try {
                val bytes = httpBytes(url)
                if (bytes.size > 1_000) {
                    writeAtomic(target, bytes); return target
                }
            } catch (_: Exception) {
            }
        }
        return null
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
                val glyph = if (w.isNull("code_v2")) "" else w.getString("code_v2")
                val text = when {
                    !w.isNull("text_qpc_hafs") -> w.getString("text_qpc_hafs")
                    !w.isNull("text_uthmani") -> w.getString("text_uthmani")
                    else -> w.optString("text", "")
                }
                words += Word("$s:$a:$pos", s, a, pos, glyph, text, w.optInt("line_number", 0), type == "end")
            }
        }
        require(words.isNotEmpty()) { "empty page" }
        return PageData(page, words)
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
            "$API/verses/by_page/$p?words=true&per_page=50&mushaf=1" +
                "&word_fields=code_v2,text_qpc_hafs,line_number,page_number&fields=text_qpc_hafs"

        private val PAGE_FONT_URLS = listOf(
            "https://verses.quran.foundation/fonts/quran/hafs/v2/ttf/p{P}.ttf",
            "https://static-cdn.tarteel.ai/qul/fonts/quran_fonts/v2/ttf/p{P}.ttf",
            "https://static.qurancdn.com/fonts/quran/hafs/v2/ttf/p{P}.ttf",
        )
        private val HAFS_FONT_URLS = listOf(
            "https://verses.quran.foundation/fonts/quran/hafs/uthmanic_hafs/UthmanicHafs1Ver18.ttf",
            "https://static.qurancdn.com/fonts/quran/hafs/uthmanic_hafs/UthmanicHafs1Ver18.ttf",
        )
    }
}
