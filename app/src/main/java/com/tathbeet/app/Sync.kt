package com.tathbeet.app

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

/**
 * المزامنة بين الشيخ والطالب عبر Firestore.
 * لكل (شيخ، طالب) مستند واحد: links/{كود الربط} يحوي كل أخطاء المصحف وجلسات التسميع.
 * - الشيخ يكتب المستند كله كتابة واحدة عند: الانتقال لطالب آخر، أو الخروج من التطبيق، أو زر الإرسال.
 * - الطالب يقرأ المستند قراءة واحدة عند فتح التطبيق (بحد أدنى دقيقتين بين كل قراءة) أو بزر التحديث.
 * إن لم تُضبط إعدادات Firebase في app/firebase.properties تبقى المزامنة معطّلة ويعمل التطبيق محليًا.
 */
class Sync(context: Context) {
    private val app: FirebaseApp? = if (BuildConfig.FIREBASE_PROJECT_ID.isBlank()) null else runCatching {
        FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .build(),
        )
    }.onFailure { Log.e(TAG, "Firebase init failed", it) }.getOrNull()

    val ready: Boolean get() = app != null
    private val db by lazy { FirebaseFirestore.getInstance(app!!) }
    private val auth by lazy { FirebaseAuth.getInstance(app!!) }
    private fun links() = db.collection("links")

    private suspend fun uid(): String = auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid

    data class Remote(
        val teacherName: String,
        val studentName: String,
        val mistakes: String,
        val sessions: String,
        val updatedAt: Long,
    )

    class LinkError(val reason: Reason) : Exception(reason.name) {
        enum class Reason { NOT_FOUND, TAKEN }
    }

    /** الشيخ: إنشاء مستند ربط جديد بكود عشوائي */
    suspend fun createLink(teacherName: String, studentName: String): String {
        val me = uid()
        repeat(5) {
            val code = LinkCode.random()
            try {
                links().document(code).set(
                    mapOf(
                        "teacherUid" to me, "teacherName" to teacherName, "studentName" to studentName,
                        "v" to FORMAT_VERSION, "data" to "", "sessions" to "", "count" to 0,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                return code
            } catch (e: FirebaseFirestoreException) {
                // الكود مستخدم لشيخ آخر فقواعد الحماية ترفض الكتابة: نجرّب كودًا آخر
                if (e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            }
        }
        error("no free code")
    }

    /**
     * الشيخ: إرسال ملف الطالب كاملًا (كتابة واحدة في العادة).
     * إن تجاوز الحجم حدّ المستند الواحد يُقسَّم على مستندات إضافية في links/{code}/parts.
     * Firestore يحفظ الكتابة على الجهاز ويرسلها حين يتوفر الاتصال، فلا تضيع.
     * يُرجع عدد الأجزاء الإضافية المكتوبة، أو null إن لم يمكن الإرسال.
     */
    fun push(
        code: String, teacherName: String, studentName: String,
        mistakes: String, sessions: String, count: Int, previousParts: Int,
    ): Int? {
        if (!ready || auth.currentUser == null) return null
        val chunks = splitByBytes(mistakes, MAX_BYTES - sessions.toByteArray().size)
        val extra = chunks.size - 1
        val doc = links().document(code)
        val batch = db.batch()
        batch.update(
            doc,
            mapOf(
                "data" to chunks.first(), "sessions" to sessions, "count" to count, "parts" to extra,
                "v" to FORMAT_VERSION, "teacherName" to teacherName, "studentName" to studentName,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        for (i in 1..extra) batch.set(doc.collection("parts").document(i.toString()), mapOf("data" to chunks[i]))
        for (i in extra + 1..previousParts) batch.delete(doc.collection("parts").document(i.toString()))
        batch.commit().addOnFailureListener { Log.e(TAG, "push failed", it) }
        return extra
    }

    /** تقسيم النص على حدود الأسطر بحيث لا يتجاوز كل جزء الحد */
    private fun splitByBytes(text: String, limit: Int): List<String> {
        if (text.toByteArray().size <= limit) return listOf(text)
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var size = 0
        for (line in text.split('\n')) {
            val n = line.toByteArray().size + 1
            if (size + n > limit && sb.isNotEmpty()) {
                out += sb.toString(); sb.clear(); size = 0
            }
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line); size += n
        }
        out += sb.toString()
        return out
    }

    /** الطالب: الربط بالكود (قراءة واحدة + كتابة واحدة، مرة واحدة فقط) */
    suspend fun join(code: String): Remote {
        val me = uid()
        val ref = links().document(code)
        val snap = try {
            ref.get(Source.SERVER).await()
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) throw LinkError(LinkError.Reason.TAKEN) else throw e
        }
        if (!snap.exists()) throw LinkError(LinkError.Reason.NOT_FOUND)
        when (snap.getString("studentUid")) {
            null -> ref.update("studentUid", me).await()
            me -> Unit
            else -> throw LinkError(LinkError.Reason.TAKEN)
        }
        return withParts(snap)
    }

    /** الطالب: قراءة ملفه من الشيخ (قراءة واحدة) */
    suspend fun fetch(code: String): Remote? {
        if (!ready) return null
        uid()
        val snap = links().document(code).get(Source.SERVER).await()
        return if (snap.exists()) withParts(snap) else null
    }

    /** يضم الأجزاء الإضافية إن وُجدت (قراءة لكل جزء، ولا توجد أجزاء إلا للملفات الكبيرة جدًا) */
    private suspend fun withParts(snap: DocumentSnapshot): Remote {
        val r = snap.toRemote()
        val parts = (snap.getLong("parts") ?: 0L).toInt()
        if (parts <= 0) return r
        val extra = (1..parts).map { i ->
            snap.reference.collection("parts").document(i.toString()).get(Source.SERVER).await().getString("data").orEmpty()
        }
        return r.copy(mistakes = (listOf(r.mistakes) + extra).filter { it.isNotEmpty() }.joinToString("\n"))
    }

    private fun DocumentSnapshot.toRemote() = Remote(
        teacherName = getString("teacherName").orEmpty(),
        studentName = getString("studentName").orEmpty(),
        mistakes = getString("data").orEmpty(),
        sessions = getString("sessions").orEmpty(),
        updatedAt = getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
    )

    companion object {
        private const val TAG = "TathbeetSync"
        /** إصدار صيغة البيانات في المستند */
        const val FORMAT_VERSION = 1
        /** حد آمن تحت حد Firestore للمستند الواحد (1 ميجا) */
        const val MAX_BYTES = 900_000
    }
}
