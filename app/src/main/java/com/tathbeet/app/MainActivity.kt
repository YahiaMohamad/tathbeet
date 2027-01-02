package com.tathbeet.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.content.IntentCompat

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        // شاشة الافتتاح لما التطبيق يتفتح من أيقونته بس
        val splash = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN
        setContent { AppRoot(vm, splash) }
    }

    override fun onStart() {
        super.onStart()
        // بدء جلسة التسميع وجلب ما أرسله المشايخ
        vm.onForeground()
    }

    override fun onStop() {
        // إنهاء الجلسة وإرسال التعديلات المعلّقة (كتابة واحدة لكل طالب)
        vm.onBackground()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        uri?.let { vm.importFrom(it) }
    }
}
