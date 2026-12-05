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
    private val root = File(context.filesDir, "mushaf_v1").apply { mkdirs() }
    private val fontsDir = File(root, "fonts").apply { mkdirs() }
    private val pages = ConcurrentHashMap<Int, PageData>()
    private val raw = ConcurrentHashMap<Int, List<Word>>()
    private val typefaces = LruCache<Int, Typeface>(24)

    init {
        // حذف بيانات الإصدار الأول (نص وخط مختلفان)
        File(context.filesDir, "quran").deleteRecursively()
        // نقل الخطوط المنزَّلة سابقًا ثم حذف بيانات الصفحات القديمة
        val old = File(context.filesDir, "mushaf_v2")
        old.deleteRecursively()
        // حذف صفحات الرسم السابق (QCF V2) لأن توزيع الأسطر في المصحف المألوف هو V1
        File(context.filesDir, "mushaf_v2b").deleteRecursively()
    }

    /**
     * الـ API يختار آيات الصفحة بترقيم طبعة أخرى، لكن كل كلمة تحمل رقم صفحتها وسطرها الصحيحين
     * في مصحف المدينة. لذلك نجمع كلمات الصفحة وما يجاورها، ونأخذ ما رقم صفحته هو الصفحة المطلوبة.
     */
    suspend fun page(p: Int): PageData = withContext(Dispatchers.IO) {
        pages[p] ?: run {
            val counts = runCatching { chapters().associate { it.id to it.versesCount } }.getOrDefault(emptyMap())
            var range = 1
            var data = assemble(p, range)
            while (!isComplete(data, counts) && range < 3) {
                range++
                data = assemble(p, range)
            }
            pages[p] = data
            data
        }
    }

    /** الصفحة إن كانت محمَّلة في الذاكرة */
    fun cachedPage(p: Int): PageData? = pages[p]

    private fun assemble(p: Int, range: Int): PageData {
        val words = ((p - range)..(p + range)).filter { it in 1..PAGE_COUNT }
            // الصفحات المجاورة مساعدة فقط: فشل تنزيل إحداها لا يمنع عرض الصفحة
            .flatMap { if (it == p) rawPage(it) else runCatching { rawPage(it) }.getOrDefault(emptyList()) }
            .filter { it.page == p }
            .distinctBy { it.key }
            .sortedWith(compareBy({ it.surah }, { it.ayah }, { it.position }))
        require(words.isNotEmpty()) { "empty page" }
        return PageData(p, words)
    }

    /** كل سطر فارغ يجب أن يكون موضع اسم سورة أو بسملة، وإلا فالبيانات ناقصة. */
    private fun isComplete(d: PageData, counts: Map<Int, Int>): Boolean {
        val total = if (d.page <= 2) 8 else 15
        val lines = d.words.groupBy { it.line }
        for (ln in 1..total) {
            if (lines.containsKey(ln)) continue
            val next = (ln + 1..total).firstOrNull { lines.containsKey(it) }
            if (next != null) {
                val f = lines.getValue(next).first()
                if (!(f.ayah == 1 && f.position == 1)) return false
            } else {
                val last = d.words.last()
                val endsSurah = counts[last.surah]?.let { last.ayah == it } ?: true
                if (!endsSurah) return false
            }
        }
        return true
    }

    private fun rawPage(p: Int): List<Word> {
        raw[p]?.let { return it }
        val f = File(root, "page_$p.json")
        val cached = if (f.exists() && f.length() > 0) runCatching { parsePage(f.readText()) }.getOrNull() else null
        val words = cached ?: run {
            val json = String(httpBytes(pageUrl(p)), Charsets.UTF_8)
            parsePage(json).also { writeAtomic(f, json.toByteArray()) }
        }
        raw[p] = words
        return words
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

    @Volatile private var chaptersCache: List<Chapter>? = null

    suspend fun chapters(): List<Chapter> = withContext(Dispatchers.IO) {
        chaptersCache?.let { return@withContext it }
        val f = File(root, "chapters.json")
        val json = if (f.exists() && f.length() > 0) f.readText()
        else String(httpBytes(CHAPTERS_URL), Charsets.UTF_8).also { writeAtomic(f, it.toByteArray()) }
        val arr = JSONObject(json).getJSONArray("chapters")
        (0 until arr.length()).map { i ->
            val c = arr.getJSONObject(i)
            c.getJSONArray("pages").let { pg -> Chapter(c.getInt("id"), c.getString("name_arabic"), pg.getInt(0), c.getInt("verses_count"), pg.optInt(1, pg.getInt(0))) }
        }.also { chaptersCache = it }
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

    private fun parsePage(json: String): List<Word> {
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
                val glyph = if (w.isNull("code_v1")) "" else w.getString("code_v1")
                val text = when {
                    !w.isNull("text_qpc_hafs") -> w.getString("text_qpc_hafs")
                    !w.isNull("text_uthmani") -> w.getString("text_uthmani")
                    else -> w.optString("text", "")
                }
                words += Word("$s:$a:$pos", s, a, pos, glyph, text, w.optInt("page_number", 0), w.optInt("line_number", 0), type == "end")
            }
        }
        require(words.isNotEmpty()) { "empty page" }
        return words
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
            "$API/verses/by_page/$p?words=true&per_page=50&mushaf=2" +
                "&word_fields=code_v1,text_qpc_hafs,page_number&fields=text_qpc_hafs" // line_number يأتي تلقائيًا بقيمة الطبعة الصحيحة؛ طلبه صراحةً يكرّره بقيمتين مختلفتين

        private val PAGE_FONT_URLS = listOf(
            "https://verses.quran.foundation/fonts/quran/hafs/v1/ttf/p{P}.ttf",
            "https://static-cdn.tarteel.ai/qul/fonts/quran_fonts/v1/ttf/p{P}.ttf",
            "https://static.qurancdn.com/fonts/quran/hafs/v1/ttf/p{P}.ttf",
        )
        private val HAFS_FONT_URLS = listOf(
            "https://verses.quran.foundation/fonts/quran/hafs/uthmanic_hafs/UthmanicHafs1Ver18.ttf",
            "https://static.qurancdn.com/fonts/quran/hafs/uthmanic_hafs/UthmanicHafs1Ver18.ttf",
        )
    }
}
