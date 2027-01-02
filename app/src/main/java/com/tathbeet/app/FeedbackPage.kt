package com.tathbeet.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** تصغير الصورة لحد ما تدخل جوه مستند Firestore */
private fun shrink(context: Context, uri: Uri): Pair<Bitmap, String>? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1280) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    var bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }!!
    encode(bitmap)
}.getOrNull()

/** يصغّر الصورة لحد ما نصها يبقى أقل من 700 ألف حرف */
private fun encode(source: Bitmap): Pair<Bitmap, String> {
    var bitmap = source
    var quality = 75
    while (true) {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        val text = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        if (text.length <= 700_000) return bitmap to text
        if (quality > 45) quality -= 15
        else bitmap = Bitmap.createScaledBitmap(bitmap, bitmap.width * 3 / 4, bitmap.height * 3 / 4, true)
    }
}

/** صفحة كاملة. صورة الشاشة اللي كان فيها ماتتضافش غير بدوسة */
@Composable
internal fun FeedbackPage(vm: AppViewModel, onSent: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountEmail = vm.accountEmail
    var type by rememberSaveable { mutableStateOf("problem") }
    var text by rememberSaveable { mutableStateOf("") }
    var withEmail by rememberSaveable { mutableStateOf(false) }
    var typedEmail by rememberSaveable { mutableStateOf("") }
    var picture by remember { mutableStateOf<Pair<Bitmap, String>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { picture = withContext(Dispatchers.IO) { shrink(context, uri) } }
    }
    Column(modifier.verticalScroll(rememberScrollState()).imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(type == "problem", { type = "problem" }, { Text("مشكلة") })
            FilterChip(type == "idea", { type = "idea" }, { Text("اقتراح") })
        }
        OutlinedTextField(
            text, { text = it.take(4000) }, Modifier.fillMaxWidth(), minLines = 5,
            placeholder = { Text(if (type == "problem") tr("إيه اللي حصل؟", "ما الذي حدث؟") else tr("نفسك في إيه؟", "ماذا تقترح؟")) },
        )
        picture?.let { (bitmap, _) ->
            Box {
                Image(bitmap.asImageBitmap(), "صورة الشاشة", Modifier.heightIn(max = 260.dp))
                FilledTonalIconButton(onClick = { picture = null }, modifier = Modifier.align(Alignment.TopStart)) {
                    Icon(Icons.Default.Close, tr("شيل الصورة", "أزل الصورة"))
                }
            }
        }
        if (picture == null) {
            vm.feedbackShot?.let { shot ->
                OutlinedButton(onClick = { scope.launch { picture = withContext(Dispatchers.IO) { encode(shot) } } }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("ضيف صورة الشاشة اللي كنت فيها", "أضف صورة الشاشة التي كنت فيها"))
                }
            }
            TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(tr("أو صورة من الموبايل", "أو صورة من الهاتف")) }
        }
        if (accountEmail.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(withEmail, { withEmail = it })
                Text(tr("ابعتها بإيميلي ($accountEmail) عشان تردّوا عليا", "أرسلها ببريدي ($accountEmail) لتردّوا عليّ"), fontSize = 13.sp)
            }
            if (!withEmail) Text(tr("من غير العلامة هتوصلنا من غير ما نعرف انت مين.", "من دون العلامة ستصلنا دون أن نعرف من أنت."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            OutlinedTextField(
                typedEmail, { typedEmail = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("إيميلك لو عايز نرد (اختياري)", "بريدك إن أردت الرد (اختياري)")) },
            )
        }
        Button(enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
            val email = if (accountEmail.isEmpty()) typedEmail.trim() else if (withEmail) accountEmail else ""
            Insider.feedback(type, text.trim(), email, picture?.second.orEmpty())
            vm.feedbackShot = null
            vm.message = tr("وصلنا، شكرًا", "وصلتنا، شكرًا لك")
            onSent()
        }) { Text(tr("ابعت", "أرسل")) }
    }
}
