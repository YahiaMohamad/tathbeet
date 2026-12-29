package com.tathbeet.app

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** آخر إصدار منشور لتطبيق من تطبيقاتنا، من versions.json */
data class FamilyVersion(val versionCode: Long, val url: String, val sha256: String, val size: Long)

enum class CardState { INSTALL, UPDATE, OPEN }

/** قرارات التنزيل والتحديث (claude/family.md §1-ب)، من غير أندرويد عشان تتختبر */
object FamilyRules {
    private const val SOURCE = "https://github.com/YahiaMohamad/"

    fun parse(text: String): Map<String, FamilyVersion> {
        val root = JSONObject(text)
        val out = HashMap<String, FamilyVersion>()
        for (id in root.keys()) {
            val o = root.optJSONObject(id) ?: continue
            val code = o.optLong("versionCode")
            val url = o.optString("url")
            if (code <= 0 || url.isBlank()) continue
            out[id] = FamilyVersion(code, url, o.optString("sha256"), o.optLong("size"))
        }
        return out
    }

    /** installed = null يعني مش متثبّت */
    fun state(installed: Long?, latest: FamilyVersion?): CardState = when {
        installed == null -> CardState.INSTALL
        latest != null && installed < latest.versionCode -> CardState.UPDATE
        else -> CardState.OPEN
    }

    fun allowedUrl(url: String) = url.startsWith(SOURCE)

    /** مايتثبّتش غير الملف اللي بصمته مطابقة واسم حزمته هو تطبيق الكارت */
    fun accept(fileSha: String, expectedSha: String, apkPackage: String?, id: String) =
        expectedSha.length == 64 && fileSha.equals(expectedSha, ignoreCase = true) && apkPackage == id

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** التنزيل والتثبيت. الحالة هنا مش في الشاشة، عشان قفل «عن الناشر» مايضيعهاش. */
object FamilyDownloads {
    private val scope = MainScope()
    val progress = mutableStateMapOf<String, Float>()
    val failed = mutableStateMapOf<String, Boolean>()
    private var waiting: File? = null      // مستني إذن «تثبيت تطبيقات غير معروفة»

    fun installed(context: Context, id: String): Long? = runCatching {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(id, 0))
    }.getOrNull()

    fun start(context: Context, id: String, version: FamilyVersion) {
        if (id in progress) return
        val app = context.applicationContext
        val updater = Updater(app)
        failed.remove(id)
        progress[id] = 0f
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    if (!FamilyRules.allowedUrl(version.url)) throw IOException("مصدر غير مسموح")
                    val file = File(app.cacheDir, "updates/family/$id.apk")
                    fun good() = file.exists() && FamilyRules.accept(
                        FamilyRules.sha256(file), version.sha256,
                        app.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName, id,
                    )
                    // لو متنزّل قبل كده وسليم، مايتنزّلش تاني
                    if (!good()) {
                        updater.fetch(version.url, version.size, file) { p -> scope.launch { if (id in progress) progress[id] = p } }
                        if (!good()) { file.delete(); throw IOException("ملف غير صالح") }
                    }
                    file
                }
                install(app, apk)
            } catch (e: Exception) {
                failed[id] = true
            } finally { progress.remove(id) }
        }
    }

    private fun install(context: Context, apk: File) {
        val updater = Updater(context)
        if (updater.canInstall()) {
            waiting = null
            context.startActivity(updater.installIntent(apk))
        } else {
            waiting = apk
            context.startActivity(updater.unknownSourcesIntent())
        }
    }

    /** بعد الرجوع من إعدادات الإذن */
    fun resume(context: Context) {
        val apk = waiting ?: return
        val app = context.applicationContext
        if (apk.exists() && Updater(app).canInstall()) install(app, apk)
    }
}
