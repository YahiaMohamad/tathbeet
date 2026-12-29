package com.tathbeet.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * أرقام الاستخدام وآراء المستخدمين، تروح لمشروع Firebase منفصل (yahia-insider) بـ REST ودخول مجهول.
 * يتعدّ على الموبايل من غير نت، ويتبعت ملخص اليوم لما يكون فيه نت. لا أسماء ولا محتوى.
 * الشكل المتفق عليه بين تطبيقاتنا مكتوب في README ريبو insider.
 */
object Insider {
    private const val APP = "tathbeet"
    private const val KEY = "AIzaSyAae9Ez8L_84uFuBcewo6KubaSoK3RL7_o"
    private const val DOCS = "https://firestore.googleapis.com/v1/projects/yahia-insider/databases/(default)/documents"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()
    private lateinit var context: Context
    private val prefs: SharedPreferences get() = context.getSharedPreferences("insider", 0)

    private var screen = "main"
    private var since = 0L          // 0 = التطبيق مش قدام المستخدم
    private var leftAt = 0L
    private var idToken: String? = null
    private var tokenUntil = 0L
    private val device get() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}".take(100)

    fun init(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
        val last = prefs.getInt("version", 0)
        if (last != BuildConfig.VERSION_CODE) {
            prefs.edit().putInt("version", BuildConfig.VERSION_CODE).apply()
            if (last != 0) count("update_installed")
        }
    }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    @Synchronized
    private fun edit(change: (JSONObject) -> Unit) {
        if (!::context.isInitialized) return
        val key = "day_" + today()
        val day = JSONObject(prefs.getString(key, null) ?: "{\"seconds\":0,\"screens\":{},\"counts\":{}}")
        change(day)
        day.put("dirty", true).put("stamp", day.optLong("stamp") + 1)
        prefs.edit().putString(key, day.toString()).apply()
    }

    fun count(name: String, n: Int = 1) = edit { day ->
        val counts = day.getJSONObject("counts")
        counts.put(name, counts.optInt(name) + n)
    }

    /** إيميل الحساب (فارغ = من غير دخول). يُحفظ هاشه فقط. */
    fun user(email: String) {
        if (!::context.isInitialized) return
        val hash = if (email.isBlank()) "" else MessageDigest.getInstance("SHA-256")
            .digest("yahia-insider:${email.trim().lowercase(Locale.US)}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        prefs.edit().putString("user", hash).apply()
    }

    @Synchronized
    private fun tick() {
        if (since == 0L) return
        val now = SystemClock.elapsedRealtime()
        val seconds = ((now - since) / 1000).toInt()
        if (seconds <= 0) return
        since += seconds * 1000L
        edit { day ->
            day.put("seconds", day.optInt("seconds") + seconds)
            val screens = day.getJSONObject("screens")
            screens.put(screen, screens.optInt(screen) + seconds)
        }
    }

    @Synchronized
    fun screen(name: String) {
        tick()
        screen = name
    }

    @Synchronized
    fun start() {
        val now = SystemClock.elapsedRealtime()
        since = now
        // تدوير الشاشة أو الرجوع السريع مش فتحة جديدة
        if (leftAt == 0L || now - leftAt > 30_000) count("open")
        flush()
    }

    @Synchronized
    fun stop() {
        tick()
        since = 0L
        leftAt = SystemClock.elapsedRealtime()
        flush()
    }

    /** يحفظ الرأي على الموبايل، ويتبعت دلوقتي أو لما يكون فيه نت */
    fun feedback(type: String, text: String, email: String, image: String) {
        val doc = JSONObject()
            .put("app", APP).put("version", BuildConfig.VERSION_CODE).put("type", type)
            .put("text", text.take(4000)).put("email", email.take(200)).put("image", image)
            .put("device", device)
            .put("createdAt", System.currentTimeMillis())
        val dir = File(context.filesDir, "feedback").apply { mkdirs() }
        File(dir, UUID.randomUUID().toString() + ".json").writeText(doc.toString())
        count("feedback_sent")
        flush()
    }

    // ---------- الإرسال ----------
    fun flush() {
        if (!::context.isInitialized) return
        scope.launch { sending.withLock { runCatching { sendFeedback() }; runCatching { sendDays() } } }
    }

    private fun request(method: String, url: String, body: String, type: String = "application/json", token: String? = null): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            // HttpURLConnection مابيقبلش PATCH، وواجهة جوجل بتقبل تغيير الطريقة بالرأس ده
            c.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            c.setRequestProperty("Content-Type", type)
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val stream = if (code < 400) c.inputStream else c.errorStream
            return code to (stream?.use { String(it.readBytes()) } ?: "")
        } finally {
            c.disconnect()
        }
    }

    /** دخول مجهول: (التوكن، معرّف الجهاز) */
    private fun signIn(): Pair<String, String> {
        val uid = prefs.getString("uid", null)
        val cached = idToken
        if (cached != null && uid != null && System.currentTimeMillis() < tokenUntil) return cached to uid
        val refresh = prefs.getString("refresh", null)
        if (refresh != null) {
            val (code, body) = request(
                "POST", "https://securetoken.googleapis.com/v1/token?key=$KEY",
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refresh, "UTF-8"),
                "application/x-www-form-urlencoded",
            )
            if (code == 200) {
                val o = JSONObject(body)
                return remember(o.getString("id_token"), o.getString("refresh_token"), o.getString("user_id"))
            }
            // حساب مجهول اتمسح من المشروع: نعمل واحد جديد
            check(code == 400) { "token $code" }
        }
        val (code, body) = request("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$KEY", "{\"returnSecureToken\":true}")
        check(code == 200) { "signUp $code" }
        val o = JSONObject(body)
        return remember(o.getString("idToken"), o.getString("refreshToken"), o.getString("localId"))
    }

    private fun remember(token: String, refresh: String, uid: String): Pair<String, String> {
        idToken = token
        tokenUntil = System.currentTimeMillis() + 50 * 60_000L
        prefs.edit().putString("refresh", refresh).putString("uid", uid).apply()
        return token to uid
    }

    private fun value(v: Any): JSONObject = when (v) {
        is Boolean -> JSONObject().put("booleanValue", v)
        is Int, is Long -> JSONObject().put("integerValue", v.toString())
        is JSONObject -> JSONObject().put("mapValue", fields(v))
        else -> JSONObject().put("stringValue", v.toString())
    }

    private fun fields(o: JSONObject): JSONObject {
        val out = JSONObject()
        for (k in o.keys()) out.put(k, value(o.get(k)))
        return JSONObject().put("fields", out)
    }

    private fun sendDays() {
        val days = prefs.all.keys.filter { it.startsWith("day_") }
        for (key in days.sorted()) {
            val day = JSONObject(prefs.getString(key, null) ?: continue)
            if (!day.optBoolean("dirty")) continue
            val (token, uid) = signIn()
            val date = key.removePrefix("day_")
            val counts = day.getJSONObject("counts")
            val active = day.optInt("seconds") >= 60 || counts.keys().asSequence().any { it.startsWith("mistake_") }
            val doc = JSONObject()
                .put("app", APP).put("date", date).put("uid", uid)
                .put("user", prefs.getString("user", "").orEmpty())
                .put("version", BuildConfig.VERSION_CODE)
                .put("seconds", day.optInt("seconds")).put("active", active)
                .put("screens", day.getJSONObject("screens")).put("counts", counts)
                .put("updatedAt", System.currentTimeMillis())
                .put("did", FamilyId.get(context)).put("device", device)
            fun write() = request("PATCH", "$DOCS/usage/${APP}_${date}_$uid", fields(doc).toString(), token = token).first
            var code = write()
            // قواعد قديمة لسه مابتقبلش نوع الموبايل ورقمه: الأرقام توصل من غيرهم
            if (code == 403) { doc.remove("did"); doc.remove("device"); code = write() }
            if (code == 200) sent(key, day.optLong("stamp"))
        }
        // مانحتفظش بأيام قديمة أكتر من اللازم
        prefs.all.keys.filter { it.startsWith("day_") }.sortedDescending().drop(90).forEach { prefs.edit().remove(it).apply() }
    }

    @Synchronized
    private fun sent(key: String, stamp: Long) {
        val day = JSONObject(prefs.getString(key, null) ?: return)
        if (day.optLong("stamp") != stamp) return          // اتغيّر وإحنا بنبعت
        if (key != "day_" + today()) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, day.put("dirty", false).toString()).apply()
    }

    private fun sendFeedback() {
        val files = File(context.filesDir, "feedback").listFiles() ?: return
        for (f in files.sortedBy { it.lastModified() }) {
            val doc = JSONObject(f.readText())
            val (token, _) = signIn()
            val (code, _) = request("POST", "$DOCS/feedback?documentId=${f.nameWithoutExtension}", fields(doc).toString(), token = token)
            if (code == 200 || code == 409) f.delete()
        }
    }
}
