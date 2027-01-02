package com.tathbeet.app

import java.io.File
import java.io.FileOutputStream

/**
 * ملف نصي مايتخسرش لو التطبيق اتقفل وهو بيكتب أو المساحة خلصت:
 * الكتابة في ملف مؤقت، وبعدها تبديل مرة واحدة، والنسخة اللي قبلها بتفضل في ‎.bak.
 * الملف البايظ مايتكتبش فوقه: بيتحفظ جنبه باسم ‎.corrupt.
 */
object SafeFile {
    fun backup(f: File) = File(f.path + ".bak")

    /** علامة إن الملف اترجّع من النسخة الاحتياطية أو ضاع، عشان اللي بعده مايعتبرش الناقص «اتمسح» */
    fun recovered(f: File) = File(f.path + ".recovered")

    fun write(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
        if (f.exists()) f.copyTo(backup(f), overwrite = true)
        if (!tmp.renameTo(f)) { tmp.delete(); throw java.io.IOException("rename failed") }
    }

    enum class Result { OK, MISSING, RECOVERED, LOST }

    /** [parse] لازم يرمي لو المحتوى بايظ */
    fun <T : Any> read(f: File, parse: (String) -> T): Pair<T?, Result> {
        val bak = backup(f)
        if (!f.exists() && !bak.exists()) return null to Result.MISSING
        if (f.exists()) runCatching { return parse(f.readText()) to Result.OK }
        if (f.exists()) f.copyTo(File(f.path + ".corrupt"), overwrite = true)
        recovered(f).writeText("")
        val old = runCatching { parse(bak.readText()) }.getOrNull()
        if (old != null) {
            bak.copyTo(f, overwrite = true)
            return old to Result.RECOVERED
        }
        f.delete()
        return null to Result.LOST
    }

    fun delete(f: File) {
        f.delete(); backup(f).delete(); recovered(f).delete(); File(f.path + ".corrupt").delete()
    }
}
