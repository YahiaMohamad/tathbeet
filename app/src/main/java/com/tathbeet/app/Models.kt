package com.tathbeet.app

import androidx.compose.ui.graphics.Color

/** كلمة واحدة في المصحف. key = "سورة:آية:ترتيب الكلمة" مثلاً "6:2:5" */
data class Word(
    val key: String,
    val surah: Int,
    val ayah: Int,
    val position: Int,
    val text: String,
    val line: Int,
    val isEnd: Boolean, // علامة نهاية الآية (رقمها)
)

data class PageData(val page: Int, val words: List<Word>)

data class Chapter(val id: Int, val name: String, val startPage: Int)

/**
 * أنواع الأخطاء ثابتة وألوانها ثابتة — محدش يغيرها،
 * عشان أي حد يفتح ملف أخطاء يفهم نفس الألوان.
 * (متغيرش أسماء الـ enum لأنها بتتكتب في ملف التصدير)
 */
enum class MistakeType(val label: String, val hint: String, val color: Color) {
    FORGOT_WORD("نسيان كلمة", "وقف ومش فاكر الكلمة", Color(0xFFE53935)),
    SUBSTITUTED_WORD("تبديل كلمة", "قال كلمة مكان كلمة — اكتب اللي قاله", Color(0xFFFB8C00)),
    ADDED_WORD("زيادة كلمة", "زوّد كلمة مش موجودة — علّم على الكلمة اللي قبلها", Color(0xFF1E88E5)),
    FORGOT_AYAH_START("نسيان أول الآية", "سمع آخر اللي قبلها ومعرفش يبدأ", Color(0xFF8E24AA)),
    MISSED_WAQF("وقف لازم", "ماوقفش في موضع الوقف اللازم", Color(0xFF43A047)),
    TASHKEEL("تشكيل وتجويد", "مثلاً: ما قلقلش الباء / ما فتحش اللام", Color(0xFF795548)),
}

data class Mistake(
    val id: String,
    val wordKey: String,
    val wordText: String,
    val page: Int,
    val type: MistakeType,
    val note: String,
    val createdAt: Long,
) {
    val sortKey: List<Int> get() = wordKey.split(":").map { it.toIntOrNull() ?: 0 }
}

fun Int.toArabicDigits(): String = toString().map { if (it.isDigit()) '٠' + (it - '0') else it }.joinToString("")
