package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfMergeTest {
    private val known = setOf("FORGOT_WORD", "TASHKEEL")

    private fun doc(id: String, note: String = "", resolved: Long = 0, type: String = "FORGOT_WORD") =
        SyncDoc(id, "6:2:1", "word", 128, type, note, "", at = 100, resolved = resolved)

    /** جهاز مبسَّط وحساب مشترك يطبّق قاعدة «لا تُقبل كتابة أقدم» */
    private class Cloud {
        val docs = LinkedHashMap<String, SyncDoc>()
        fun put(d: SyncDoc) { val old = docs[d.id]; if (old == null || d.updatedAt >= old.updatedAt) docs[d.id] = d }
    }

    private inner class Device(var local: List<SyncDoc> = emptyList()) {
        val ledger = LinkedHashMap<String, SyncDoc>()
        var firstRun = true
        fun stamp(now: Long) = SelfMerge.localChanges(ledger, local, known, now, firstRun).forEach { ledger[it.id] = it }
        fun sync(cloud: Cloud, now: Long) {
            stamp(now)
            val remote = cloud.docs.values.toList()
            val incoming = SelfMerge.newerRemote(ledger, remote)
            incoming.forEach { ledger[it.id] = it }
            local = SelfMerge.applyTo(local, incoming, known)
            SelfMerge.toUpload(ledger, remote, known).forEach { cloud.put(it) }
            firstRun = false
        }
    }

    @Test fun firstUploadMergesBothSidesWithoutDuplicates() {
        val cloud = Cloud()
        val a = Device(listOf(doc("1"), doc("2")))
        val b = Device(listOf(doc("2"), doc("3")))
        a.sync(cloud, 1000); b.sync(cloud, 2000); a.sync(cloud, 3000)
        assertEquals(setOf("1", "2", "3"), a.local.map { it.id }.toSet())
        assertEquals(setOf("1", "2", "3"), b.local.map { it.id }.toSet())
        assertEquals(3, a.local.size)
        assertEquals(3, cloud.docs.size)
    }

    @Test fun firstUploadDoesNotOverrideNewerCloudState() {
        val cloud = Cloud()
        cloud.put(doc("1", resolved = 500).copy(updatedAt = 500))
        cloud.put(doc("2").copy(deleted = true, updatedAt = 600))
        val old = Device(listOf(doc("1"), doc("2")))
        old.sync(cloud, 9000)
        assertEquals(listOf("1"), old.local.map { it.id })
        assertEquals(500L, old.local[0].resolved)
        assertTrue(cloud.docs["2"]!!.deleted)
    }

    @Test fun sameMistakeEditedOnTwoDevicesNewestWins() {
        val cloud = Cloud()
        val a = Device(listOf(doc("1"))); val b = Device()
        a.sync(cloud, 1000); b.sync(cloud, 1100)
        a.local = listOf(doc("1", note = "A")); a.stamp(2000)
        b.local = listOf(doc("1", note = "B")); b.stamp(3000)
        // الأحدث يصل أولًا ثم يصل الأقدم متأخرًا
        b.sync(cloud, 4000); a.sync(cloud, 5000); b.sync(cloud, 6000)
        assertEquals("B", a.local[0].note)
        assertEquals("B", b.local[0].note)
        assertEquals("B", cloud.docs["1"]!!.note)
    }

    @Test fun deleteThenLaterEditRestores() {
        val cloud = Cloud()
        val a = Device(listOf(doc("1"))); val b = Device()
        a.sync(cloud, 1000); b.sync(cloud, 1100)
        a.local = emptyList(); a.stamp(2000)
        b.local = listOf(doc("1", resolved = 2500)); b.stamp(2500)
        a.sync(cloud, 3000); b.sync(cloud, 3100); a.sync(cloud, 3200)
        assertEquals(2500L, a.local.single().resolved)
        assertTrue(!cloud.docs["1"]!!.deleted)
    }

    @Test fun editThenLaterDeleteStaysDeleted() {
        val cloud = Cloud()
        val a = Device(listOf(doc("1"))); val b = Device()
        a.sync(cloud, 1000); b.sync(cloud, 1100)
        b.local = listOf(doc("1", note = "B")); b.stamp(2000)
        a.local = emptyList(); a.stamp(2500)
        b.sync(cloud, 3000); a.sync(cloud, 3100); b.sync(cloud, 3200)
        assertTrue(a.local.isEmpty())
        assertTrue(b.local.isEmpty())
        assertTrue(cloud.docs["1"]!!.deleted)
    }

    @Test fun unknownTypeIsKeptAndNeverDeleted() {
        val cloud = Cloud()
        cloud.put(doc("9", type = "NEW_TYPE").copy(updatedAt = 50))
        val a = Device(listOf(doc("1")))
        a.sync(cloud, 1000); a.sync(cloud, 2000)
        a.local = emptyList(); a.sync(cloud, 3000)
        assertEquals("NEW_TYPE", cloud.docs["9"]!!.type)
        assertTrue(!cloud.docs["9"]!!.deleted)
        assertTrue(cloud.docs["1"]!!.deleted)
    }

    @Test fun unreadableFileDoesNotDeleteAnything() {
        val ledger = mapOf("1" to doc("1").copy(updatedAt = 100))
        assertTrue(SelfMerge.localChanges(ledger, emptyList(), known, 1000, false, trustDeletions = false).isEmpty())
    }
}
