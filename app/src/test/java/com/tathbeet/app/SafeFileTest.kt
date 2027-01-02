package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SafeFileTest {
    private val dir = Files.createTempDirectory("safe").toFile()
    private val f = File(dir, "a.json")
    private fun parse(s: String): String { require(s.endsWith("}")); return s }

    @Test fun cutFileComesBackFromBackup() {
        SafeFile.write(f, "{1}")
        SafeFile.write(f, "{2}")
        f.writeText("{2")
        val (value, result) = SafeFile.read(f, ::parse)
        assertEquals("{1}", value)
        assertEquals(SafeFile.Result.RECOVERED, result)
        assertEquals("{1}", f.readText())
        assertEquals("{2", File(f.path + ".corrupt").readText())
        assertTrue(SafeFile.recovered(f).exists())
    }

    @Test fun cutFileWithoutBackupIsKeptAside() {
        f.writeText("{1")
        val (value, result) = SafeFile.read(f, ::parse)
        assertNull(value)
        assertEquals(SafeFile.Result.LOST, result)
        SafeFile.write(f, "{new}")
        assertEquals("{1", File(f.path + ".corrupt").readText())
    }

    @Test fun missingIsNotALoss() {
        assertEquals(SafeFile.Result.MISSING, SafeFile.read(f, ::parse).second)
    }
}
