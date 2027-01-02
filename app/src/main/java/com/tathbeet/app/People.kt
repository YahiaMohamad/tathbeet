@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.tathbeet.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** يظهر بس لما الأخطاء لسه مش بتوصل للطالب لسبب يخص المستخدم أو الطالب */
@Composable
internal fun SendBar(st: StudentProfile, ready: Boolean, signedIn: Boolean, onSend: () -> Unit, onSignIn: () -> Unit) {
    if (!ready) return
    if (signedIn && st.linkId.isNotEmpty() && st.status == "accepted") return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    !signedIn -> tr("ادخل بحساب جوجل عشان تبعت لـ${st.name} أخطاءه", "سجّل الدخول بحساب جوجل لترسل إلى ${st.name} أخطاءه")
                    st.linkId.isEmpty() -> tr("بنجهّز دعوة ${st.name}…", "نجهّز دعوة ${st.name}…")
                    st.status == "declined" -> tr("${st.name} رفض الدعوة. ابعتها تاني من «الشيخ والطلاب»", "رفض ${st.name} الدعوة. أعد إرسالها من «الشيخ والطلاب»")
                    else -> tr("مستنيين ${st.name} يقبل الدعوة، وبعدها أخطاءه توصله", "ننتظر قبول ${st.name} للدعوة، وبعدها تصله أخطاؤه")
                },
                fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = if (signedIn) onSend else onSignIn) { Text(if (signedIn) "حدّث الحالة" else "ادخل") }
        }
    }
}

@Composable
internal fun PeopleTab(
    vm: AppViewModel,
    st: ProfileState,
    onPicked: () -> Unit,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddTeacher by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<StudentProfile?>(null) }
    var confirmUnlink by remember { mutableStateOf<TeacherLink?>(null) }
    LaunchedEffect(Unit) {
        vm.refreshTeachers(force = false, minGapMs = 30_000)
        if (st.teacher) vm.refreshRequests(force = false, minGapMs = 30_000)
    }
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US) }
        LazyColumn(modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                if (vm.accountEmail.isEmpty() && vm.sync.googleReady) {
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(tr("ادخل بحساب جوجل عشان تربط حسابك بالشيخ أو بطلابك.", "سجّل الدخول بحساب جوجل لتربط حسابك بالشيخ أو بطلابك."), fontSize = 13.sp)
                            Button(onClick = onSignIn, enabled = !vm.signingIn, modifier = Modifier.padding(top = 6.dp)) { Text(if (vm.signingIn) tr("بندخّلك…", "جارٍ الدخول…") else "ادخل بحساب جوجل") }
                            vm.signInError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                } else if (st.teacher && vm.accountEmail.isNotEmpty()) {
                    Text(tr("طالبك يكتب الإيميل ده عشان يطلب يحفظ عندك: ${vm.accountEmail}", "يكتب طالبك هذا البريد ليطلب الحفظ عندك: ${vm.accountEmail}"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                // الدور: يمكن اختيار الاثنين معًا
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = st.student, onClick = { vm.setRole(!st.student, st.teacher) }, label = { Text("أحفظ عند شيخ") })
                    FilterChip(selected = st.teacher, onClick = { vm.setRole(st.student, !st.teacher) }, label = { Text(tr("بحفّظ طلاب", "أُحفِّظ طلابًا")) })
                }
                Spacer(Modifier.height(4.dp))
                ProfileRow("مصحفي", if (st.student) tr("أخطائي واللي مشايخي بيبعتوه", "أخطائي وما يرسله مشايخي") else "أخطائي", st.current == SELF) { vm.switchProfile(SELF); onPicked() }
                if (st.teacher) Text("طلابي", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            items(if (st.teacher) st.students else emptyList(), key = { it.id }) { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ProfileRow(
                            s.name,
                            s.email,
                            st.current == s.id,
                        ) { vm.switchProfile(s.id); onPicked() }
                    }
                    IconButton(onClick = { confirmDelete = s }) { Icon(Icons.Default.Delete, tr("امسح الطالب", "احذف الطالب"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (st.teacher && vm.requests.isNotEmpty()) {
                item { Text("طلبات انضمام", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                items(vm.requests, key = { "req" + it.id }) { r ->
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(r.studentName.ifBlank { r.studentEmail }, fontWeight = FontWeight.SemiBold)
                            Text(r.studentEmail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                                Button(onClick = { vm.answerRequest(r, true) }) { Text("اقبل") }
                                OutlinedButton(onClick = { vm.answerRequest(r, false) }) { Text("ارفض") }
                            }
                        }
                    }
                }
            }
            item {
                if (st.student) Text("مشايخي", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                if (st.student && st.teachers.isEmpty()) {
                    Text(tr("اكتب إيميل جوجل بتاع شيخك عشان طلبك يوصله، ولو قبل هتوصلك أخطاءك وتقدّمك.", "اكتب بريد جوجل الخاص بشيخك ليصله طلبك، فإن قبل وصلتك أخطاؤك وتقدّمك."), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(if (st.student) st.teachers else emptyList(), key = { it.linkId }) { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(if (t.teacherName.isNotBlank()) "الشيخ ${t.teacherName}" else t.teacherEmail, fontWeight = FontWeight.Medium)
                        Text(
                            when {
                                t.status == "pending" -> tr("${t.teacherEmail} • مستنيين الشيخ يقبل", "${t.teacherEmail} • ننتظر قبول الشيخ")
                                t.status == "declined" -> "${t.teacherEmail} • رفض الطلب"
                                t.updatedAt > 0 -> "آخر تحديث: ${fmt.format(java.util.Date(t.updatedAt))}"
                                else -> tr("لسه مبعتش حاجة", "لم يرسل شيئًا بعد")
                            },
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (t.status == "declined") IconButton(onClick = { vm.reRequestTeacher(t.linkId) }) { Icon(Icons.Default.Refresh, tr("ابعت الطلب تاني", "أعد إرسال الطلب")) }
                    IconButton(onClick = { confirmUnlink = t }) { Icon(Icons.Default.Delete, if (t.status == "accepted") "فصل الشيخ" else "إلغاء الطلب", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            item {
                if (st.student) OutlinedButton(onClick = { showAddTeacher = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(tr("ضيف شيخ", "أضف شيخًا")) }
            }
        }
    if (showAddTeacher) AddTeacherDialog(onDismiss = { showAddTeacher = false }) { email ->
        if (vm.addTeacher(email)) showAddTeacher = false
    }
    confirmUnlink?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmUnlink = null },
            title = { Text(if (t.status == "accepted") "فصل الشيخ؟" else "إلغاء الطلب؟") },
            text = { Text(if (t.status == "accepted") tr("الأخطاء اللي جت منه هتتمسح من الموبايل ده، والربط بينكم هيتفك.", "ستُحذف الأخطاء الواردة منه من هذا الهاتف، ويُفك الربط بينكما.") else tr("الطلب هيتمسح ومش هيوصل للشيخ.", "سيُحذف الطلب ولن يصل إلى الشيخ.")) },
            confirmButton = { TextButton(onClick = { vm.unlinkTeacher(t.linkId); confirmUnlink = null }) { Text(tr("أيوه", "نعم")) } },
            dismissButton = { TextButton(onClick = { confirmUnlink = null }) { Text("إلغاء") } },
        )
    }
    confirmDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(tr("امسح الطالب ${s.name}؟", "أتحذف الطالب ${s.name}؟")) },
            text = { Text(tr("أخطاءه وجلساته هتتمسح من الموبايل ده، والربط بينكم هيتفك.", "ستُحذف أخطاؤه وجلساته من هذا الهاتف، ويُفك الربط بينكما.")) },
            confirmButton = { TextButton(onClick = { vm.deleteStudent(s.id); confirmDelete = null }) { Text(tr("امسح", "احذف")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun ProfileRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AddTeacherDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("ضيف شيخ", "أضف شيخًا")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    email, { email = it }, label = { Text(tr("إيميل جوجل للشيخ", "بريد جوجل للشيخ")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                Text(tr("طلبك هيوصل للشيخ لما يفتح التطبيق بالإيميل ده، ولو قبل هتظهر في «طلابي» عنده.", "يصل طلبك إلى الشيخ عند فتحه التطبيق بهذا البريد، فإن قبل ظهرت ضمن طلابه."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(email) }, enabled = email.isNotBlank()) { Text(tr("ابعت الطلب", "أرسل الطلب")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

