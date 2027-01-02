package com.tathbeet.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** التطبيق بيكلّم المستخدم بالعامية (الأصل) أو بالفصحى، حسب اختياره */
object Lang {
    var formal by mutableStateOf(false)
}

fun tr(colloquial: String, formal: String): String = if (Lang.formal) formal else colloquial
