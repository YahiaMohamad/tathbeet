package com.tathbeet.app

import java.io.File

/** حالة تنزيل المصحف كله، محسوبة من الملفات اللي على الموبايل */
sealed interface MushafState {
    data object None : MushafState
    data class Running(val have: Int) : MushafState
    data class Partial(val have: Int) : MushafState
    data object Complete : MushafState
}

fun mushafState(have: Int, running: Boolean, total: Int = QuranRepository.PAGE_COUNT): MushafState = when {
    have >= total -> MushafState.Complete
    running -> MushafState.Running(have)
    have <= 0 -> MushafState.None
    else -> MushafState.Partial(have)
}

/** الصفحة موجودة = ملف كلماتها مش فاضي وخطها أكبر من 1000 بايت */
fun pageOnDisk(root: File, p: Int): Boolean =
    File(root, "page_$p.json").length() > 0 && File(root, "fonts/p$p.ttf").length() > 1000
