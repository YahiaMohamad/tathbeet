package com.tathbeet.app

/**
 * منطق دمج أخطاء «مصحفي» بين الأجهزة، بلا أي اعتماد على أندرويد ليسهل اختباره.
 * الشكل نفسه في Firestore: users/{uid}/mistakes/{id} (متفق عليه مع تطبيق «مشهود»).
 */
data class SyncDoc(
    val id: String,
    val word: String,
    val text: String,
    val page: Int,
    val type: String,
    val note: String,
    val group: String,
    val at: Long,
    val resolved: Long,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
) {
    fun sameContent(o: SyncDoc) = word == o.word && text == o.text && page == o.page && type == o.type &&
        note == o.note && group == o.group && at == o.at && resolved == o.resolved
}

object SelfMerge {
    /**
     * ما تغيّر على الجهاز منذ آخر حالة معروفة (ledger)، مختومًا بوقت التعديل.
     * firstRun: أول رفع للحساب، فيُختم الخطأ بآخر وقت عُدّل فيه فعلًا حتى لا يغلب ما هو أحدث على الحساب.
     * trustDeletions: false إن تعذّرت قراءة ملف الجهاز، حتى لا يُفهم النقص على أنه مسح.
     * الأنواع التي لا تعرفها هذه النسخة لا تُمسح أبدًا.
     */
    fun localChanges(
        ledger: Map<String, SyncDoc>, local: List<SyncDoc>, knownTypes: Set<String>,
        now: Long, firstRun: Boolean, trustDeletions: Boolean = true,
    ): List<SyncDoc> {
        val out = ArrayList<SyncDoc>()
        for (m in local) {
            val old = ledger[m.id]
            if (old == null) {
                out += m.copy(updatedAt = if (firstRun) maxOf(m.at, m.resolved, 1L) else now, deleted = false)
            } else if (old.deleted || !old.sameContent(m)) {
                out += m.copy(updatedAt = maxOf(now, old.updatedAt + 1), deleted = false)
            }
        }
        if (trustDeletions) {
            val present = local.mapTo(HashSet()) { it.id }
            for (old in ledger.values) {
                if (!old.deleted && old.type in knownTypes && old.id !in present) {
                    out += old.copy(deleted = true, updatedAt = maxOf(now, old.updatedAt + 1))
                }
            }
        }
        return out
    }

    /** ما على الحساب أحدث مما على الجهاز (الأحدث في updatedAt يمشي) */
    fun newerRemote(ledger: Map<String, SyncDoc>, remote: List<SyncDoc>): List<SyncDoc> =
        remote.filter { r -> ledger[r.id].let { it == null || r.updatedAt > it.updatedAt } }

    /** ما على الجهاز ولم يصل الحساب بعد */
    fun toUpload(ledger: Map<String, SyncDoc>, remote: List<SyncDoc>, knownTypes: Set<String>): List<SyncDoc> {
        val there = remote.associateBy { it.id }
        return ledger.values.filter { d -> d.type in knownTypes && there[d.id].let { it == null || d.updatedAt > it.updatedAt } }
    }

    /** تطبيق ما ورد على قائمة الجهاز مع الحفاظ على ترتيبها */
    fun applyTo(local: List<SyncDoc>, incoming: List<SyncDoc>, knownTypes: Set<String>): List<SyncDoc> {
        val map = LinkedHashMap<String, SyncDoc>()
        local.forEach { map[it.id] = it }
        for (d in incoming) {
            if (d.deleted || d.type !in knownTypes) map.remove(d.id) else map[d.id] = d
        }
        return map.values.toList()
    }
}
