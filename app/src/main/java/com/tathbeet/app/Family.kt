package com.tathbeet.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** مدخل تطبيق في الكتالوج المشترك لتطبيقاتنا (ريبو android-apps؛ وفولدر catalog هنا نسخة ترفق مع التطبيق) */
data class FamilyApp(
    val id: String, val name: String, val tagline: String, val description: String,
    val icon: String, val screenshots: List<String>, val apk: String,
)

data class Catalog(val publisher: String, val about: String, val apps: List<FamilyApp>)

/**
 * الكتالوج يُقرأ من النت ويُحفظ نسخة منه، ومعه نسخة داخل التطبيق للعمل من غير نت.
 * تغيير اسم أو أيقونة أو صور أي تطبيق يكون في الكتالوج وحده.
 */
object Family {
    private const val BASE = "https://raw.githubusercontent.com/YahiaMohamad/android-apps/main/"

    private fun cached(context: Context, path: String) = File(context.cacheDir, "catalog/$path")

    private fun parse(text: String): Catalog {
        val root = JSONObject(text)
        val pub = root.getJSONObject("publisher")
        val arr = root.getJSONArray("apps")
        val apps = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optBoolean("visible", true) }.map { o ->
            val shots = o.optJSONArray("screenshots")
            FamilyApp(
                o.getString("id"), o.getString("name"), o.optString("tagline"), o.optString("description"),
                o.optString("icon"), (0 until (shots?.length() ?: 0)).map { shots!!.getString(it) }, o.getString("apk"),
            )
        }
        return Catalog(pub.optString("name"), pub.optString("about"), apps)
    }

    /** المحفوظ على الجهاز: آخر ما نزل من النت، وإلا المرفق مع التطبيق */
    fun local(context: Context): Catalog? {
        val f = cached(context, "apps.json")
        if (f.exists()) runCatching { return parse(f.readText()) }
        return runCatching { parse(context.assets.open("apps.json").bufferedReader().use { it.readText() }) }.getOrNull()
    }

    private fun download(path: String): ByteArray {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        try {
            require(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun save(context: Context, path: String, bytes: ByteArray) {
        val f = cached(context, path)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }

    suspend fun refresh(context: Context): Catalog? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = download("apps.json")
            val catalog = parse(String(bytes))
            save(context, "apps.json", bytes)
            catalog
        }.getOrNull()
    }

    /** صورة من الكتالوج: من الكاش، ثم من النت، ثم من داخل التطبيق */
    suspend fun image(context: Context, path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (path.isBlank() || path.contains("..")) return@withContext null
        val f = cached(context, path)
        val bytes = if (f.exists()) f.readBytes() else
            runCatching { download(path).also { save(context, path, it) } }.getOrNull()
                ?: runCatching { context.assets.open(path).use { it.readBytes() } }.getOrNull()
        bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
}

@Composable
private fun CatalogImage(path: String, modifier: Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, path) { value = Family.image(context, path) }
    bitmap?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) }
}

@Composable
private fun AppCard(app: FamilyApp) {
    val context = LocalContext.current
    val launch = context.packageManager.getLaunchIntentForPackage(app.id)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp)) { CatalogImage(app.icon, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(app.tagline, fontSize = 13.sp, color = Color.Gray)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(app.description, fontSize = 14.sp)
            if (app.screenshots.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    app.screenshots.forEach { CatalogImage(it, Modifier.height(260.dp).clip(RoundedCornerShape(12.dp))) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    Insider.count("family_tap")
                    val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(app.apk))
                    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (launch != null) "افتح" else "نزّل") }
        }
    }
}

/** «عن الناشر» ومعها بقية تطبيقاتنا */
@Composable
fun PublisherDialog(accountEmail: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var feedback by rememberSaveable { mutableStateOf(false) }
    if (feedback) FeedbackDialog(accountEmail, onDismiss = { feedback = false })
    val catalog by produceState(Family.local(context)) { Family.refresh(context)?.let { value = it } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("عن الناشر", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss) { Text("إغلاق") }
                }
                catalog?.let { c ->
                    Text(c.publisher, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(c.about)
                    Button(onClick = { feedback = true }, modifier = Modifier.fillMaxWidth()) { Text("ابعت رأيك أو مشكلة") }
                    Text("بنعدّ أرقام استخدام ونوع الموبايل من غير أسماء ولا محتوى، عشان نحسّن التطبيق.", fontSize = 12.sp, color = Color.Gray)
                    HorizontalDivider()
                    Text("تطبيقاتنا التانية", fontWeight = FontWeight.Bold)
                    c.apps.filter { it.id != context.packageName }.forEach { AppCard(it) }
                }
            }
        }
    }
}
