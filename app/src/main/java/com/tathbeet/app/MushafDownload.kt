package com.tathbeet.app

import java.io.File

/** حجم المصحف كله (الخطوط وملفات الصفحات) بالميجا */
internal const val MUSHAF_MB = 120

/** بداية ملف خط TrueType أو OpenType. صفحة دخول واي فاي مثلًا مش خط حتى لو كبيرة */
fun looksLikeFont(head: ByteArray): Boolean {
    if (head.size < 4) return false
    val tag = String(head, 0, 4, Charsets.ISO_8859_1)
    return tag == "\u0000\u0001\u0000\u0000" || tag == "OTTO" || tag == "true" || tag == "ttcf"
}

fun isFontFile(f: File): Boolean = f.length() > 1000 &&
    runCatching { f.inputStream().use { input -> ByteArray(4).also { input.read(it) } } }.map(::looksLikeFont).getOrDefault(false)

/** الصفحة موجودة = ملف كلماتها مش فاضي وخطها خط فعلًا */
fun pageOnDisk(root: File, p: Int): Boolean =
    File(root, "page_$p.json").length() > 0 && isFontFile(File(root, "fonts/p$p.ttf"))

/** المساحة المطلوبة للناقص، بهامش صغير */
fun bytesNeeded(missing: Int): Long = (missing.toLong() * MUSHAF_MB / QuranRepository.PAGE_COUNT + 20) * 1024 * 1024
