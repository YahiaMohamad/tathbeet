package com.tathbeet.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MushafStateTest {
    private val font = byteArrayOf(0, 1, 0, 0) + ByteArray(2000)

    @Test fun pageNeedsBothFiles() {
        val root = Files.createTempDirectory("mushaf").toFile()
        File(root, "fonts").mkdirs()
        assertFalse(pageOnDisk(root, 1))
        File(root, "page_1.json").writeText("{}")
        assertFalse(pageOnDisk(root, 1))
        File(root, "fonts/p1.ttf").writeBytes(font.copyOf(900))
        assertFalse(pageOnDisk(root, 1))
        File(root, "fonts/p1.ttf").writeBytes(font)
        assertTrue(pageOnDisk(root, 1))
        File(root, "page_1.json").writeText("")
        assertFalse(pageOnDisk(root, 1))
        root.deleteRecursively()
    }

    @Test fun wifiLoginPageIsNotAFont() {
        assertFalse(looksLikeFont("<!DOCTYPE html><html>".repeat(100).toByteArray()))
        assertTrue(looksLikeFont(font))
        assertTrue(looksLikeFont("OTTO1234".toByteArray()))
        assertFalse(looksLikeFont(ByteArray(2)))
    }
}
