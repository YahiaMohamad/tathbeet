package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MushafStateTest {
    @Test fun states() {
        assertEquals(MushafState.None, mushafState(0, false))
        assertEquals(MushafState.Running(0), mushafState(0, true))
        assertEquals(MushafState.Running(420), mushafState(420, true))
        assertEquals(MushafState.Partial(420), mushafState(420, false))
        assertEquals(MushafState.Complete, mushafState(604, false))
        assertEquals(MushafState.Complete, mushafState(604, true))
    }

    @Test fun pageNeedsBothFiles() {
        val root = Files.createTempDirectory("mushaf").toFile()
        File(root, "fonts").mkdirs()
        assertFalse(pageOnDisk(root, 1))
        File(root, "page_1.json").writeText("{}")
        assertFalse(pageOnDisk(root, 1))
        File(root, "fonts/p1.ttf").writeBytes(ByteArray(1000))
        assertFalse(pageOnDisk(root, 1))
        File(root, "fonts/p1.ttf").writeBytes(ByteArray(1001))
        assertTrue(pageOnDisk(root, 1))
        File(root, "page_1.json").writeText("")
        assertFalse(pageOnDisk(root, 1))
        root.deleteRecursively()
    }
}
