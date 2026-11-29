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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = QuranRepository(app)
    val store = MistakeStore(app)
    private val prefs = app.getSharedPreferences("app", 0)

    var chapters by mutableStateOf<List<Chapter>>(emptyList()); private set
    var hafsFamily by mutableStateOf<FontFamily?>(null); private set
    var message by mutableStateOf<String?>(null)
    var downloadProgress by mutableStateOf<Int?>(null); private set
    var currentPage by mutableIntStateOf(prefs.getInt("page", 1)); private set

    init { loadMeta() }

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
    }

    fun chapterForPage(p: Int): Chapter? = chapters.lastOrNull { it.startPage <= p }
    fun chapterName(surah: Int): String = chapters.find { it.id == surah }?.name ?: "رقم ${surah.toArabicDigits()}"
    fun pageFamily(p: Int, tf: Typeface?): FontFamily? = tf?.let { FontFamily(it) }

    fun addMistake(w: Word, page: Int, type: MistakeType, note: String) {
        // "نسيان بداية الآية" يُسجَّل دائمًا على أول كلمة في الآية
        val key = if (type == MistakeType.FORGOT_AYAH_START) "${w.surah}:${w.ayah}:1" else w.key
        store.add(Mistake(UUID.randomUUID().toString(), key, w.text, page, type, note, System.currentTimeMillis()))
    }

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
                val n = store.importJson(text)
                message = if (n == 0) "هذه الأخطاء موجودة مسبقًا" else "تم استيراد الأخطاء: ${n.toArabicDigits()}"
            } catch (e: Exception) {
                message = "هذا الملف ليس ملف أخطاء صالحًا"
            }
        }
    }
}
