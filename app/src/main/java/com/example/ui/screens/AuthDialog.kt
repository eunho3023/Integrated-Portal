package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.AuthRepository
import com.example.data.NeisSchool
import com.example.data.UserEntity
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@Composable
internal fun Field(
    value: String, label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label, fontSize = 12.sp) },
    singleLine = true,
    visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = type),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
        focusedTextColor = SpaceText, unfocusedTextColor = SpaceText,
        focusedLabelColor = NeonCyan, unfocusedLabelColor = SpaceTextSoft
    ),
    modifier = modifier
)

@Composable
internal fun MainButton(text: String, enabled: Boolean, color: Color = NeonCyan, onClick: () -> Unit) = Button(
    onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black)
) { Text(text, fontWeight = FontWeight.Bold) }

@Composable
internal fun Panel(title: String, accent: Color, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth().border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = PanelSolid), shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(title, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                content()
            }
        }
    }

@Composable
fun AuthModalDialog(viewModel: MainViewModel) {
    val close = { viewModel.isAuthModalVisible = false }
    if (viewModel.needsSchool) SchoolConnectDialog(viewModel, close) else SignInDialog(viewModel, close)
}

@Composable
private fun SignInDialog(viewModel: MainViewModel, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf("login") } // login, signup, reset
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val done: (String?) -> Unit = { busy = false; message = it }

    Panel(when (mode) { "signup" -> "🔐 회원가입"; "reset" -> "🔐 비밀번호 재설정"; else -> "🔐 로그인" }, NeonCyan, onDismiss) {
        Text("웹과 앱에서 같은 계정을 씁니다.", color = SpaceTextSoft, fontSize = 12.sp)
        Field(email, if (mode == "login") "이메일 (예전 회원은 아이디)" else "이메일", type = KeyboardType.Email) { email = it }
        if (mode != "reset") Field(password, if (mode == "signup") "비밀번호 (8자 이상)" else "비밀번호", type = KeyboardType.Password) { password = it }
        if (mode == "signup") Field(again, "비밀번호 확인", type = KeyboardType.Password) { again = it }
        if (mode != "reset") Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { viewModel.setAutoLogin(!viewModel.isAutoLoginEnabled) }
        ) {
            Checkbox(checked = viewModel.isAutoLoginEnabled, onCheckedChange = { viewModel.setAutoLogin(it) })
            Text("이 폰에서 로그인 유지", color = SpaceText, fontSize = 13.sp)
        }
        message?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }

        val filled = email.isNotBlank() && (mode == "reset" || password.isNotEmpty())
        MainButton(if (busy) "잠시만요…" else when (mode) { "signup" -> "가입하기"; "reset" -> "재설정 메일 보내기"; else -> "로그인" }, filled && !busy) {
            message = null
            when {
                mode == "signup" && password != again -> message = "비밀번호 확인이 서로 달라요."
                mode == "signup" -> { busy = true; viewModel.signUp(email, password, done) }
                mode == "reset" -> { busy = true; viewModel.sendPasswordReset(email) { done(it ?: "가입된 이메일이면 재설정 메일이 도착해요.") } }
                else -> { busy = true; viewModel.login(email, password, done) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val go: (String) -> Unit = { mode = it; message = null }
            TextButton(onClick = { go(if (mode == "login") "signup" else "login") }) {
                Text(if (mode == "login") "회원가입" else "로그인으로", color = NeonCyan, fontSize = 13.sp)
            }
            if (mode == "login") TextButton(onClick = { go("reset") }) { Text("비밀번호를 잊었어요", color = SpaceTextSoft, fontSize = 13.sp) }
            TextButton(onClick = onDismiss) { Text("닫기", color = SpaceTextSoft, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun SchoolConnectDialog(viewModel: MainViewModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var classNum by remember { mutableStateOf("") }
    var num by remember { mutableStateOf("") }
    var schoolName by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<NeisSchool>>(emptyList()) }
    var picked by remember { mutableStateOf<NeisSchool?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val done: (String?) -> Unit = { busy = false; message = it }

    Panel("🏫 학교 연결", NeonCyan, onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !creating, onClick = { creating = false; message = null }, label = { Text("초대 코드로 참여") })
            FilterChip(selected = creating, onClick = { creating = true; message = null }, label = { Text("새 학교 만들기") })
        }
        Field(name, "이름") { name = it.take(30) }
        if (!creating) {
            Field(code, "초대 코드 8자리") { code = it.uppercase().take(8) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(grade, "학년", Modifier.weight(1f), KeyboardType.Number) { grade = it.take(2) }
                Field(classNum, "반", Modifier.weight(1f), KeyboardType.Number) { classNum = it.take(2) }
                Field(num, "번호", Modifier.weight(1f), KeyboardType.Number) { num = it.take(2) }
            }
            Text("학생으로 참여합니다. 반장·학생회·교사 역할은 학교의 교사가 정해 줍니다.", color = SpaceTextSoft, fontSize = 12.sp)
            message?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }
            MainButton(if (busy) "잠시만요…" else "참여하기", !busy && name.isNotBlank() && code.isNotBlank()) {
                busy = true; message = null
                viewModel.joinSchool(code, name, grade, classNum, num, done)
            }
        } else {
            Field(schoolName, "학교 이름") { schoolName = it.take(60); picked = null }
            OutlinedButton(
                enabled = !busy && schoolName.isNotBlank(), modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, NeonCyan),
                onClick = {
                    busy = true; message = null
                    scope.launch {
                        try {
                            results = viewModel.findSchools(schoolName)
                            message = if (results.isEmpty()) "찾은 학교가 없어요. 이 이름 그대로 만들 수도 있어요." else null
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = AuthRepository.message(e)
                        }
                        busy = false
                    }
                }
            ) { Text("교육청 자료에서 찾기 (급식 연결)", color = NeonCyan, fontSize = 13.sp) }
            results.forEach { s ->
                Column(
                    Modifier.fillMaxWidth()
                        .border(1.dp, if (s == picked) NeonCyan else SpaceTextSoft.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .clickable { picked = s; schoolName = s.name }.padding(10.dp)
                ) {
                    Text((if (s == picked) "✓ " else "") + s.name, color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(s.address, color = SpaceTextSoft, fontSize = 11.sp)
                }
            }
            Text("만든 사람이 이 학교의 교사(관리자)가 됩니다.", color = SpaceTextSoft, fontSize = 12.sp)
            message?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }
            MainButton(if (busy) "잠시만요…" else "학교 만들기", !busy && name.isNotBlank() && schoolName.isNotBlank()) {
                busy = true; message = null
                viewModel.createSchool(schoolName, picked, name, done)
            }
        }
        TextButton(onClick = { viewModel.logout() }) { Text("다른 계정으로 로그인", color = SpaceTextSoft, fontSize = 13.sp) }
    }
}

@Composable
fun WithdrawDialog(viewModel: MainViewModel, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Panel("⚠️ 회원 탈퇴", NeonRed, onDismiss) {
        Text("계정과 회원 정보가 영구히 삭제되며 되돌릴 수 없습니다. 지금 학교의 오답노트는 함께 지워지고, 학교에 남긴 다른 기록은 그대로 남습니다.", color = SpaceText, fontSize = 13.sp, lineHeight = 19.sp)
        Field(password, "비밀번호 확인", type = KeyboardType.Password) { password = it }
        message?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }
        MainButton(if (busy) "잠시만요…" else "탈퇴하기", !busy && password.isNotEmpty(), NeonRed) {
            busy = true
            viewModel.withdrawUser(password) { busy = false; message = it; if (it == null) onDismiss() }
        }
        TextButton(onClick = onDismiss) { Text("취소", color = SpaceTextSoft) }
    }
}

private val roleNames = listOf("student" to "학생", "leader" to "반장·실장", "staff" to "학생회·부장", "teacher" to "교사")

/** 교사용: 초대 코드 공유와 역할 지정 */
@Composable
fun SchoolManageCard(viewModel: MainViewModel) {
    val context = LocalContext.current
    val school = viewModel.currentSchool
    val members by viewModel.allUsers.collectAsState()
    var open by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<UserEntity?>(null) }
    var moving by remember { mutableStateOf<UserEntity?>(null) }
    var opening by remember { mutableStateOf<UserEntity?>(null) }
    var promoting by remember { mutableStateOf<Pair<UserEntity, String>?>(null) }
    var word by remember { mutableStateOf("") }
    val given by viewModel.recordAccess.collectAsState()
    // 학교를 떠난 사람에게 남은 권한은 세지 않습니다.
    val access = given?.filterKeys { id -> members.any { it.uid == id } }

    GlassmorphicCard(accentColor = NeonAmber) {
        Text("👩‍🏫 학교 관리", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("초대 코드 ", color = SpaceTextSoft, fontSize = 13.sp)
            Text(school?.inviteCode.orEmpty(), color = SpaceText, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("초대 코드", school?.inviteCode.orEmpty()))
                viewModel.showToast("📋 초대 코드를 복사했습니다.")
            }) { Text("복사", color = NeonCyan) }
        }
        TextButton(onClick = askBeforeClear("지금 코드로는 더 이상 가입할 수 없어요. 이미 가입한 사람은 그대로예요.", "초대 코드를 새로 만들까요?", "새로 만들기") { viewModel.changeInviteCode() }) { Text("새 코드 만들기", color = NeonAmber) }
        TextButton(onClick = { open = !open }) { Text(if (open) "회원 목록 닫기" else "회원 ${members.size}명 역할 정하기", color = NeonAmber) }
        if (open) Field(word, "이름 검색") { word = it }
        if (open) members.filter { word.trim() in it.displayName }.sortedWith(compareBy({ it.role != "teacher" }, { it.grade.toIntOrNull() }, { it.classNum.toIntOrNull() }, { it.num.toIntOrNull() }, { it.displayName })).forEach { m ->
            val isMe = m.uid == viewModel.currentUser?.uid
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(m.displayName + if (isMe) " (나)" else "", color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (m.role != "teacher") {
                        Text("${m.grade}학년 ${m.classNum}반 ${m.num}번", color = SpaceTextSoft, fontSize = 11.sp)
                        access?.get(m.uid)?.let { Text("📋 ${recordOwnerText(it)} 기록 보는 중", color = NeonGreen, fontSize = 11.sp) }
                    }
                }
                Box {
                    var menu by remember { mutableStateOf(false) }
                    TextButton(onClick = { menu = true }, enabled = !isMe) {
                        Text(roleNames.firstOrNull { it.first == m.role }?.second ?: m.role, color = if (isMe) SpaceTextSoft else NeonCyan, fontSize = 13.sp)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        roleNames.forEach { (role, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; if (role != m.role) promoting = m to role })
                        }
                        if (m.role != "teacher") DropdownMenuItem(text = { Text("학년·반 바꾸기", color = NeonAmber) }, onClick = { menu = false; moving = m })
                        if (m.role != "teacher" && access != null) DropdownMenuItem(text = { Text("내 기록 열어 주기", color = NeonGreen) }, onClick = { menu = false; opening = m })
                        DropdownMenuItem(text = { Text("내보내기", color = NeonRed) }, onClick = { menu = false; removing = m })
                    }
                }
            }
        }
        access?.let { if (open) OpenAllRecords(viewModel, members, it) }
    }
    promoting?.let { (m, role) ->
        fun label(r: String) = roleNames.firstOrNull { it.first == r }?.second ?: r
        AlertDialog(
            onDismissRequest = { promoting = null }, containerColor = PanelSolid,
            title = { Text("${m.displayName}님의 역할을 바꿀까요?", color = SpaceText, fontSize = 16.sp) },
            text = { Text("'${label(m.role)}'에서 '${label(role)}'(으)로 바뀝니다." + if (role == "teacher") "\n\n교사는 모든 기록을 보고 지울 수 있고, 다른 사람의 역할도 바꿀 수 있어요." else "", color = SpaceTextSoft, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { viewModel.setMemberRole(m, role); promoting = null }) { Text("바꾸기", color = if (role == "teacher") NeonRed else NeonCyan) } },
            dismissButton = { TextButton(onClick = { promoting = null }) { Text("취소", color = SpaceTextSoft) } }
        )
    }
    opening?.let { m -> RecordAccessDialog(viewModel, m, access.orEmpty()) { opening = null } }
    moving?.let { m ->
        var grade by remember(m.uid) { mutableStateOf(m.grade) }
        var classNum by remember(m.uid) { mutableStateOf(m.classNum) }
        var num by remember(m.uid) { mutableStateOf(m.num) }
        var error by remember(m.uid) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { moving = null }, containerColor = PanelSolid,
            title = { Text("${m.displayName}님의 학년과 반", color = SpaceText, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Field(grade, "학년", Modifier.weight(1f), KeyboardType.Number) { grade = it.take(2) }
                        Field(classNum, "반", Modifier.weight(1f), KeyboardType.Number) { classNum = it.take(2) }
                        Field(num, "번호", Modifier.weight(1f), KeyboardType.Number) { num = it.take(2) }
                    }
                    error?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.setMemberClass(m, grade, classNum, num) { error = it; if (it == null) moving = null } }) { Text("저장", color = NeonCyan) } },
            dismissButton = { TextButton(onClick = { moving = null }) { Text("취소", color = SpaceTextSoft) } }
        )
    }
    removing?.let { m ->
        var newCode by remember(m.uid) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { removing = null }, containerColor = PanelSolid,
            title = { Text("${m.displayName}님을 내보낼까요?", color = SpaceText, fontSize = 16.sp) },
            text = {
                Column {
                    Text("학교 자료를 볼 수 없게 됩니다. 지금 초대 코드를 알고 있으면 다시 들어올 수 있어요.", color = SpaceTextSoft, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { newCode = !newCode }) {
                        Checkbox(checked = newCode, onCheckedChange = { newCode = it })
                        Text("초대 코드도 새로 만들기", color = SpaceText, fontSize = 13.sp)
                    }
                    Text("새로 만들면 예전 코드로는 아무도 가입할 수 없어요. 이미 가입한 사람은 그대로예요.", color = SpaceTextSoft, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.removeMember(m, newCode); removing = null }) { Text("내보내기", color = NeonRed) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("취소", color = SpaceTextSoft) } }
        )
    }
}

/** 권한이 없는 사람에게 보여 주는 안내 */
/** 전체 삭제처럼 되돌릴 수 없는 일을 하기 전에 한 번 더 묻습니다. 돌려준 함수를 버튼의 onClick 에 넣습니다. */
@Composable
fun askBeforeClear(message: String, title: String = "모두 지울까요?", yes: String = "모두 지우기", work: () -> Unit): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(title, color = SpaceText, fontWeight = FontWeight.Bold) },
        text = { Text("$message\n되돌릴 수 없어요.", color = SpaceTextSoft, fontSize = 13.sp) },
        confirmButton = { TextButton(onClick = { asking = false; work() }) { Text(yes, color = NeonRed, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("취소", color = SpaceTextSoft) } }
    )
    return { asking = true }
}

@Composable
fun NoPermissionCard(title: String, who: String, accent: Color) = GlassmorphicCard(accentColor = accent) {
    Text("🔒 $title", color = accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    Text("$who 이상만 이용할 수 있습니다. 역할은 학교의 교사가 정해 줍니다.", color = SpaceTextSoft, fontSize = 12.sp)
}
