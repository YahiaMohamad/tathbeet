package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateRulesTest {
    private fun r(build: Int) = Updater.Release(build, "u", 1)
    private val sha = "a".repeat(64)

    @Test fun picksTheHigherNumberOnlyWhenNewer() {
        assertEquals(72, UpdateRules.pick(r(70), r(72), 68)!!.build)
        assertEquals(74, UpdateRules.pick(r(74), r(72), 68)!!.build)
        assertNull(UpdateRules.pick(r(68), null, 68))
        // قفل المفتاح بعد نسخة تجريبية: مايرجّعش لأقدم
        assertNull(UpdateRules.pick(r(70), null, 72))
    }

    @Test fun trialMustComeFromOurRepo() {
        val url = "https://github.com/YahiaMohamad/tathbeet/releases/download/test-72/tathbeet.apk"
        assertEquals(72, UpdateRules.parseTrial("""{"versionCode":72,"apkUrl":"$url","sha256":"$sha","sizeBytes":5}""")!!.build)
        assertNull(UpdateRules.parseTrial("""{"versionCode":72,"apkUrl":"https://example.com/a.apk","sha256":"$sha"}"""))
        assertNull(UpdateRules.parseTrial("""{"versionCode":72,"apkUrl":"$url","sha256":""}"""))
        assertNull(UpdateRules.parseTrial("not json"))
    }
}
