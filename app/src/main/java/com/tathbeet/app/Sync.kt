package com.tathbeet.app

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * المزامنة بين الشيخ والطالب عبر Firestore، والهوية بحساب جوجل.
 * لكل (شيخ، طالب) مستند واحد: links/{uid الشيخ}_{إيميل الطالب} يحوي كل أخطاء المصحف وجلسات التسميع.
 * - الشيخ يضيف الطالب بإيميله فتُنشأ دعوة (status = pending).
 * - الطالب يدخل بنفس الإيميل فتظهر له الدعوات، ويقبلها (status = accepted) أو يرفضها.
 * - الشيخ يكتب المستند كله كتابة واحدة عند: الانتقال لطالب آخر، أو الخروج من التطبيق، أو زر الإرسال.
 * - الطالب يقرأ مستنداته باستعلام واحد عند فتح التطبيق (بحد أدنى بين كل مرتين) أو بزر التحديث.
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
    val googleReady: Boolean get() = ready && BuildConfig.FIREBASE_WEB_CLIENT_ID.isNotBlank()
    private val db by lazy { FirebaseFirestore.getInstance(app!!) }
    private val auth by lazy { FirebaseAuth.getInstance(app!!) }
    private fun links() = db.collection("links")

    val signedIn: Boolean get() = ready && auth.currentUser != null
    val email: String get() = if (ready) auth.currentUser?.email.orEmpty().lowercase() else ""
    val uid: String get() = if (ready) auth.currentUser?.uid.orEmpty() else ""
    val displayName: String
        get() = if (ready) auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: email.substringBefore('@') else ""

    /** هل كل الكتابات وصلت للحساب؟ (بنستنى شوية بس) */
    suspend fun allSent(): Boolean = !signedIn ||
        withTimeoutOrNull(4_000) { runCatching { db.waitForPendingWrites().await() }; true } == true

    // ---------- الهوية ----------
    /** يرجع null عند النجاح، أو رسالة الخطأ المناسبة */
    suspend fun signInWithGoogle(activity: Context): String? {
        if (!googleReady) return tr("الدخول بجوجل لسه مش شغال في الإصدار ده", "الدخول بجوجل غير متاح في هذا الإصدار")
        val manager = CredentialManager.create(activity)
        suspend fun attempt(option: CredentialOption): androidx.credentials.Credential =
            manager.getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
        return try {
            // الطريقة السريعة أولًا؛ وإن لم تجد حسابًا (يحدث على بعض الأجهزة) نفتح قائمة اختيار الحساب الكاملة
            val cred = try {
                attempt(GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(BuildConfig.FIREBASE_WEB_CLIENT_ID)
                    .build())
            } catch (e: NoCredentialException) {
                attempt(GetSignInWithGoogleOption.Builder(BuildConfig.FIREBASE_WEB_CLIENT_ID).build())
            }
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val g = GoogleIdTokenCredential.createFrom(cred.data)
                auth.signInWithCredential(GoogleAuthProvider.getCredential(g.idToken, null)).await()
                null
            } else tr("معرفناش ندخل بالحساب ده", "تعذّر الدخول بهذا الحساب")
        } catch (e: GetCredentialCancellationException) {
            tr("لغيت تسجيل الدخول", "ألغيت تسجيل الدخول")
        } catch (e: NoCredentialException) {
            Log.e(TAG, "no credential", e)
            tr("الموبايل مش لاقي حساب جوجل ينفع. حدّث «خدمات Google Play» وجرّب تاني\n(${e.javaClass.simpleName}: ${e.message?.take(120).orEmpty()})", "لم يجد الهاتف حساب جوجل مناسبًا. حدّث «خدمات Google Play» وأعد المحاولة\n(${e.javaClass.simpleName}: ${e.message?.take(120).orEmpty()})")
        } catch (e: Exception) {
            Log.e(TAG, "google sign-in failed", e)
            tr("تسجيل الدخول منفعش، اتأكد من النت وجرّب تاني\n(${e.javaClass.simpleName}: ${e.message?.take(120).orEmpty()})", "تعذّر تسجيل الدخول، تأكّد من الإنترنت وأعد المحاولة\n(${e.javaClass.simpleName}: ${e.message?.take(120).orEmpty()})")
        }
    }

    suspend fun signOut(context: Context) {
        if (!ready) return
        auth.signOut()
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    // ---------- أخطاء «مصحفي» على الحساب ----------
    private fun selfMistakes() = db.collection("users").document(uid).collection("mistakes")

    /** استماع لأخطاء الحساب كلها؛ يصل ما تغيّر من أي جهاز أو تطبيق */
    fun listenSelf(onDocs: (List<SyncDoc>, Boolean) -> Unit, onFail: () -> Unit): ListenerRegistration? {
        if (!signedIn) return null
        return selfMistakes().addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
            if (error != null || snap == null) {
                Log.e(TAG, "listenSelf failed", error); onFail()
            } else onDocs(snap.documents.map { it.toSyncDoc() }, !snap.metadata.isFromCache)
        }
    }

    /** كتابة خطأ واحد. الدمج يُبقي أي حقول أضافها تطبيق آخر */
    fun putSelf(d: SyncDoc) {
        if (!signedIn) return
        selfMistakes().document(d.id).set(
            mapOf(
                "word" to d.word, "text" to d.text, "page" to d.page, "type" to d.type, "note" to d.note,
                "group" to d.group, "at" to d.at, "resolved" to d.resolved, "updatedAt" to d.updatedAt, "deleted" to d.deleted,
            ),
            SetOptions.merge(),
        ).addOnFailureListener { Log.e(TAG, "putSelf failed", it) }
    }

    private fun DocumentSnapshot.toSyncDoc() = SyncDoc(
        id = id,
        word = getString("word").orEmpty(),
        text = getString("text").orEmpty(),
        page = getLong("page")?.toInt() ?: 1,
        type = getString("type").orEmpty(),
        note = getString("note").orEmpty(),
        group = getString("group").orEmpty(),
        at = getLong("at") ?: 0L,
        resolved = getLong("resolved") ?: 0L,
        updatedAt = getLong("updatedAt") ?: 0L,
        deleted = getBoolean("deleted") ?: false,
    )

    // ---------- الطالب: طلب الانضمام لشيخ ----------
    /** معرّف المستند: (uid الطالب + إيميل الشيخ)، فلا حاجة لانتظار الشبكة لمعرفته */
    fun linkIdFor(teacherEmail: String): String? = auth.currentUser?.uid?.let { "${it}_$teacherEmail" }

    /** الطالب: إنشاء طلب لشيخ بإيميله. يُرجع معرّف المستند، أو null إن لم يكن مسجّلًا. */
    fun requestTeacher(studentName: String, teacherEmail: String, onError: (Throwable) -> Unit): String? {
        val me = auth.currentUser ?: return null
        val id = linkIdFor(teacherEmail) ?: return null
        links().document(id).set(
            mapOf(
                "studentUid" to me.uid, "studentEmail" to email, "studentName" to studentName,
                "teacherEmail" to teacherEmail, "teacherUid" to "", "teacherName" to "",
                "status" to "pending", "v" to FORMAT_VERSION, "data" to "", "sessions" to "", "count" to 0, "parts" to 0,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).addOnFailureListener { onError(it) }
        return id
    }

    /** حذف مستند الربط (إلغاء طلب، أو فصل شيخ/طالب) */
    suspend fun deleteLink(linkId: String) { links().document(linkId).delete().await() }

    /** الطالب: إعادة الطلب بعد رفضه، بحذف القديم وإنشاء طلب جديد */
    suspend fun reRequest(studentName: String, teacherEmail: String): String? {
        val id = linkIdFor(teacherEmail) ?: return null
        runCatching { links().document(id).delete().await() }
        return requestTeacher(studentName, teacherEmail) { Log.e(TAG, "re-request failed", it) }
    }

    // ---------- الشيخ ----------
    /** الشيخ: الطلبات التي بانتظار قراره فقط (قراءة لكل طلب معلَّق، ولا شيء غير ذلك) */
    suspend fun fetchRequests(): List<Remote> {
        if (!signedIn || email.isEmpty()) return emptyList()
        val snaps = links().whereEqualTo("teacherEmail", email).whereEqualTo("status", "pending").get(Source.SERVER).await()
        return snaps.documents.map { it.toRemote() }
    }

    /** الشيخ: قبول الطلب أو رفضه */
    suspend fun answer(linkId: String, accept: Boolean, teacherName: String) {
        val me = auth.currentUser?.uid ?: return
        links().document(linkId).update(
            mapOf(
                "teacherUid" to me, "teacherName" to teacherName,
                "status" to if (accept) "accepted" else "declined",
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    /**
     * الشيخ: إرسال ملف الطالب كاملًا (كتابة واحدة في العادة).
     * إن تجاوز الحجم حدّ المستند الواحد يُقسَّم على مستندات إضافية في links/{id}/parts.
     * يُرجع عدد الأجزاء الإضافية المكتوبة، أو null إن لم يمكن الإرسال.
     */
    fun push(
        linkId: String, teacherName: String, studentName: String,
        mistakes: String, sessions: String, count: Int, previousParts: Int, onFail: () -> Unit,
    ): Int? {
        if (!ready || auth.currentUser == null) return null
        val chunks = splitByBytes(mistakes, MAX_BYTES - sessions.toByteArray().size)
        val extra = chunks.size - 1
        val doc = links().document(linkId)
        val batch = db.batch()
        batch.update(
            doc,
            mapOf(
                "data" to chunks.first(), "sessions" to sessions, "count" to count, "parts" to extra,
                "v" to FORMAT_VERSION, "teacherName" to teacherName,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        for (i in 1..extra) batch.set(doc.collection("parts").document(i.toString()), mapOf("data" to chunks[i]))
        for (i in extra + 1..previousParts) batch.delete(doc.collection("parts").document(i.toString()))
        batch.commit().addOnFailureListener { Log.e(TAG, "push failed", it); onFail() }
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

    /** الشيخ: كل طلابه المقبولين بملفاتهم، عشان يرجعوا بعد تغيير الموبايل */
    suspend fun fetchStudents(): List<Remote> {
        if (!signedIn || email.isEmpty()) return emptyList()
        val snaps = links().whereEqualTo("teacherEmail", email).whereEqualTo("status", "accepted").get(Source.SERVER).await()
        return snaps.documents.map { withParts(it) }
    }

    // ---------- الطالب ----------
    data class Remote(
        val id: String,
        val status: String,
        val teacherName: String,
        val teacherEmail: String,
        val studentName: String,
        val studentEmail: String,
        val mistakes: String,
        val sessions: String,
        val updatedAt: Long,
        /** أخطاء الطالب التي سجّلها لنفسه (يكتبها الطالب، ويقرؤها الشيخ) */
        val selfData: String = "",
        /** طلبات الشيخ على أخطاء الطالب الشخصية: «المعرّف|وقت التصحيح»، والوقت 0 يعني حذف */
        val selfOps: List<String> = emptyList(),
        val parts: Int = 0,
    )

    /** الطالب: كل المستندات الموجَّهة لإيميله (استعلام واحد، وقراءة لكل مستند) */
    suspend fun fetchMine(): List<Remote> {
        val me = auth.currentUser?.uid ?: return emptyList()
        val snaps = links().whereEqualTo("studentUid", me).get(Source.SERVER).await()
        return snaps.documents.map { withParts(it) }
    }

    /** يضم الأجزاء الإضافية إن وُجدت (قراءة لكل جزء، ولا توجد أجزاء إلا للملفات الكبيرة جدًا) */
    private suspend fun withParts(snap: DocumentSnapshot): Remote {
        val r = snap.toRemote()
        val parts = (snap.getLong("parts") ?: 0L).toInt()
        if (parts <= 0 || r.status != "accepted") return r
        val extra = (1..parts).map { i ->
            snap.reference.collection("parts").document(i.toString()).get(Source.SERVER).await().getString("data").orEmpty()
        }
        return r.copy(mistakes = (listOf(r.mistakes) + extra).filter { it.isNotEmpty() }.joinToString("\n"))
    }

    /** الطالب: إرسال أخطائه الشخصية القائمة إلى شيخ (كتابة واحدة) */
    fun pushSelf(linkId: String, data: String, count: Int) {
        if (!ready || auth.currentUser == null) return
        links().document(linkId).update(
            mapOf("selfData" to data, "selfCount" to count, "selfAt" to FieldValue.serverTimestamp()),
        ).addOnFailureListener { Log.e(TAG, "pushSelf failed", it) }
    }

    /** الشيخ: حذف/تصحيح أخطاء سجّلها الطالب لنفسه (كتابة واحدة، ويطبّقها جهاز الطالب عند التحديث) */
    fun sendSelfOps(linkId: String, ops: List<String>, onFail: () -> Unit) {
        if (!ready || auth.currentUser == null || ops.isEmpty()) return
        links().document(linkId).update("selfOps", FieldValue.arrayUnion(*ops.toTypedArray()))
            .addOnFailureListener { Log.e(TAG, "sendSelfOps failed", it); onFail() }
    }

    /** الطالب: بعد تطبيق طلبات الشيخ */
    fun clearSelfOps(linkId: String, done: List<String>) {
        if (!ready || auth.currentUser == null || done.isEmpty()) return
        links().document(linkId).update("selfOps", FieldValue.arrayRemove(*done.toTypedArray()))
            .addOnFailureListener { Log.e(TAG, "clearSelfOps failed", it) }
    }

    /** الشيخ: أخطاء طالب واحد التي سجّلها لنفسه (قراءة مستند واحد) */
    suspend fun fetchSelf(linkId: String): String =
        links().document(linkId).get(Source.SERVER).await().getString("selfData").orEmpty()

    private fun DocumentSnapshot.toRemote() = Remote(
        id = id,
        status = getString("status").orEmpty(),
        teacherName = getString("teacherName").orEmpty(),
        teacherEmail = getString("teacherEmail").orEmpty(),
        studentName = getString("studentName").orEmpty(),
        studentEmail = getString("studentEmail").orEmpty(),
        mistakes = getString("data").orEmpty(),
        sessions = getString("sessions").orEmpty(),
        updatedAt = getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
        selfOps = (get("selfOps") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        parts = (getLong("parts") ?: 0L).toInt(),
    )

    companion object {
        private const val TAG = "TathbeetSync"
        /** إصدار صيغة البيانات في المستند */
        const val FORMAT_VERSION = 1
        /** حد آمن تحت حد Firestore للمستند الواحد (1 ميجا) */
        const val MAX_BYTES = 900_000
    }
}
