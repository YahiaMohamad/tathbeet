package com.tathbeet.app

import androidx.compose.ui.graphics.Color

/**
 * كلمة واحدة في المصحف. key = "سورة:آية:ترتيب الكلمة" مثل "6:2:5".
 * glyph: رمز الكلمة في خط صفحتها (QCF V1) فتظهر بشكلها في مصحف المدينة تمامًا.
 * text: نص الكلمة بالرسم العثماني (Unicode) للعرض في القوائم.
 */
data class Word(
    val key: String,
    val surah: Int,
    val ayah: Int,
    val position: Int,
    val glyph: String,
    val text: String,
    val page: Int,
    val line: Int,
    val isEnd: Boolean,
)

data class PageData(val page: Int, val words: List<Word>)

data class Chapter(val id: Int, val name: String, val startPage: Int, val versesCount: Int, val endPage: Int = startPage)

/**
 * أنواع الأخطاء وألوانها ثابتة لا تتغير، حتى يفهم الجميع الألوان نفسها.
 * لا تغيّر أسماء القيم لأنها تُكتب في ملف التصدير.
 */
enum class MistakeType(val label: String, private val hintColloquial: String, private val hintFormal: String, val color: Color) {
    FORGOT_WORD("نسيان كلمة", "وقف ومفتكرش الكلمة", "توقّف ولم يتذكّر الكلمة", Color(0xFFE53935)),
    SUBSTITUTED_WORD("إبدال كلمة", "قرا كلمة مكان كلمة؛ اكتب اللي قراه", "قرأ كلمة مكان أخرى؛ اكتب ما قرأه", Color(0xFFFB8C00)),
    ADDED_WORD("زيادة كلمة", "زوّد كلمة مش في الآية؛ علّم على الكلمة اللي قبلها", "زاد كلمة ليست في الآية؛ علّم على الكلمة التي قبلها", Color(0xFF1E88E5)),
    FORGOT_AYAH_START("نسيان بداية الآية", "سمع آخر الآية اللي قبلها ومعرفش يبدأ", "سمع آخر الآية السابقة ولم يستطع البدء", Color(0xFF8E24AA)),
    MISSED_WAQF("ترك الوقف اللازم", "موقفش عند الوقف اللازم", "لم يقف عند الوقف اللازم", Color(0xFF43A047)),
    TASHKEEL("خطأ في التشكيل أو التجويد", "مثلًا: مقلقلش الباء، مفتحش اللام", "مثلًا: ترك قلقلة الباء، أو ترقيق ما يُفخَّم", Color(0xFF795548)),
    // يُضاف في النهاية دائمًا: الإصدارات الأقدم تتجاهل ما لا تعرفه
    STUCK_MIDWAY("التعثّر في وسط الآية", "وقف في نص الآية ومعرفش يكمّل؛ علّم على الكلمة اللي وقف عندها", "توقّف وسط الآية ولم يستطع الإكمال؛ علّم على الكلمة التي توقّف عندها", Color(0xFFD81B60)),
    ;

    val hint: String get() = tr(hintColloquial, hintFormal)
}

data class Mistake(
    val id: String,
    val wordKey: String,
    val wordText: String,
    val page: Int,
    val type: MistakeType,
    val note: String,
    val createdAt: Long,
    /** يجمع الأخطاء المسجّلة معًا على عدة كلمات في تسجيل واحد */
    val group: String = "",
    /** اسم الشيخ إن كان الخطأ واردًا منه (للعرض فقط، لا يُحذف من جهاز الطالب) */
    val from: String = "",
    /** وقت تصحيح الخطأ (0 = ما زال قائمًا). المصحَّح يختفي من المصحف ويبقى في الإحصائيات */
    val resolvedAt: Long = 0,
) {
    val sortKey: List<Int> get() = wordKey.split(":").map { it.toIntOrNull() ?: 0 }
}

/** جلسة تسميع: من فتح ملف الطالب حتى الانتقال لغيره أو إغلاق التطبيق */
data class Session(
    val id: String,
    val start: Long,
    val end: Long,
    val pages: List<Int>,
    val added: Int,
    val resolved: Int,
) {
    val minutes: Int get() = ((end - start) / 60_000).toInt()
}

fun newId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

fun Int.toArabicDigits(): String = toString().map { if (it.isDigit()) '٠' + (it - '0') else it }.joinToString("")

/** على الكلمة علامة الوقف اللازم (الميم الصغيرة U+06D8)؟ */
fun Word.hasWaqfLazim() = text.contains('\u06D8')

/** ترتيب الكلمات في المصحف */
val wordOrder: Comparator<Word> = compareBy({ it.surah }, { it.ayah }, { it.position })

/** هل تبدأ السورة بالبسملة؟ (الفاتحة بسملتها آية منها، والتوبة بلا بسملة) */
fun hasBasmalaLine(surah: Int) = surah != 1 && surah != 9
