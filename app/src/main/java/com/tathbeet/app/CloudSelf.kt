package com.tathbeet.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.firebase.firestore.ListenerRegistration
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * مزامنة أخطاء «مصحفي» مع حساب جوجل في الاتجاهين.
 * التسجيل يُحفظ على الجهاز أولًا، وFirestore يحتفظ بالكتابة حتى يعود الاتصال، ويُرفع المتغيّر وحده.
 * ledger: آخر حالة معروفة لكل خطأ لهذا الحساب (بما فيها الممسوح)، وبها يُعرف ما تغيّر.
 */
class CloudSelf(
    context: Context,
    private val sync: Sync,
    private val prefs: SharedPreferences,
    private val store: MistakeStore,
    /** وصل شيء من جهاز آخر وغيّر قائمة الجهاز */
    private val onRemoteApplied: () -> Unit,
    private val onError: (String) -> Unit,
) {
    /** سؤال المستخدم عند الدخول بحساب مختلف عن صاحب أخطاء الجهاز */
    data class Question(val count: Int, val oldEmail: String, val newEmail: String)

    private val dir = context.filesDir
    private val known = MistakeType.entries.mapTo(HashSet()) { it.name }
    private var ledger = LinkedHashMap<String, SyncDoc>()
    private var ledgerUid = ""
    private var firstRun = false
    private var suppress = false
    private var listener: ListenerRegistration? = null
    private val tried = HashMap<String, Long>()

    /** الحساب الذي تتبعه أخطاء هذا الجهاز (فارغ = لم تُزامَن قط) */
    private val owner: String get() = prefs.getString(OWNER, "").orEmpty()
    private val active: Boolean get() = sync.signedIn && owner == sync.uid

    /** هل يجوز إرسال أخطاء الجهاز باسم الحساب الحالي؟ */
    val mayShare: Boolean get() = owner.isEmpty() || owner == sync.uid

    fun question(): Question? {
        if (!sync.signedIn || mayShare) return null
        val n = store.items.value.size
        if (n == 0) { switchAccount(merge = false); return null }
        return Question(n, prefs.getString(OWNER_EMAIL, "").orEmpty(), sync.email)
    }

    /** يبدأ الاستماع (عند ظهور التطبيق أو تسجيل الدخول) */
    fun start() {
        if (!sync.signedIn) return
        if (owner.isEmpty()) claim()
        if (!active) return
        load()
        onLocalChanged()
        if (listener != null) return
        tried.clear()
        listener = sync.listenSelf(
            onDocs = { docs, fromServer -> onRemote(docs, fromServer) },
            onFail = { listener = null; onError(tr("أخطاءك لسه ماوصلتش لحسابك. افتح التطبيق تاني بعد شوية.", "لم تصل أخطاؤك إلى حسابك بعد. أعد فتح التطبيق بعد قليل.")) },
        )
    }

    fun stop() { listener?.remove(); listener = null }

    /** يُستدعى بعد كل تغيير في أخطاء الجهاز (إضافة، تصحيح، مسح، استيراد) */
    fun onLocalChanged() {
        if (suppress || owner.isEmpty()) return
        // ملف الأخطاء اترجّع أو ضاع: ننسى آخر حالة، فيتسحب كل اللي على الحساب ومايتمسحش منه حاجة
        if (store.wasRecovered) {
            SafeFile.delete(ledgerFile(owner))
            ledgerUid = ""
            tried.clear()
            store.recoveryHandled()
        }
        load()
        val changes = SelfMerge.localChanges(
            ledger, store.items.value.map { it.toDoc() }, known,
            System.currentTimeMillis(), firstRun, trustDeletions = !store.loadFailed,
        )
        if (changes.isEmpty()) return
        changes.forEach { ledger[it.id] = it }
        save()
        // في أول مرة ننتظر ما على الحساب ثم نرفع ما ليس عليه
        if (active && !firstRun) changes.forEach { upload(it) }
    }

    private fun onRemote(docs: List<SyncDoc>, fromServer: Boolean) {
        if (!active) return
        onLocalChanged()
        val incoming = SelfMerge.newerRemote(ledger, docs)
        if (incoming.isNotEmpty()) {
            incoming.forEach { ledger[it.id] = it }
            save()
            val current = store.items.value
            val next = SelfMerge.applyTo(current.map { it.toDoc() }, incoming, known).mapNotNull { it.toMistake() }
            if (next != current) {
                store.replaceAll(next, store.sessions.value)
                onRemoteApplied()
            }
        }
        if (fromServer) {
            firstRun = false
            save()
            SelfMerge.toUpload(ledger, docs, known).forEach { upload(it) }
        }
    }

    /** لا تُعاد محاولة النسخة نفسها في الجلسة ذاتها (إن رفضها الخادم) */
    private fun upload(d: SyncDoc) {
        if (tried[d.id] == d.updatedAt) return
        tried[d.id] = d.updatedAt
        sync.putSelf(d)
    }

    /** هل يعرف هذا الجهاز الخطأ (قائمًا أو ممسوحًا)؟ */
    fun knows(id: String) = store.items.value.any { it.id == id } || ledger.containsKey(id)

    private fun claim() {
        prefs.edit().putString(OWNER, sync.uid).putString(OWNER_EMAIL, sync.email).apply()
    }

    /**
     * الانتقال إلى حساب آخر. merge: تُضاف أخطاء الجهاز إلى الحساب الجديد.
     * وإلا تُحفظ جانبًا لصاحبها، وتعود إليه عند دخوله مرة أخرى.
     */
    fun switchAccount(merge: Boolean) {
        if (!sync.signedIn) return
        stop()
        suppress = true
        try {
            if (!merge) {
                SafeFile.write(park(owner), MistakeStore.encodeState(store.items.value, store.sessions.value))
                val mine = park(sync.uid)
                val (ms, ss) = if (mine.exists()) MistakeStore.decodeState(mine.readText()) else (emptyList<Mistake>() to emptyList())
                store.replaceAll(ms, ss)
                mine.delete()
            }
            if (merge && park(sync.uid).exists()) {
                // أخطاء سبق حفظها جانبًا لهذا الحساب تعود معها
                val (ms, _) = MistakeStore.decodeState(park(sync.uid).readText())
                val ids = store.items.value.mapTo(HashSet()) { it.id }
                store.addAll(ms.filter { it.id !in ids })
                park(sync.uid).delete()
            }
            ledgerUid = ""
            claim()
        } finally { suppress = false }
        start()
    }

    private fun park(uid: String) = File(dir, "parked_$uid.txt")
    private fun ledgerFile(uid: String) = File(dir, "cloud_$uid.json")

    private fun load() {
        val uid = owner
        if (ledgerUid == uid) return
        ledgerUid = uid
        ledger = LinkedHashMap()
        firstRun = true
        val f = ledgerFile(uid)
        if (!f.exists()) return
        runCatching {
            val root = JSONObject(f.readText())
            val arr = root.getJSONArray("docs")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val d = SyncDoc(
                    o.getString("id"), o.getString("word"), o.getString("text"), o.getInt("page"), o.getString("type"),
                    o.getString("note"), o.getString("group"), o.getLong("at"), o.getLong("resolved"),
                    o.getLong("updatedAt"), o.getBoolean("deleted"),
                )
                ledger[d.id] = d
            }
            firstRun = root.optBoolean("firstRun", false)
        }.onFailure { Log.e("TathbeetSync", "ledger unreadable", it); ledger = LinkedHashMap() }
    }

    private fun save() {
        val arr = JSONArray()
        ledger.values.forEach { d ->
            arr.put(
                JSONObject().put("id", d.id).put("word", d.word).put("text", d.text).put("page", d.page)
                    .put("type", d.type).put("note", d.note).put("group", d.group).put("at", d.at)
                    .put("resolved", d.resolved).put("updatedAt", d.updatedAt).put("deleted", d.deleted),
            )
        }
        val f = ledgerFile(ledgerUid)
        runCatching { SafeFile.write(f, JSONObject().put("firstRun", firstRun).put("docs", arr).toString()) }
    }

    private fun Mistake.toDoc() = SyncDoc(id, wordKey, wordText, page, type.name, note, group, createdAt, resolvedAt)

    private fun SyncDoc.toMistake(): Mistake? = MistakeType.entries.firstOrNull { it.name == type }?.let {
        Mistake(id, word, text, page, it, note, at, group, "", resolved)
    }

    private companion object {
        const val OWNER = "syncOwner"
        const val OWNER_EMAIL = "syncOwnerEmail"
    }
}
