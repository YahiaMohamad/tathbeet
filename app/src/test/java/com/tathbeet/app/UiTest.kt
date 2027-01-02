package com.tathbeet.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ar-rEG-ldrtl-w360dp-h760dp-xhdpi", application = Application::class)
class UiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    // صفحات وخطوط المصحف بتتحط من برّه (TATHBEET_DATA) عشان اللقطات
    private val data = File(System.getProperty("tathbeet.data").orEmpty().ifEmpty { "none" })

    private fun start(theme: Int = 1, mistakes: Boolean = true, page: Int = 3): AppViewModel {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
            .putBoolean("onboarded", true).putBoolean("mushafGate", false).putBoolean("styleAsked", true).putBoolean("formal", false).putInt("page", page).putInt("themeMode", theme).commit()
        File(app.filesDir, "profiles.json").delete()
        if (data.isDirectory) data.copyRecursively(File(app.filesDir, "mushaf_v1"), overwrite = true)
        val vm = AppViewModel(app)
        vm.profiles.update { it.copy(roleChosen = true, student = true) }
        if (mistakes && vm.visible.value.isEmpty()) {
            // نص الكلمة من الصفحة نفسها لو متاحة، عشان اللقطات تبقى زي الحقيقة
            fun w(key: String, text: String) = (if (data.isDirectory) runBlocking { vm.repo.page(3) }.words.find { it.key == key } else null)
                .let { it ?: key.split(':').map { n -> n.toInt() }.let { k -> Word(key, k[0], k[1], k[2], "", text, 3, 1, false) } } to 3
            vm.addMistakes(listOf(w("2:6:3", "كَفَرُوا۟")), MistakeType.FORGOT_WORD, "")
            vm.addMistakes(listOf(w("2:10:2", "قُلُوبِهِم")), MistakeType.SUBSTITUTED_WORD, "قال: صدورهم")
            vm.addMistakes(listOf(w("2:14:5", "ءَامَنُوا۟")), MistakeType.TASHKEEL, "")
        }
        rule.setContent { AppRoot(vm) }
        rule.waitForIdle()
        val skip = rule.onAllNodesWithText("تخطّي (مصحفي بس)")
        if (skip.fetchSemanticsNodes().isNotEmpty()) skip.onFirst().performClick()
        settle()
        return vm
    }

    private fun settle() = repeat(8) { Thread.sleep(150); rule.waitForIdle() }
    private fun shot(name: String) { settle(); rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/$name.png") }
    private fun left(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.left
    private fun tab(screen: String) = rule.onNodeWithTag("tab_$screen").performClick()

    @Test fun settingsAndFeedbackOnEveryTab() {
        start()
        for (screen in listOf("main", "list", "dashboard", "accounts")) {
            tab(screen); settle()
            rule.onNodeWithTag("feedback").assertIsDisplayed()
            rule.onNodeWithTag("settings").assertIsDisplayed()
            assertTrue("⚙️ هو الأخير (شمال)", left("settings") < left("feedback"))
            assertEquals(96f, rule.onNodeWithTag("settings").fetchSemanticsNode().boundsInRoot.width, 1f)
            // من أي تاب: الإعدادات بدوسة، وتطبيقاتنا بدوستين
            rule.onNodeWithTag("settings").performClick(); settle()
            rule.onNodeWithText("تطبيقاتنا").assertIsDisplayed()
            rule.onNodeWithTag("settings").assertDoesNotExist()
            rule.onNodeWithTag("feedback").assertIsDisplayed()
            rule.onNodeWithContentDescription("رجوع").performClick(); settle()
        }
        rule.onNodeWithTag("feedback").performClick(); settle()
        rule.onNodeWithText("ابعت").assertExists()
        rule.onNodeWithTag("feedback").assertDoesNotExist()
    }

    @Test fun backGoesOneStep() {
        start()
        fun pressBack() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; settle() }
        tab("dashboard"); settle()
        rule.onNodeWithTag("settings").performClick(); settle()
        rule.onNodeWithText("عن الناشر").performScrollTo().performClick(); settle()
        pressBack(); rule.onNodeWithText("تطبيقاتنا").assertExists()
        pressBack(); rule.onNodeWithTag("tab_dashboard").assertIsSelected()
        pressBack(); rule.onNodeWithTag("tab_main").assertIsSelected()
    }

    @Test fun tappingEmptyPageHidesBars() {
        start(mistakes = false)
        fun page() = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot
        fun tap() { rule.onNodeWithTag("page").performTouchInput { click(bottomCenter.copy(y = bottom - 2f)) }; settle() }
        val before = page()
        shot("1a-bars")
        tap()
        rule.onNodeWithTag("settings").assertDoesNotExist()
        assertEquals("الصفحة اتحركت لما الشريطين اختفوا", before, page())
        shot("1b-no-bars")
        tap()
        rule.onNodeWithTag("settings").assertIsDisplayed()
        assertEquals(before, page())
    }

    @Test fun newInstallWaitsForMushaf() {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().clear().putBoolean("onboarded", true).commit()
        val vm = AppViewModel(app)
        assertTrue(vm.needMushaf)
        vm.profiles.update { it.copy(roleChosen = true) }
        rule.setContent { MushafGate(vm, download = {}) }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("mushafGate").assertExists()
        shot("17-mushaf-gate")
    }

    @Test fun mushafStyles() {
        val vm = start(mistakes = false)
        fun page() = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot
        val before = page()
        for (style in MushafStyle.ALL) {
            rule.runOnUiThread { vm.chooseMushafStyle(style.id) }; settle()
            assertEquals(before, page())
            shot("18-style-${style.id}")
        }
        rule.runOnUiThread { vm.chooseMushafStyle(0) }
    }

    @Test fun newInstallPicksStyle() {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().clear().putBoolean("onboarded", true).commit()
        if (data.isDirectory) data.copyRecursively(File(app.filesDir, "mushaf_v1"), overwrite = true)
        File(app.filesDir, "mushaf_v1").deleteRecursively()
        val vm = AppViewModel(app)
        assertTrue(vm.askStyle)
        if (data.isDirectory) data.copyRecursively(File(app.filesDir, "mushaf_v1"), overwrite = true)
        rule.setContent { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) { TathbeetTheme(1) { StylePicker(vm, onDone = { vm.styleChosen() }, download = {}) } } }
        settle()
        rule.onNodeWithTag("style_1").performClick(); settle()
        assertEquals(1, vm.mushafStyle)
        shot("19-style-picker")
        rule.onNodeWithText("تمام، الشكل ده").performClick()
        assertEquals(false, vm.askStyle)
    }

    @Test fun newInstallPicksRegister() {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().clear().putBoolean("mushafGate", false).commit()
        File(app.filesDir, "profiles.json").delete()
        val vm = AppViewModel(app)
        assertTrue(vm.askRegister)
        rule.setContent { AppRoot(vm) }
        settle()
        rule.onNodeWithText("تحب نكلّمك إزاي؟").assertExists()
        shot("21-register")
        rule.onNodeWithText("عربية فصحى").performClick(); settle()
        assertTrue(Lang.formal)
        assertEquals(false, vm.askRegister)
        shot("22-intro-formal")
        Lang.formal = false
    }

    @Test fun formalSettings() {
        val vm = start()
        rule.runOnUiThread { vm.chooseFormal(true) }; settle()
        rule.onNodeWithTag("settings").performClick(); settle()
        rule.onNodeWithText("أرسل رأيك").assertExists()
        shot("23-settings-formal")
        rule.onNodeWithText("عامية").performScrollTo().performClick(); settle()
        assertEquals(false, Lang.formal)
    }

    /** صفحة ٣٧٦: آخر الشعراء ومربع سورة النمل */
    @Test fun purpleHeader() {
        val vm = start(mistakes = false, page = 376)
        rule.runOnUiThread { vm.chooseMushafStyle(MushafStyle.PURPLE.id) }; settle()
        shot("24-page-376")
        rule.runOnUiThread { vm.chooseMushafStyle(0) }
    }

    /** الإطار لازم يفضل في الفول سكرين */
    @Test fun frameStaysInFullScreen() {
        val vm = start(mistakes = false)
        rule.runOnUiThread { vm.chooseMushafStyle(MushafStyle.PURPLE.id) }; settle()
        shot("28-purple-bars")
        rule.onNodeWithTag("page").performTouchInput { click(bottomCenter.copy(y = bottom - 2f)) }; settle()
        rule.onNodeWithTag("settings").assertDoesNotExist()
        shot("29-purple-full")
        rule.runOnUiThread { vm.chooseMushafStyle(0) }
    }

    /** خطأ واحد على كذا كلمة = كتلة واحدة */
    @Test fun groupedMarkIsOneBlock() {
        val vm = start(mistakes = false)
        val words = runBlocking { runCatching { vm.repo.page(3).words }.getOrDefault(emptyList()) }
            .filter { it.surah == 2 && it.ayah == 7 && !it.isEnd }
        if (words.size < 4) return
        rule.runOnUiThread { vm.addMistakes(words.take(5).map { it to 3 }, MistakeType.FORGOT_WORD, "") }; settle()
        shot("30-one-block")
        // والسحب على كلمات السطر الرابع وأنت لسه ضاغط
        val page = rule.onNodeWithTag("page")
        page.performTouchInput { down(androidx.compose.ui.geometry.Offset(width * 0.93f, 305f)) }
        rule.mainClock.advanceTimeBy(900); rule.waitForIdle()
        page.performTouchInput { moveTo(androidx.compose.ui.geometry.Offset(width * 0.45f, 305f)) }
        settle()
        shot("31-dragging")
        page.performTouchInput { up() }
    }

    @Test fun smartSearchJumps() {
        val vm = start(mistakes = false)
        rule.onNodeWithContentDescription("دوّر على سورة أو صفحة").performClick(); settle()
        rule.onNodeWithTag("search").performTextInput("الربع ٣٤"); settle()
        shot("25-search-rub")
        rule.onNodeWithTag("search").performTextReplacement("البقرة ٦"); settle()
        shot("26-search-ayah")
        rule.onAllNodesWithTag("hit").onFirst().performClick()
        rule.waitForIdle()
        assertEquals(3, vm.currentPage)
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/27-found-ayah.png")
    }

    @Test fun splash() {
        rule.setContent { Splash() }
        shot("20-splash")
    }

    /** مثقال متثبّت والباقي لأ: منوّر بيفتح، والمطفي يودّي على كارته */
    private fun installMithqal() {
        val pm = org.robolectric.Shadows.shadowOf(app.packageManager)
        val cn = android.content.ComponentName("com.mithqal.app", "com.mithqal.app.Main")
        pm.addActivityIfNotPresent(cn)
        pm.addIntentFilterForActivity(cn, android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply { addCategory(android.content.Intent.CATEGORY_LAUNCHER) })
    }

    @Test fun tailOfSettings() {
        installMithqal()
        val vm = start()
        rule.onNodeWithTag("settings").performClick(); settle()
        rule.onNodeWithText("عن الناشر").performScrollTo()
        rule.onNodeWithContentDescription("مثقال، متثبّت، دوس تفتحه").assertExists()
        rule.onNodeWithContentDescription("ميقات، مش متثبّت، دوس تشوفه").assertExists()
        rule.onNodeWithTag("tail_com.tathbeet.app").assertDoesNotExist()
        assertEquals(false, vm.beta)
        shot("14-settings-tail")
        rule.onNodeWithTag("tail_com.mashhood.app").performClick(); settle()
        assertEquals("com.mashhood.app", vm.appsFocus)
        shot("15-apps-focus")
    }

    @Test fun tailDark() {
        installMithqal()
        start(theme = 2)
        rule.onNodeWithTag("settings").performClick(); settle()
        rule.onNodeWithText("عن الناشر").performScrollTo()
        shot("16-settings-tail-dark")
    }

    @Test fun screenshots() {
        start()
        shot("1-mushaf")
        tab("list"); shot("2-mistakes")
        tab("dashboard"); shot("3-follow")
        tab("accounts"); shot("4-people")
        rule.onNodeWithTag("settings").performClick(); shot("5-settings")
        rule.onNodeWithText("عن الناشر").performScrollTo(); shot("6-settings-bottom")
        rule.onNodeWithContentDescription("رجوع").performClick()
        rule.onNodeWithTag("feedback").performClick(); shot("7-feedback")
    }

    @Test fun screenshotsDark() {
        start(theme = 2)
        shot("8-mushaf-dark")
        rule.onNodeWithTag("settings").performClick(); shot("9-settings-dark")
    }

    @Test @Config(fontScale = 2.0f) fun screenshotsBigFont() {
        start()
        shot("10-mushaf-big")
        tab("list"); shot("12-mistakes-big")
        tab("accounts"); shot("13-people-big")
        tab("main")
        rule.onNodeWithTag("settings").performClick(); shot("11-settings-big")
    }
}
