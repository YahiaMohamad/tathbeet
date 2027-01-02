package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MarksTest {
    private fun w(i: Int, end: Boolean = false) = Word("2:6:$i", 2, 6, i, "", "", 3, 1, end)
    private fun m(key: String, group: String) = Mistake("id$key", key, "", 3, MistakeType.FORGOT_WORD, "", 1L, group)

    @Test fun groupIsOneRun() {
        val words = (1..5).map { w(it, end = it == 3) }
        val by = listOf("2:6:1", "2:6:2", "2:6:4").associateWith { listOf(m(it, "g1")) }
        val runs = markRuns(words) { markKey(it, by[it.key], false, null) }
        assertEquals(listOf(MarkRun("g:g1", listOf("2:6:1", "2:6:2", "2:6:3", "2:6:4"))), runs)
    }

    @Test fun separateMistakesStaySeparate() {
        val by = listOf("2:6:1", "2:6:2").associateWith { listOf(m(it, "")) }
        assertEquals(2, markRuns(listOf(w(1), w(2))) { markKey(it, by[it.key], false, null) }.size)
    }
}
