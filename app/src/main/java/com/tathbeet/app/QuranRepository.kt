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
     * مع طبعة QCF V1 يرجع الـ API آيات الصفحة بترقيم المصحف نفسه، وكل كلمة تحمل رقم سطرها.
     * الآية التي تبدأ في الصفحة السابقة أو تمتد إلى اللاحقة تأتي كاملة، فنقطعها عند رجوع رقم السطر
     * (من 15 إلى 1) ونُبقي مقطع هذه الصفحة. لا نعتمد على رقم الصفحة في الكلمات لأنه غير متسق.
     */
    suspend fun page(p: Int): PageData = withContext(Dispatchers.IO) {
        pages[p] ?: run {
            val words = pageWords(p, rawPage(p))
                .distinctBy { it.key }
                .sortedWith(compareBy({ it.surah }, { it.ayah }, { it.position }))
            require(words.isNotEmpty()) { "empty page" }
            PageData(p, words).also { pages[p] = it }
        }
    }

    /** الصفحات الموجودة كاملة على الموبايل */
    fun missingPages(): List<Int> = (1..PAGE_COUNT).filterNot { pageOnDisk(root, it) }

    /** ينزّل ملفات الصفحة على الموبايل من غير ما يشيلها في الذاكرة. false لو منفعش */
    suspend fun fetch(p: Int): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(root, "page_$p.json")
            if (f.length() == 0L || runCatching { parsePage(f.readText()) }.isFailure) {
                val json = String(httpBytes(pageUrl(p)), Charsets.UTF_8)
                parsePage(json)
                writeAtomic(f, json.toByteArray())
            }
            downloadOnce(File(fontsDir, "p$p.ttf"), PAGE_FONT_URLS.map { it.replace("{P}", p.toString()) }) != null
        }.getOrDefault(false)
    }

    /** الفهرس وخط أسماء السور */
    suspend fun fetchBasics(): Boolean = runCatching { chapters(); hafsFont() != null }.getOrDefault(false)

    fun freeBytes(): Long = root.usableSpace

    /** الصفحة إن كانت محمَّلة في الذاكرة */
    fun cachedPage(p: Int): PageData? = pages[p]

    private fun pageWords(p: Int, all: List<Word>): List<Word> {
        val segs = ArrayList<MutableList<Word>>()
        for (w in all) {
            val cur = segs.lastOrNull()
            if (cur == null || w.line < cur.last().line) segs += mutableListOf(w) else cur += w
        }
        if (segs.size <= 1) return all
        if (segs.size >= 3) return segs[1]
        val (head, tail) = segs
        fun sameVerse(x: Word, y: Word) = x.surah == y.surah && x.ayah == y.ayah
        val first = all.first()
        val last = all.last()
        // المقطع الأول ذيل آية من الصفحة السابقة؟ والثاني بداية آية تكمل في الصفحة التالية؟
        val headIsPrev = head.all { sameVerse(it, first) } && sameVerse(tail.first(), head.last())
        val tailIsNext = tail.all { sameVerse(it, last) } && sameVerse(tail.first(), head.last())
        return when {
            headIsPrev && !tailIsNext -> tail
            tailIsNext && !headIsPrev -> head
            else -> if (head.count { it.page == p } >= tail.count { it.page == p } && head.any { it.page == p }) head else tail
        }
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
        if (isFontFile(target)) return target
        for (url in urls) {
            try {
                val bytes = httpBytes(url)
                if (bytes.size > 1_000 && looksLikeFont(bytes)) {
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
            val expected = c.contentLengthLong
            return c.inputStream.use { it.readBytes() }.also {
                if (expected >= 0 && it.size.toLong() != expected) throw IOException("ملف ناقص")
            }
        } finally {
            c.disconnect()
        }
    }

    private fun writeAtomic(f: File, bytes: ByteArray) {
        // اسم مؤقت مختلف لكل كتابة: التحميل وفتح الصفحة ممكن يحصلوا مع بعض
        val tmp = File.createTempFile(f.name, ".tmp", f.parentFile)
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
