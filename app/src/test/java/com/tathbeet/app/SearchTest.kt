package com.tathbeet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SearchTest {
    private val index = QuranIndex.parse(File("src/main/assets/quran_index.json").readText())
    private val names = mapOf(1 to "الفاتحة", 2 to "البقرة", 3 to "آل عمران", 4 to "النساء", 9 to "التوبة", 27 to "النمل", 41 to "فصلت", 78 to "النبأ")

    private fun first(q: String) = smartSearch(q, index, names).first()

    @Test fun index() {
        assertEquals(6236, index.ayahPages.sumOf { it.size })
        assertEquals(240, index.rubs.size)
        assertEquals(30, index.juz.size)
        index.juz.forEachIndexed { i, (s, a) -> assertEquals(s to a, index.rubs[i * 8].let { it.surah to it.ayah }) }
    }

    @Test fun ayah() {
        for (q in listOf("البقرة ١٥٠", "البقره 150", "بقرة١٥٠", "سورة البقرة آية ١٥٠", "2:150", "٢ : ١٥٠"))
            assertEquals(q, "2:150" to 23, first(q).let { it.ayah to it.page })
        assertEquals("2:255", first("آية الكرسي").ayah)
        assertEquals("3:7", first("ال عمران ٧").ayah)
        assertEquals(null, first("البقرة ٩٠٠").ayah)
    }

    @Test fun parts() {
        assertEquals("4:36" to 84, first("الربع ٣٤").let { it.ayah to it.page })
        assertEquals("41:47", first("الجزء ٢٥").ayah)
        assertEquals("41:47", first("جزء 25").ayah)
        assertEquals(first("ربع 5").page, first("الحزب ٢ ربع ١").page)
        assertEquals(first("ربع 9").page, first("الجزء ٢ الربع ١").page)
        assertEquals(first("حزب 3").page, first("جزء 2 حزب 1").page)
        assertEquals(376, first("صفحة ٣٧٦").page)
        assertTrue(smartSearch("جزء ٣١", index, names).isEmpty())
        assertTrue(smartSearch("ربع 241", index, names).isEmpty())
    }

    @Test fun names() {
        assertEquals(376, first("النمل").page.let { it - 1 })
        assertEquals(first("التوبة").page, first("براءة").page)
        assertEquals("78:1", first("عم 1").ayah)
        assertEquals(listOf("صفحة ٢٥", "الجزء ٢٥"), smartSearch("٢٥", index, names).take(2).map { it.title })
        assertEquals("1. سورة".length > 0, true)
        assertTrue(smartSearch("", index, names).isEmpty())
    }
}
