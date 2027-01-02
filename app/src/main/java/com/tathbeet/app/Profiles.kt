package com.tathbeet.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val SELF = "self"

/** طالب يُسمِّع للمستخدم (المستخدم هنا هو الشيخ) */
data class StudentProfile(
    val id: String,
    val name: String,
    /** إيميل جوجل للطالب (بحروف صغيرة) */
    val email: String = "",
    /** معرّف مستند الربط في Firestore؛ فارغ حتى تُنشأ الدعوة */
    val linkId: String = "",
    val dirty: Boolean = false,
    val lastSentAt: Long = 0,
    /** عدد الأجزاء الإضافية المرسلة آخر مرة (للملفات الكبيرة جدًا) */
    val parts: Int = 0,
    /** حالة الدعوة كما عُرفت من الخادم: pending / accepted / declined */
    val status: String = "pending",
    /** وقت آخر نسخة على الخادم اتطبّقت أو اتشافت على الجهاز ده */
    val serverAt: Long = 0,
)

/** شيخ يُسمِّع له المستخدم (المستخدم هنا هو الطالب) */
data class TeacherLink(
    val linkId: String,
    val teacherName: String,
    val updatedAt: Long = 0,
    val teacherEmail: String = "",
    /** pending / accepted / declined */
    val status: String = "accepted",
)

data class ProfileState(
    val myName: String = "",
    val roleChosen: Boolean = false,
    /** أحفظ عند شيخ (تظهر «مشايخي» والدعوات) */
    val student: Boolean = false,
    /** أُحفِّظ طلابًا (يظهر «طلابي») */
    val teacher: Boolean = false,
    /** SELF = مصحفي، وإلا معرّف الطالب */
    val current: String = SELF,
    val students: List<StudentProfile> = emptyList(),
    val teachers: List<TeacherLink> = emptyList(),
) {
    val currentStudent: StudentProfile? get() = students.find { it.id == current }
}

class ProfileRepo(context: Context) {
    private val file = File(context.filesDir, "profiles.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<ProfileState> = _state
    val value: ProfileState get() = _state.value

    fun update(f: (ProfileState) -> ProfileState) {
        _state.value = f(_state.value)
        save(_state.value)
    }

    fun updateStudent(id: String, f: (StudentProfile) -> StudentProfile) =
        update { st -> st.copy(students = st.students.map { if (it.id == id) f(it) else it }) }

    private fun save(s: ProfileState) {
        val o = JSONObject()
        o.put("myName", s.myName); o.put("roleChosen", s.roleChosen); o.put("student", s.student); o.put("teacher", s.teacher); o.put("current", s.current)
        o.put("students", JSONArray().apply {
            s.students.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("email", it.email).put("linkId", it.linkId).put("dirty", it.dirty).put("lastSentAt", it.lastSentAt).put("parts", it.parts).put("status", it.status).put("serverAt", it.serverAt)) }
        })
        o.put("teachers", JSONArray().apply {
            s.teachers.forEach { put(JSONObject().put("linkId", it.linkId).put("teacherName", it.teacherName).put("updatedAt", it.updatedAt).put("teacherEmail", it.teacherEmail).put("status", it.status)) }
        })
        runCatching { SafeFile.write(file, o.toString()) }
    }

    private fun load(): ProfileState = SafeFile.read(file, ::parse).first ?: ProfileState()

    private fun parse(text: String): ProfileState {
        val o = JSONObject(text)
        val st = o.optJSONArray("students") ?: JSONArray()
        val te = o.optJSONArray("teachers") ?: JSONArray()
        return ProfileState(
            myName = o.optString("myName", ""),
            roleChosen = o.optBoolean("roleChosen", false),
            student = o.optBoolean("student", false),
            teacher = o.optBoolean("teacher", false),
            current = o.optString("current", SELF),
            students = (0 until st.length()).map { st.getJSONObject(it) }.map {
                StudentProfile(it.getString("id"), it.getString("name"), it.optString("email", ""), it.optString("linkId", ""), it.optBoolean("dirty"), it.optLong("lastSentAt"), it.optInt("parts"), it.optString("status", "pending"), it.optLong("serverAt"))
            },
            teachers = (0 until te.length()).map { te.getJSONObject(it) }.map {
                TeacherLink(it.optString("linkId", ""), it.optString("teacherName", ""), it.optLong("updatedAt"), it.optString("teacherEmail", ""), it.optString("status", "accepted"))
            },
        ).let { s -> if (s.current != SELF && s.students.none { it.id == s.current }) s.copy(current = SELF) else s }
    }
}
