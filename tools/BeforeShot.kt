package com.tathbeet.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** لقطة المصحف في النسخة المنشورة، للمقارنة */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ar-rEG-ldrtl-w360dp-h760dp-xhdpi", application = Application::class)
class BeforeShot {
    @get:Rule val rule = createComposeRule()

    @Test fun mushaf() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("onboarded", true).putInt("page", 3).commit()
        File(System.getProperty("tathbeet.data")!!).copyRecursively(File(app.filesDir, "mushaf_v1"), overwrite = true)
        val vm = AppViewModel(app)
        vm.profiles.update { it.copy(roleChosen = true, student = true) }
        fun w(key: String) = key.split(':').map { it.toInt() }.let { Word(key, it[0], it[1], it[2], "", "x", 3, 1, false) } to 3
        vm.addMistakes(listOf(w("2:6:3")), MistakeType.FORGOT_WORD, "")
        vm.addMistakes(listOf(w("2:10:2")), MistakeType.SUBSTITUTED_WORD, "")
        vm.addMistakes(listOf(w("2:14:5")), MistakeType.TASHKEEL, "")
        rule.setContent { AppRoot(vm) }
        rule.waitForIdle()
        val skip = rule.onAllNodesWithText("تخطّي (مصحفي بس)")
        if (skip.fetchSemanticsNodes().isNotEmpty()) skip.onFirst().performClick()
        repeat(10) { Thread.sleep(150); rule.waitForIdle() }
        rule.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/0-before-mushaf.png")
    }
}
