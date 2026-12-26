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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    var quality = 75
    while (true) {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        val text = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        if (text.length <= 700_000) return@runCatching bitmap to text
        if (quality > 45) quality -= 15
        else bitmap = Bitmap.createScaledBitmap(bitmap, bitmap.width * 3 / 4, bitmap.height * 3 / 4, true)
    }
    @Suppress("UNREACHABLE_CODE") null
}.getOrNull()

@Composable
fun FeedbackDialog(accountEmail: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var type by rememberSaveable { mutableStateOf("problem") }
    var text by rememberSaveable { mutableStateOf("") }
    var withEmail by rememberSaveable { mutableStateOf(false) }
    var typedEmail by rememberSaveable { mutableStateOf("") }
    var picture by remember { mutableStateOf<Pair<Bitmap, String>?>(null) }
    var done by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { picture = withContext(Dispatchers.IO) { shrink(context, uri) } }
    }
    if (done) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("وصلنا، شكرًا") },
            text = { Text("لو مفيش نت دلوقتي، هتتبعت لوحدها أول ما يكون فيه.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("تمام") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ابعت رأيك أو مشكلة") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(type == "problem", { type = "problem" }, { Text("مشكلة") })
                    FilterChip(type == "idea", { type = "idea" }, { Text("اقتراح") })
                }
                OutlinedTextField(
                    text, { text = it.take(4000) }, Modifier.fillMaxWidth(), minLines = 3,
                    placeholder = { Text(if (type == "problem") "إيه اللي حصل؟" else "نفسك في إيه؟") },
                )
                picture?.let { (bitmap, _) ->
                    Spacer(Modifier.height(8.dp))
                    Image(bitmap.asImageBitmap(), "صورة الشاشة", Modifier.heightIn(max = 220.dp))
                }
                TextButton(onClick = {
                    if (picture != null) picture = null
                    else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(if (picture != null) "شيل الصورة" else "ضيف صورة شاشة") }
                if (accountEmail.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(withEmail, { withEmail = it })
                        Text("ابعتها بإيميلي ($accountEmail) عشان تردّوا عليا", fontSize = 13.sp)
                    }
                    if (!withEmail) Text("من غير العلامة هتوصلنا من غير ما نعرف انت مين.", fontSize = 12.sp, color = Color.Gray)
                } else {
                    OutlinedTextField(
                        typedEmail, { typedEmail = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("إيميلك لو عايز نرد (اختياري)") },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                val email = if (accountEmail.isEmpty()) typedEmail.trim() else if (withEmail) accountEmail else ""
                Insider.feedback(type, text.trim(), email, picture?.second.orEmpty())
                done = true
            }) { Text("ابعت") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}
