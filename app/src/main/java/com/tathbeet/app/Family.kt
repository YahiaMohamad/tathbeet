package com.tathbeet.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    /** آخر نسخة محفوظة من versions.json (فارغة لو لسه مانزلتش) */
    fun localVersions(context: Context): Map<String, FamilyVersion> =
        runCatching { FamilyRules.parse(cached(context, "versions.json").readText()) }.getOrDefault(emptyMap())

    suspend fun refreshVersions(context: Context): Map<String, FamilyVersion>? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = download("versions.json")
            val versions = FamilyRules.parse(String(bytes))
            save(context, "versions.json", bytes)
            versions
        }.getOrNull()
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
private fun CatalogImage(path: String, modifier: Modifier, colorFilter: ColorFilter? = null) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, path) { value = Family.image(context, path) }
    bitmap?.let { Image(it, null, modifier, contentScale = ContentScale.Fit, colorFilter = colorFilter) }
}

/** رقم بيزيد كل ما المستخدم يرجع للشاشة */
@Composable
private fun rememberResumed(): Int {
    val context = LocalContext.current
    var resumed by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) { resumed++; FamilyDownloads.resume(context) }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/** ذيل «الإعدادات» (family-ui.md §1.9): الاسم وسببه، وتطبيقاتنا التانية */
@Composable
internal fun FamilyTail(onOpenCard: (String) -> Unit) {
    val context = LocalContext.current
    val catalog by produceState(Family.local(context)) { Family.refresh(context)?.let { value = it } }
    val resumed = rememberResumed()
    val apps = catalog?.apps.orEmpty()
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalDivider()
        Spacer(Modifier.height(20.dp))
        apps.firstOrNull { it.id == context.packageName }?.let {
            CatalogImage(it.icon, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)))
        }
        Spacer(Modifier.height(8.dp))
        Text("تثبيت", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
        Text("حتى لا يتفلَّت", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            apps.filter { it.id != context.packageName }.forEach { app ->
                val launch = remember(resumed, app.id) { context.packageManager.getLaunchIntentForPackage(app.id) }
                TailIcon(app, installed = launch != null, Modifier.weight(1f)) {
                    Insider.count("family_tap")
                    if (launch == null) onOpenCard(app.id)
                    else runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TailIcon(app: FamilyApp, installed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = app.name + if (installed) "، متثبّت، دوس تفتحه" else "، مش متثبّت، دوس تشوفه"
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }.testTag("tail_" + app.id).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(54.dp)) {
            CatalogImage(
                app.icon,
                Modifier.size(50.dp).align(Alignment.Center).clip(RoundedCornerShape(12.dp)).alpha(if (installed) 1f else 0.45f),
                if (installed) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }),
            )
            if (!installed) Surface(
                color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(6.dp), modifier = Modifier.align(Alignment.BottomEnd).size(20.dp),
            ) { Icon(Icons.Outlined.FileDownload, null, Modifier.padding(2.dp)) }
        }
        Spacer(Modifier.height(4.dp))
        Text(app.name, fontSize = 12.sp, maxLines = 1, color = if (installed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AppCard(app: FamilyApp, latest: FamilyVersion?, resumed: Int) {
    val context = LocalContext.current
    // resumed بيتغيّر لما المستخدم يرجع للشاشة، فالحالة تتقري تاني بعد التثبيت
    val launch = remember(resumed) { context.packageManager.getLaunchIntentForPackage(app.id) }
    val installed = remember(resumed) { FamilyDownloads.installed(context, app.id) }
    val state = FamilyRules.state(installed, latest)
    val progress = FamilyDownloads.progress[app.id]
    val open = {
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(app.apk))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        Unit
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp)) { CatalogImage(app.icon, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(app.tagline, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            if (FamilyDownloads.failed[app.id] == true && state != CardState.OPEN) {
                Text("التنزيل ماكملش. جرّب تاني", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            Button(
                enabled = progress == null,
                onClick = {
                    Insider.count("family_tap")
                    // من غير versions.json لتطبيق مش متثبّت: رابط التنزيل زي الأول
                    if (state != CardState.OPEN && latest != null) FamilyDownloads.start(context, app.id, latest) else open()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        progress != null -> "${(progress * 100).toInt().toArabicDigits()}٪"
                        state == CardState.INSTALL -> "نزّل"
                        state == CardState.UPDATE -> "حدّث"
                        else -> "افتح"
                    },
                )
            }
            if (state == CardState.UPDATE) {
                TextButton(onClick = open, modifier = Modifier.fillMaxWidth()) { Text("افتح") }
            }
        }
    }
}

/** «تطبيقاتنا»: الكروت على طول، وبعدها التعريف */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppsPage(modifier: Modifier = Modifier, focus: String? = null) {
    val context = LocalContext.current
    val catalog by produceState(Family.local(context)) { Family.refresh(context)?.let { value = it } }
    val versions by produceState(Family.localVersions(context)) { Family.refreshVersions(context)?.let { value = it } }
    val resumed = rememberResumed()
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        catalog?.let { c -> c.apps.filter { it.id != context.packageName }.forEach { a ->
            val bring = remember { BringIntoViewRequester() }
            if (a.id == focus) LaunchedEffect(Unit) { delay(300); bring.bringIntoView() }
            Box(Modifier.bringIntoViewRequester(bring)) { AppCard(a, versions[a.id], resumed) }
        } }
        catalog?.let { c ->
            HorizontalDivider()
            Text(c.publisher, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(c.about)
        }
    }
}

/** «عن الناشر»: التعريف */
@Composable
internal fun AboutPage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val catalog by produceState(Family.local(context)) { Family.refresh(context)?.let { value = it } }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        catalog?.let { c ->
            Text(c.publisher, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(c.about)
        }
    }
}
