package com.tathbeet.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

/**
 * التحديث الصامت (claude/family.md §1-ج): التطبيق بيركّب نسخته الجديدة بنفسه بـ PackageInstaller.
 * أندرويد 12 فيما فوق بيسمح بده من غير شاشة تأكيد، ولو طلبها برضه بنفتحها.
 */
object SelfInstall {
    /** شاشة تأكيد أندرويد لسه ماظهرتش (لو التطبيق كان ورا وقتها) */
    var confirm: Intent? = null
    /** النتيجة لو ماكملش: null = أندرويد طلب تأكيد، وإلا رسالة الفشل */
    var listener: ((String?) -> Unit)? = null

    fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("tathbeet.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                var flags = PendingIntent.FLAG_UPDATE_CURRENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
                val result = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** بيتنادى لما التطبيق يرجع قدّام المستخدم */
    fun showPending(context: Context) {
        val screen = confirm ?: return
        confirm = null
        runCatching { context.startActivity(screen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val screen = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (screen != null) {
                    val started = runCatching { context.startActivity(Intent(screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                    if (!started) SelfInstall.confirm = screen
                }
                SelfInstall.listener?.invoke(null)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> SelfInstall.listener?.invoke(tr("التحديث اتلغى", "أُلغي التحديث"))
            else -> SelfInstall.listener?.invoke(tr("التحديث ماكملش. جرّب تاني", "لم يكتمل التحديث. أعد المحاولة"))
        }
    }
}
