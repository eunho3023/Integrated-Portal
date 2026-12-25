package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AttendanceEntity
import com.example.data.UserEntity
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

// "1학년-1반-7-이름". 웹의 studentKey, splitKey(pages.js)와 같습니다.
private val OWNER = Regex("^(\\d+)학년-(\\d+)반-(\\d+)-(.+)$")
private fun ownerKey(grade: String, classNum: String, num: String, name: String): String? {
    val (g, c, n) = listOf(grade, classNum, num).map { it.trim().toIntOrNull() }
    if (g == null || c == null || n == null || g !in 1..6 || c < 1 || n < 1 || name.isBlank()) return null
    return "${g}학년-${c}반-$n-${name.trim()}"
}
private fun UserEntity.recordKey() = ownerKey(grade, classNum, num, displayName)
fun recordOwnerText(owner: String): String = OWNER.find(owner)?.destructured?.let { (g, c, n, name) -> "${g}학년 ${c}반 ${n}번 $name" } ?: owner

private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

@Composable
fun RecordTab(viewModel: MainViewModel) {
    val records = viewModel.myRecords.collectAsState().value
    var showAll by remember { mutableStateOf(false) }
    // 교사에게는 이 메뉴가 없으므로, 역할이 바뀌면 홈으로 보냅니다.
    if (viewModel.isTeacher()) { LaunchedEffect(Unit) { viewModel.selectTab("home-tab") }; return }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("📋 내 기록", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (records == null) { Text("불러오는 중…", color = SpaceTextSoft, fontSize = 13.sp); return@Column }
        if (records.owner.isEmpty()) {
            GlassmorphicCard { Text("아직 볼 수 있는 기록이 없어요. 선생님이 회원 목록에서 본인이 맞는지 확인하면 여기에 보여요.", color = SpaceTextSoft, fontSize = 13.sp) }
            return@Column
        }
        GlassmorphicCard {
            Text(recordOwnerText(records.owner), color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("내 기록이 아니면 선생님께 알려 주세요.", color = SpaceTextSoft, fontSize = 12.sp)
        }
        GlassmorphicCard(accentColor = NeonPurple) {
            Text("⭐ 내 상벌점", color = NeonPurple, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("${signed(records.merits.sumOf { it.score })}점", color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            if (records.merits.isEmpty()) Text("아직 기록이 없어요.", color = SpaceTextSoft, fontSize = 12.sp)
            records.merits.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.reason, color = SpaceText, fontSize = 13.sp)
                        Text(m.date, color = SpaceTextSoft, fontSize = 11.sp)
                    }
                    Text(signed(m.score), color = if (m.score < 0) NeonRed else NeonGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
        GlassmorphicCard(accentColor = NeonGreen) {
            val days = records.attendances
            Text("📝 내 출석", color = NeonGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf("출석", "지각", "결석").forEach { k -> Text("$k ${days.count { it.status == k }}일", color = statusColor(k), fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
            val off = days.filter { it.status != "출석" }
            if (off.isEmpty()) Text("지각이나 결석이 없어요.", color = SpaceTextSoft, fontSize = 12.sp)
            (if (showAll) days else off).forEach { DayRow(it) }
            if (days.isNotEmpty()) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "지각과 결석만 보기" else "모든 출석 기록 ${days.size}일 보기", color = NeonCyan) }
        }
    }
}

private fun statusColor(status: String) = when (status) { "출석" -> NeonGreen; "지각" -> NeonAmber; else -> NeonRed }

@Composable
private fun DayRow(d: AttendanceEntity) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Text(d.date, color = SpaceText, fontSize = 13.sp, modifier = Modifier.weight(1f))
    Text(d.status, color = statusColor(d.status), fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

/** 번호와 이름은 학생이 스스로 고칠 수 있으므로, 교사가 본인이 맞는지 확인한 기록만 열어 줍니다. */
@Composable
internal fun RecordAccessDialog(viewModel: MainViewModel, member: UserEntity, access: Map<String, String>, onClose: () -> Unit) {
    val now = remember { access[member.uid] }
    val start = remember { now?.let { OWNER.find(it)?.groupValues?.drop(1) } ?: listOf(member.grade, member.classNum, member.num, member.displayName) }
    var grade by remember { mutableStateOf(start[0]) }
    var classNum by remember { mutableStateOf(start[1]) }
    var num by remember { mutableStateOf(start[2]) }
    var name by remember { mutableStateOf(start[3]) }
    var error by remember { mutableStateOf<String?>(null) }
    Panel("📋 ${member.displayName}님에게 보여 줄 기록", NeonGreen, onClose) {
        Text("이 학생이 맞는지 꼭 확인해 주세요. 출석 명단과 상벌점에 적은 이름과 똑같아야 기록이 보여요.", color = SpaceTextSoft, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Field(grade, "학년", Modifier.weight(1f), KeyboardType.Number) { grade = it.take(1) }
            Field(classNum, "반", Modifier.weight(1f), KeyboardType.Number) { classNum = it.take(2) }
            Field(num, "번호", Modifier.weight(1f), KeyboardType.Number) { num = it.take(2) }
        }
        Field(name, "이름") { name = it.take(30) }
        error?.let { Text(it, color = NeonAmber, fontSize = 13.sp) }
        MainButton("기록 열기", true, NeonGreen) {
            val key = ownerKey(grade, classNum, num, name)
            error = when {
                key == null -> "학년, 반, 번호, 이름을 다시 확인해 주세요."
                access.any { it.key != member.uid && it.value == key } -> "다른 회원에게 이미 열어 준 기록이에요. 번호와 이름을 확인해 주세요."
                else -> { viewModel.setRecordAccess(mapOf(member.uid to key), "📋 기록을 열었어요.", onClose); null }
            }
        }
        if (now != null) TextButton(onClick = { viewModel.setRecordAccess(mapOf(member.uid to null), "📋 기록을 닫았어요.", onClose) }, modifier = Modifier.fillMaxWidth()) { Text("더 이상 보여 주지 않기", color = NeonRed) }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("취소", color = SpaceTextSoft) }
    }
}

@Composable
internal fun OpenAllRecords(viewModel: MainViewModel, members: List<UserEntity>, access: Map<String, String>) {
    // 같은 번호와 이름을 쓰는 회원이 둘이면 누가 진짜인지 모르므로 한꺼번에 열지 않습니다.
    val waiting = members.filter { it.role != "teacher" && it.uid !in access }.mapNotNull { m -> m.recordKey()?.let { m.uid to it } }
    val keys = waiting.map { it.second } + access.values
    val ready = waiting.filter { (_, key) -> keys.count { it == key } == 1 }
    if (ready.isEmpty()) return
    var asking by remember { mutableStateOf(false) }
    TextButton(onClick = { asking = true }) { Text("아직 안 연 학생 ${ready.size}명 기록 열기", color = NeonGreen) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false }, containerColor = PanelSolid,
        title = { Text("학생에게 자기 상벌점과 출석을 보여 줄까요?", color = SpaceText, fontSize = 16.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("번호와 이름이 본인이 맞는지 확인해 주세요.", color = SpaceTextSoft, fontSize = 13.sp)
                ready.forEach { Text(recordOwnerText(it.second), color = SpaceText, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(onClick = { asking = false; viewModel.setRecordAccess(ready.toMap(), "📋 기록을 열었어요.") }) { Text("모두 맞아요", color = NeonGreen) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("취소", color = SpaceTextSoft) } }
    )
}
