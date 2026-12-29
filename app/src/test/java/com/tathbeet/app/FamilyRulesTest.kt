package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FamilyRulesTest {
    private val sha = "a".repeat(64)
    private val latest = FamilyVersion(20, "https://github.com/YahiaMohamad/mashhood/releases/download/build-20/mashhood.apk", sha, 5)

    @Test fun buttonStates() {
        assertEquals(CardState.INSTALL, FamilyRules.state(null, latest))
        assertEquals(CardState.INSTALL, FamilyRules.state(null, null))
        assertEquals(CardState.UPDATE, FamilyRules.state(19, latest))
        assertEquals(CardState.OPEN, FamilyRules.state(20, latest))
        assertEquals(CardState.OPEN, FamilyRules.state(21, latest))
        assertEquals(CardState.OPEN, FamilyRules.state(1, null))
    }

    @Test fun wrongHashOrPackageIsRejected() {
        val id = "com.mashhood.app"
        assertTrue(FamilyRules.accept(sha.uppercase(), sha, id, id))
        assertFalse(FamilyRules.accept("b".repeat(64), sha, id, id))
        assertFalse(FamilyRules.accept(sha, sha, "com.other.app", id))
        assertFalse(FamilyRules.accept(sha, sha, null, id))
        assertFalse(FamilyRules.accept("", "", id, id))
    }

    @Test fun onlyOurGithubIsAllowed() {
        assertTrue(FamilyRules.allowedUrl(latest.url))
        assertFalse(FamilyRules.allowedUrl("https://github.com/SomeoneElse/x.apk"))
        assertFalse(FamilyRules.allowedUrl("http://github.com/YahiaMohamad/x.apk"))
        assertFalse(FamilyRules.allowedUrl("https://github.com.evil.com/YahiaMohamad/x.apk"))
    }

    @Test fun parsesVersionsAndSkipsBadEntries() {
        val map = FamilyRules.parse("""{"a":{"versionCode":3,"url":"u","sha256":"s","size":9},"b":{"url":"u"},"c":1}""")
        assertEquals(setOf("a"), map.keys)
        assertEquals(3L, map.getValue("a").versionCode)
    }

    @Test fun hashesAFile() {
        val f = File.createTempFile("apk", null).apply { writeText("abc"); deleteOnExit() }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", FamilyRules.sha256(f))
    }
}
