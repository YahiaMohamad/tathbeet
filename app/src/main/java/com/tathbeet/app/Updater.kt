package com.tathbeet.app

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * التحديث من داخل التطبيق: يقرأ آخر إصدار منشور على GitHub، فإن كان رقمه أكبر من رقم هذا الإصدار
 * نزّل ملف APK وفتح مثبّت أندرويد. لا يحتاج إلى حساب ولا إلى مفاتيح.
 */
class Updater(private val context: Context) {
    data class Release(val build: Int, val url: String, val size: Long, val sha256: String = "")

    /** الأحدث من المثبّت إن وُجد، وإلا null. [beta] = المستخدم فاتح «النسخ التجريبية» */
    suspend fun newer(beta: Boolean): Release? = withContext(Dispatchers.IO) {
        val trial = if (beta) runCatching { trial() }.getOrNull() else null
        val public = try { latestPublic() } catch (e: Exception) { if (trial == null) throw e else null }
        UpdateRules.pick(public, trial, BuildConfig.VERSION_CODE)
    }

    private fun latestPublic(): Release? {
        val o = JSONObject(read(LATEST_URL, "application/vnd.github+json"))
        val build = o.getString("tag_name").substringAfter("build-", "").toIntOrNull() ?: return null
        val assets = o.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) return Release(build, a.getString("browser_download_url"), a.optLong("size"))
        }
        return null
    }

    /** النسخة التجريبية الحالية: latest.json على إصدار ثابت اسمه beta */
    private fun trial(): Release? = UpdateRules.parseTrial(read(TRIAL_URL, "application/json"))

    private fun read(url: String, accept: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "Tathbeet-Android")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    suspend fun download(r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "tathbeet-${r.build}.apk")
        if (!FamilyRules.allowedUrl(r.url)) throw IOException("مصدر غير مسموح")
        fetch(r.url, r.size, out, onProgress)
        // مايتركّبش غير ملف التطبيق ده، وببصمته لو معروفة
        val sha = if (r.sha256.isEmpty()) "" else FamilyRules.sha256(out)
        val pkg = context.packageManager.getPackageArchiveInfo(out.path, 0)?.packageName
        if (pkg != context.packageName || !sha.equals(r.sha256, ignoreCase = true)) { out.delete(); throw IOException("ملف غير صالح") }
        out
    }

    /** تنزيل ملف APK في out. نفس الكود لتحديث التطبيق ولتنزيل تطبيقاتنا التانية. يتنادى على IO. */
    fun fetch(url: String, size: Long, out: File, onProgress: (Float) -> Unit) {
        out.parentFile?.mkdirs()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Tathbeet-Android")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: size
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = 0f
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val p = done.toFloat() / total
                            if (p - last >= 0.01f) { last = p; onProgress(p) }
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (out.length() < 100_000) throw IOException("ملف غير صالح")
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun unknownSourcesIntent(): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        private const val LATEST_URL = "https://api.github.com/repos/YahiaMohamad/tathbeet/releases/latest"
        private const val TRIAL_URL = "https://github.com/YahiaMohamad/tathbeet/releases/download/beta/latest.json"
    }
}

/** قرارات التحديث من غير أندرويد، عشان تتختبر */
object UpdateRules {
    private const val SOURCE = "https://github.com/YahiaMohamad/tathbeet/"

    fun parseTrial(text: String): Updater.Release? = runCatching {
        val o = JSONObject(text)
        val url = o.getString("apkUrl")
        val sha = o.getString("sha256")
        if (!url.startsWith(SOURCE) || sha.length != 64) null
        else Updater.Release(o.getInt("versionCode"), url, o.optLong("sizeBytes"), sha)
    }.getOrNull()

    /** الأعلى رقمًا بين العام والتجريبي، لو أحدث من المثبّت */
    fun pick(public: Updater.Release?, trial: Updater.Release?, installed: Int): Updater.Release? =
        listOfNotNull(public, trial).maxByOrNull { it.build }?.takeIf { it.build > installed }
}
