package com.tathbeet.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * رقم عشوائي للموبايل، واحد في كل تطبيقاتنا، عشان الموبايل اللي عليه كذا تطبيق يتعدّ موبايل واحد.
 * أول تطبيق يتفتح بيعمله، والباقي بيسألوه عليه. مش مرتبط بأي رقم في الجهاز، ومحدش بره تطبيقاتنا بيقراه.
 * الملف ده نسخة واحدة في التطبيقات الخمسة (claude/family.md §2-ب).
 */
class FamilyId : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? {
        val ctx = context ?: return null
        if (callingPackage !in APPS) return null
        return MatrixCursor(arrayOf("id")).apply { saved(ctx)?.let { addRow(arrayOf(it)) } }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        private val APPS = listOf(
            "com.tathbeet.app", "com.salahpath.app.adhan", "com.mashhood.app", "com.salahpath.app.azkar", "com.mithqal.app",
        )
        private val VALID = Regex("[0-9a-f]{32}")

        // برّه النسخ الاحتياطي، عشان موبايل جديد ماياخدش رقم القديم
        private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "family_id")
        private fun saved(ctx: Context) = runCatching { file(ctx).readText() }.getOrNull()?.takeIf(VALID::matches)

        /** بيسأل التطبيقات التانية أول مرة، فمايتنادِيش من الـ main thread */
        @Synchronized
        fun get(ctx: Context): String {
            saved(ctx)?.let { return it }
            val id = APPS.filter { it != ctx.packageName }.firstNotNullOfOrNull { ask(ctx, it) }
                ?: UUID.randomUUID().toString().replace("-", "")
            runCatching { file(ctx).writeText(id) }
            return id
        }

        private fun ask(ctx: Context, app: String): String? = runCatching {
            ctx.contentResolver.query(Uri.parse("content://$app.family"), null, null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }?.takeIf(VALID::matches)
        }.getOrNull()
    }
}
