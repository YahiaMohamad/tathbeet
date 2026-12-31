@file:OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)

package com.tathbeet.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ar-rEG-ldrtl-w360dp-h760dp-xxhdpi", application = Application::class)
class AdCaptureTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val data = File(System.getProperty("tathbeet.data").orEmpty().ifEmpty { "none" })
    private val rects = JSONObject()
    private lateinit var vm: AppViewModel

    private fun settle() = repeat(8) { Thread.sleep(150); rule.waitForIdle() }
    private fun shot(name: String) {
        settle()
        captureScreenRoboImage("build/shots/ad/$name.png")
        File("build/shots/ad/rects.json").writeText(rects.toString())
    }
    private fun put(name: String, r: Rect) { rects.put(name, JSONArray(listOf(r.left, r.top, r.right, r.bottom))) }
    private fun mark(name: String, node: SemanticsNodeInteraction) {
        runCatching { put(name, node.fetchSemanticsNode().boundsInRoot) }
    }
    private fun text(t: String) = rule.onAllNodesWithText(t, useUnmergedTree = true).onFirst()
    private fun tab(s: String) { rule.onNodeWithTag("tab_$s").performClick(); settle() }

    private fun page() = rule.onNodeWithTag("page")
    private fun pageOrigin() = page().fetchSemanticsNode().boundsInRoot.topLeft
    private fun center(key: String): Offset {
        val a = rects.getJSONArray("w_$key")
        return Offset(((a.getDouble(0) + a.getDouble(2)) / 2).toFloat(), ((a.getDouble(1) + a.getDouble(3)) / 2).toFloat())
    }
    private fun down(key: String) {
        val p = center(key) - pageOrigin()
        page().performTouchInput { down(p) }
        rule.mainClock.advanceTimeBy(900)
        rule.waitForIdle()
    }
    private fun move(key: String) {
        val p = center(key) - pageOrigin()
        page().performTouchInput { moveTo(p) }
        rule.waitForIdle()
    }
    private fun up() { page().performTouchInput { up() }; settle() }

    @Test fun capture() {
        File("build/shots/ad").mkdirs()
        // أيقونة التطبيق
        val ic = app.getDrawable(R.mipmap.ic_launcher)!!
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        ic.setBounds(0, 0, 512, 512); ic.draw(Canvas(bmp))
        File("build/shots/ad/icon.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
            .putBoolean("onboarded", true).putInt("page", 3).putInt("themeMode", 1).commit()
        if (data.isDirectory) data.copyRecursively(File(app.filesDir, "mushaf_v1"), overwrite = true)
        vm = AppViewModel(app)
        vm.profiles.update { it.copy(roleChosen = true, student = true) }
        rule.setContent { AppRoot(vm) }
        rule.waitForIdle()
        val skip = rule.onAllNodesWithText("تخطّي (مصحفي بس)")
        if (skip.fetchSemanticsNodes().isNotEmpty()) skip.onFirst().performClick()
        settle(); settle()

        val words = runBlocking { vm.repo.page(3) }.words
        val info = JSONArray()
        words.forEach { w ->
            val n = rule.onAllNodesWithText(if (w.glyph.isNotEmpty()) w.glyph else w.text, useUnmergedTree = true).fetchSemanticsNodes()
            if (n.isNotEmpty()) put("w_${w.key}", n.first().boundsInRoot)
            info.put(JSONObject().put("key", w.key).put("line", w.line).put("text", w.text).put("end", w.isEnd))
        }
        File("build/shots/ad/words.json").writeText(info.toString())
        put("page", page().fetchSemanticsNode().boundsInRoot)
        shot("p_clean")

        val byLine = words.filter { !it.isEnd }.groupBy { it.line }
        val lines = byLine.keys.sorted()

        // ضغطة مطوّلة على كلمة
        val one = byLine.getValue(lines[5]).let { it[it.size / 2] }
        rects.put("one", one.key)
        down(one.key); shot("lp_down"); up()
        shot("sheet_none")
        listOf("نسيان كلمة" to "forgot", "إبدال كلمة" to "sub", "خطأ في التشكيل أو التجويد" to "tash").forEach { (label, id) ->
            text(label).performClick(); settle()
            listOf("نسيان كلمة" to "forgot", "إبدال كلمة" to "sub", "خطأ في التشكيل أو التجويد" to "tash").forEach { (l, i) -> mark("t_$i", text(l)) }
            shot("sheet_$id")
        }
        text("نسيان كلمة").performClick(); settle()
        mark("save", text("سجّل الخطأ"))
        shot("sheet_forgot2")
        text("سجّل الخطأ").performClick(); settle(); Thread.sleep(500)
        shot("p_one")

        // سحب على كذا كلمة
        val row = byLine.getValue(lines[9])
        val span = row.drop(1).take(4)
        rects.put("span", JSONArray(span.map { it.key }))
        down(span[0].key); shot("drag1")
        for (i in 1 until span.size) { move(span[i].key); shot("drag${i + 1}") }
        up()
        shot("sheet_multi")
        text("ترك الوقف اللازم").assertExists()
        text("التعثّر في وسط الآية").performClick(); settle()
        mark("t_stuck", text("التعثّر في وسط الآية"))
        mark("save_multi", text("سجّل الخطأ"))
        shot("sheet_multi_sel")
        text("سجّل الخطأ").performClick(); settle()
        shot("p_multi")

        // ألوان أكتر
        fun add(line: Int, i: Int, t: MistakeType, note: String = "") {
            val l = byLine.getValue(lines[line]); val w = l[i.coerceAtMost(l.size - 1)]
            vm.addMistakes(listOf(w to 3), t, note); settle()
        }
        add(1, 2, MistakeType.SUBSTITUTED_WORD, "قال: صدورهم")
        add(3, 4, MistakeType.TASHKEEL)
        add(7, 1, MistakeType.ADDED_WORD)
        add(12, 3, MistakeType.FORGOT_AYAH_START)
        shot("p_colors")

        // تفاصيل كلمة وتصحيحها
        page().performTouchInput { click(center(one.key) - pageOrigin()) }
        settle()
        mark("resolve", rule.onNodeWithContentDescription("اتصحّح"))
        shot("detail")
        rule.onNodeWithContentDescription("اتصحّح").performClick(); settle()
        rule.mainClock.advanceTimeBy(1500); settle()
        shot("p_resolved")

        // تاب الأخطاء
        tab("list"); shot("list")

        // المتابعة: أخطاء في كذا سورة وجلسات تسميع
        fun other(s: Int, a: Int, p: Int, i: Int, t: MistakeType) {
            vm.addMistakes(listOf(Word("$s:$a:$i", s, a, i, "", "ٱلَّذِينَ", p, 1, false) to p), t, "")
        }
        repeat(5) { other(3, 10 + it, 51, 2, MistakeType.FORGOT_WORD) }
        repeat(3) { other(18, 10 + it, 295, 2, MistakeType.SUBSTITUTED_WORD) }
        repeat(2) { other(36, 10 + it, 441, 2, MistakeType.TASHKEEL) }
        settle()
        vm.allMistakes.value.filter { it.page != 3 }.take(4).forEach { vm.resolveMistake(it) }
        val storeFor = AppViewModel::class.java.getDeclaredMethod("storeFor", String::class.java).apply { isAccessible = true }
        val selfKey = vm.profiles.state.value.current
        val store = storeFor.invoke(vm, selfKey) as MistakeStore
        val now = System.currentTimeMillis()
        listOf(Triple(6, listOf(3, 4), 3), Triple(4, listOf(51, 52), 2), Triple(2, listOf(295), 1)).forEachIndexed { i, (n, pages, days) ->
            val start = now - days * 86_400_000L
            store.addSession(Session("demo$i", start, start + (18 + i * 4) * 60_000L, pages, n, i + 1))
        }
        tab("dashboard"); settle()
        mark("types", text("أنواع الأخطاء"))
        shot("follow_top")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("السور (الأكتر أخطاء في الصفحة الأول)"))
        settle()
        rule.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.35f, durationMillis = 600) }
        settle()
        mark("surahs", text("السور (الأكتر أخطاء في الصفحة الأول)"))
        shot("follow_surahs")

        // الشيخ والطلاب
        tab("accounts")
        mark("add_teacher", text("ضيف شيخ"))
        mark("chip_student", text("أحفظ عند شيخ"))
        shot("people")
        // الإعدادات: المصحف
        tab("main")
        rule.onNodeWithTag("settings").performClick(); settle()
        val f = AppViewModel::class.java.getDeclaredField("downloadedPages\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        rule.runOnUiThread { (f.get(vm) as androidx.compose.runtime.MutableIntState).intValue = 0 }
        settle()
        mark("download", text("نزّل المصحف كله"))
        shot("settings_none")
        @Suppress("UNCHECKED_CAST")
        rule.runOnUiThread { (f.get(vm) as androidx.compose.runtime.MutableIntState).intValue = QuranRepository.PAGE_COUNT }
        settle()
        mark("complete", text("المصحف كله على موبايلك ✓"))
        shot("settings_done")

        // حوار ضيف شيخ في الآخر (مؤشر الكتابة مابيخليش الشاشة تسكت)
        rule.onNodeWithContentDescription("رجوع").performClick(); settle()
        tab("accounts")
        rule.mainClock.autoAdvance = false
        text("ضيف شيخ").performClick()
        repeat(60) { rule.mainClock.advanceTimeByFrame() }
        mark("email_field", text("إيميل جوجل للشيخ"))
        File("build/shots/ad/rects.json").writeText(rects.toString())
        captureScreenRoboImage("build/shots/ad/add_teacher.png")
    }
}
