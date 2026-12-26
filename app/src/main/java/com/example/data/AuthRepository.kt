package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseException
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.security.SecureRandom
import java.util.UUID

/** 화면에 그대로 보여 줄 수 있는 오류 */
class UserMessageException(message: String) : Exception(message)

data class NeisSchool(val name: String, val address: String, val officeCode: String, val schoolCode: String)

/** 급식 조회에 필요한 교육청 코드를 함께 담은 학교 정보 */
data class SchoolInfo(val school: SchoolEntity, val neisOffice: String, val neisCode: String)

/** 비밀번호는 Firebase Authentication 만 다루며, 데이터베이스에는 저장하지 않습니다. */
class AuthRepository {
    private val auth get() = Fb.auth
    private val root get() = Fb.root

    fun userFlow(): Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /** 소속 학교를 아직 정하지 않았으면 null */
    fun profileFlow(user: FirebaseUser): Flow<UserEntity?> = values(root.child("users").child(user.uid)).map { s ->
        if (s.exists()) s.toUser().copy(username = user.email.orEmpty().removeSuffix(OLD_ID_DOMAIN)) else null
    }

    fun schoolFlow(schoolId: String): Flow<SchoolInfo?> = values(root.child("schools").child(schoolId)).map { s ->
        if (!s.exists()) null else SchoolInfo(
            SchoolEntity(schoolId, s.str("name"), s.str("inviteCode"), s.long("createdAt")), s.str("neisOffice"), s.str("neisCode")
        )
    }

    /** 예전 버전에서 아이디로 가입한 회원은 아이디와 비밀번호를 그대로 씁니다. web/js/auth.js 와 같아야 합니다. */
    suspend fun signIn(emailOrId: String, password: String) {
        auth.signInWithEmailAndPassword(mailOf(emailOrId), if ('@' in emailOrId) password else oldPassword(password)).awaitTask()
    }

    fun mailOf(emailOrId: String): String {
        if ('@' in emailOrId) return emailOrId
        val id = emailOrId.lowercase()
        return (if (Regex("[a-z0-9_-]+").matches(id)) id else "u-" + id.toByteArray().joinToString("") { "%02x".format(it) }) + OLD_ID_DOMAIN
    }

    /** 끊긴 지 오래되면 다시 연결하는 데 30초쯤 걸리므로, 기다리지 않고 바로 연결합니다. */
    fun reconnect() { Fb.db.goOffline(); Fb.db.goOnline() }

    /** 지금 쓰는 인터넷과, 실제로 통하는지. 끊기면 null 이고, 와이파이의 로그인 페이지를 통과해도 값이 바뀝니다. */
    fun network(context: Context): Flow<Pair<Network, Boolean>?> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, able: NetworkCapabilities) { trySend(network to able.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) }
            override fun onLost(network: Network) { trySend(null) }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    suspend fun signUp(email: String, password: String) {
        if (password.length < 8) throw UserMessageException("비밀번호는 8자 이상으로 정해 주세요.")
        auth.createUserWithEmailAndPassword(email, password).awaitTask()
    }

    suspend fun sendPasswordReset(email: String) {
        if ('@' !in email) throw UserMessageException("아이디로 가입한 계정은 메일이 없어 재설정할 수 없어요. 스쿨노트 관리자에게 문의해 주세요.")
        auth.sendPasswordResetEmail(email).awaitTask()
    }

    fun signOut() = auth.signOut()
    val signedIn: FirebaseUser? get() = auth.currentUser

    /** 저장은 차례대로 보내므로, 마지막에 보낸 이 값에 서버가 답하면 앞의 것도 모두 끝난 것입니다. */
    suspend fun awaitSent() {
        val uid = auth.currentUser?.uid ?: return
        try { root.child("users").child(uid).child("uid").setValue(uid).awaitTask() } catch (e: DatabaseException) { Log.w("AuthRepository", "보낸 것을 확인하지 못함", e) }
    }

    suspend fun joinSchool(rawCode: String, displayName: String, grade: String, classNum: String, num: String) {
        val code = rawCode.trim().uppercase()
        if (!Regex("[A-Z0-9]{8}").matches(code)) throw UserMessageException("초대 코드는 영문과 숫자 8자리예요.")
        val invite = root.child("invite_codes").child(code).get().awaitTask()
        val schoolId = invite?.child("schoolId")?.value?.toString()
            ?: throw UserMessageException("초대 코드를 찾을 수 없어요. 다시 확인해 주세요.")
        saveProfile(displayName, "student", schoolId, grade, classNum, num, code)
        // 자기가 만든 학교로 돌아온 사람은 다시 교사가 됩니다. web/js/auth.js 의 join 과 같습니다.
        val uid = requireUid()
        if (root.child("schools").child(schoolId).child("ownerUid").get().awaitTask()?.value == uid) setMemberRole(uid, "teacher")
    }

    /** 하나뿐인 교사가 떠나면 학교를 관리할 사람이 없으므로 막습니다. 혼자 있는 학교는 떠날 수 있습니다. web/js/auth.js 와 같습니다. */
    suspend fun keepTeacher() {
        val uid = requireUid()
        val me = root.child("users").child(uid).get().awaitTask()
        if (me?.child("role")?.value != "teacher") return
        val others = root.child("users").orderByChild("schoolId").equalTo(me.child("schoolId").value.toString()).get().awaitTask()?.children?.filter { it.key != uid }.orEmpty()
        if (others.isNotEmpty() && others.none { it.child("role").value == "teacher" })
            throw UserMessageException("이 학교에 교사가 한 분뿐이에요. 홈의 학교 관리에서 다른 분을 먼저 교사로 정해 주세요.")
    }

    /** 만든 사람이 그 학교의 교사가 됩니다. */
    suspend fun createSchool(name: String, neis: NeisSchool?, displayName: String) {
        val uid = requireUid()
        val schoolId = "sch_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val code = newCode()
        root.child("schools").child(schoolId).setValue(
            mapOf(
                "schoolId" to schoolId, "name" to name.trim().take(60), "inviteCode" to code, "createdAt" to System.currentTimeMillis(),
                "ownerUid" to uid, "neisOffice" to neis?.officeCode, "neisCode" to neis?.schoolCode
            )
        ).awaitTask()
        root.child("invite_codes").child(code).setValue(mapOf("inviteCode" to code, "schoolId" to schoolId)).awaitTask()
        saveProfile(displayName, "teacher", schoolId, "1", "1", "1", null)
    }

    private fun newCode(): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return String(CharArray(8) { letters[random.nextInt(letters.length)] })
    }

    /** 옛 코드를 함께 지워, 퍼진 코드로는 더 이상 가입할 수 없게 합니다. */
    suspend fun changeInviteCode(schoolId: String, old: String) {
        root.updateChildren(codeChange(schoolId, old)).awaitTask()
    }

    private fun codeChange(schoolId: String, old: String): Map<String, Any?> {
        val code = newCode()
        val changes = mutableMapOf<String, Any?>("schools/$schoolId/inviteCode" to code, "invite_codes/$code" to mapOf("inviteCode" to code, "schoolId" to schoolId))
        if (old.isNotEmpty()) changes["invite_codes/$old"] = null
        return changes
    }

    private suspend fun saveProfile(name: String, role: String, schoolId: String, grade: String, classNum: String, num: String, joinCode: String?) {
        val uid = requireUid()
        root.child("users").child(uid).setValue(
            mapOf(
                "uid" to uid, "displayName" to validName(name), "role" to role, "schoolId" to schoolId, "joinCode" to joinCode,
                "grade" to number(grade), "classNum" to number(classNum), "num" to number(num), "createdAt" to System.currentTimeMillis()
            )
        ).awaitTask()
    }

    suspend fun updateProfile(name: String, grade: String, classNum: String, num: String) {
        root.child("users").child(requireUid()).updateChildren(
            mapOf(
                "displayName" to validName(name), "phoneNumber" to null, // 예전에 받던 전화번호는 쓰지 않으므로 지웁니다.
                "grade" to number(grade), "classNum" to number(classNum), "num" to number(num)
            )
        ).awaitTask()
    }

    suspend fun setMemberRole(uid: String, role: String) { root.child("users").child(uid).updateChildren(mapOf("role" to role)).awaitTask() }

    /** 학생은 자기 학년과 반을 바꿀 수 없으므로 교사가 바꿉니다. */
    suspend fun setMemberClass(uid: String, grade: String, classNum: String, num: String) {
        root.child("users").child(uid).updateChildren(mapOf("grade" to number(grade), "classNum" to number(classNum), "num" to number(num))).awaitTask()
    }

    /** [oldCode] 를 주면 초대 코드도 함께 바꿔, 내보낸 사람이 알고 있는 코드로 다시 들어오지 못하게 합니다. */
    suspend fun removeMember(schoolId: String, uid: String, oldCode: String?) = erase(schoolId, uid, if (oldCode == null) emptyMap() else codeChange(schoolId, oldCode))

    /** 회원 정보와 "내 기록" 권한을 함께 지웁니다. */
    private suspend fun erase(schoolId: String, uid: String, more: Map<String, Any?> = emptyMap()) {
        root.updateChildren(if (schoolId.isEmpty()) mapOf("users/$uid" to null) else mapOf("users/$uid" to null, "record_access/$schoolId/$uid" to null, "push_log/$schoolId/$uid" to null) + more).awaitTask()
    }

    /** 되돌릴 수 없으므로 비밀번호를 다시 확인한 뒤에만 지웁니다. */
    suspend fun deleteAccount(schoolId: String, password: String) {
        val user = auth.currentUser ?: throw UserMessageException("먼저 로그인해 주세요.")
        user.reauthenticate(EmailAuthProvider.getCredential(user.email.orEmpty(), if (user.email.orEmpty().endsWith(OLD_ID_DOMAIN)) oldPassword(password) else password)).awaitTask()
        keepTeacher()
        // 오답노트는 본인만 보는 것이라 함께 지웁니다.
        val mine = if (schoolId.isEmpty()) emptyList() else root.child("wrong_answers").child(schoolId).orderByChild("studentUid").equalTo(user.uid).get().awaitTask()?.children?.mapNotNull { it.key }.orEmpty()
        erase(schoolId, user.uid, mine.associate { "wrong_answers/$schoolId/$it" to null })
        user.delete().awaitTask()
    }

    private fun requireUid() = auth.currentUser?.uid ?: throw UserMessageException("먼저 로그인해 주세요.")

    private fun validName(name: String): String {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 30) throw UserMessageException("이름을 1~30자로 적어 주세요.")
        return clean
    }

    // 웹과 같은 반으로 묶이도록 "01" 도 "1" 로 저장합니다.
    private fun number(text: String) = (text.trim().toIntOrNull()?.takeIf { it in 1..99 }
        ?: throw UserMessageException("학년, 반, 번호를 숫자로 적어 주세요.")).toString()

    companion object {
        private const val OLD_ID_DOMAIN = "@ip-users.example.com"
        private fun oldPassword(password: String) = "ip:" + password.trim()

        fun message(e: Throwable): String = when (e) {
            is UserMessageException -> e.message.orEmpty()
            is FirebaseNetworkException -> "인터넷 연결을 확인해 주세요."
            is FirebaseTooManyRequestsException -> "시도가 너무 많았어요. 잠시 뒤 다시 해 주세요."
            is FirebaseAuthException -> when (e.errorCode) {
                "ERROR_INVALID_EMAIL" -> "이메일 주소를 다시 확인해 주세요."
                "ERROR_EMAIL_ALREADY_IN_USE" -> "이미 가입된 이메일이에요. 로그인해 주세요."
                "ERROR_WEAK_PASSWORD" -> "비밀번호를 더 길게 정해 주세요."
                "ERROR_OPERATION_NOT_ALLOWED" -> "Firebase 콘솔에서 이메일/비밀번호 로그인을 먼저 켜야 해요."
                "ERROR_USER_DISABLED" -> "사용이 중지된 계정이에요."
                else -> "이메일(아이디) 또는 비밀번호가 맞지 않아요."
            }
            is DatabaseException -> "권한이 없거나 서버에 저장하지 못했어요."
            else -> "처리하지 못했어요. 잠시 뒤 다시 해 주세요."
        }
    }
}

internal fun values(ref: com.google.firebase.database.Query): Flow<DataSnapshot> = callbackFlow {
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) { trySend(snapshot) }
        override fun onCancelled(error: DatabaseError) { close(error.toException()) }
    }
    ref.addValueEventListener(listener)
    awaitClose { ref.removeEventListener(listener) }
}

internal fun DataSnapshot.str(key: String, default: String = ""): String = child(key).value?.toString() ?: default
internal fun DataSnapshot.int(key: String, default: Int = 0): Int = str(key).toIntOrNull() ?: default
internal fun DataSnapshot.long(key: String): Long = str(key).toLongOrNull() ?: 0L

internal fun DataSnapshot.toUser() = UserEntity(
    uid = key.orEmpty(), username = "", displayName = str("displayName"), role = str("role", "student"), schoolId = str("schoolId"),
    createdAt = long("createdAt"), password = "",
    grade = str("grade", "1"), classNum = str("classNum", "1"), num = str("num", "1")
)
