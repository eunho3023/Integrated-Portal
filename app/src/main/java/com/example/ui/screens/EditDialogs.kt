package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FundEntity
import com.example.data.MeritLogEntity
import com.example.data.RosterNameEntity
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** "✏️ 선생님 고침 · 12월 25일 21:10". 고친 적이 없으면 아무것도 보이지 않습니다. 웹의 editedLine(pages.js)과 같습니다. */
@Composable
internal fun EditedLine(by: String?, at: Long?) {
    if (at != null) Text("✏️ ${by.orEmpty()} 고침 · ${SimpleDateFormat("M월 d일 HH:mm", Locale.KOREAN).format(Date(at))}", color = SpaceTextSoft, fontSize = 11.sp)
}

/** 누르면 달력이 열리는 날짜 칸 ("2026-12-25"). */
@Composable
internal fun DateButton(date: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        val now = Calendar.getInstance().apply { date.split("-").mapNotNull { it.toIntOrNull() }.let { if (it.size == 3) set(it[0], it[1] - 1, it[2]) } }
        android.app.DatePickerDialog(context, { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show()
    }, modifier = Modifier.fillMaxWidth()) { Text("📅 날짜: $date", color = SpaceText) }
}

@Composable
private fun EditField(label: String, value: String, accent: Color, modifier: Modifier = Modifier.fillMaxWidth(), digits: Int = 0, max: Int = 100, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, { if (digits == 0) onChange(it.take(max)) else if (it.length <= digits && it.all { c -> c in '0'..'9' }) onChange(it) },
        label = { Text(label, fontSize = 12.sp) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = if (digits > 0) KeyboardType.Number else KeyboardType.Text),
        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText,
            focusedLabelColor = accent, unfocusedLabelColor = SpaceTextSoft)
    )

/** 한 가지를 고치는 창. 저장을 눌러야만 저장합니다. */
@Composable
internal fun OneFieldDialog(title: String, label: String, value: String, max: Int, allowBlank: Boolean = false, onClose: () -> Unit, extra: @Composable () -> Unit = {}, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = PanelSolid,
        title = { Text(title, color = SpaceText, fontSize = 16.sp) },
        text = { Column { EditField(label, text, NeonCyan, max = max) { text = it }; extra() } },
        confirmButton = { TextButton(onClick = { onSave(text.trim()); onClose() }, enabled = allowBlank || text.isNotBlank()) { Text("저장", color = if (allowBlank || text.isNotBlank()) NeonCyan else SpaceTextSoft) } },
        dismissButton = { TextButton(onClick = onClose) { Text("취소", color = SpaceTextSoft) } }
    )
}

/** 출석·교복 점검 명단의 이름 한 칸. 누르면 고치는 창이 열립니다. */
@Composable
internal fun RosterNameCell(viewModel: MainViewModel, student: RosterNameEntity, modifier: Modifier) {
    var editing by remember(student.id) { mutableStateOf<RosterNameEntity?>(null) }
    Text(student.name.ifBlank { "+ 이름" }, color = if (student.name.isBlank()) SpaceTextSoft else SpaceText, fontSize = 13.sp,
        modifier = modifier.clickable(onClickLabel = "이름 고치기") { editing = student }.padding(vertical = 10.dp))
    editing?.let { s ->
        OneFieldDialog("${s.grade} ${s.classNum} ${s.num}번 이름", "이름", s.name, 30, onClose = { editing = null }, extra = {
            if (s.name.isNotBlank()) TextButton(onClick = askBeforeClear("${s.num}번 ${s.name} 학생을 명단에서 빼요. 점검한 기록은 그대로 남아요.", "명단에서 뺄까요?", "빼기") { viewModel.removeRosterName(s); editing = null }) { Text("명단에서 빼기", color = NeonRed) }
        }) { viewModel.saveRosterName(s.grade, s.classNum, s.num, it) }
    }
}

@Composable
private fun PlusMinus(plus: String, minus: String, value: String, onPick: (String) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(plus to NeonGreen, minus to NeonRed).forEach { (name, color) ->
            FilterChip(selected = value == name, onClick = { onPick(name) }, label = { Text(name) },
                colors = FilterChipDefaults.filterChipColors(labelColor = SpaceTextSoft, selectedContainerColor = color.copy(alpha = 0.25f), selectedLabelColor = color))
        }
    }

@Composable
internal fun MeritEditDialog(viewModel: MainViewModel, log: MeritLogEntity, onClose: () -> Unit) {
    var grade by remember { mutableStateOf(log.grade.removeSuffix("학년")) }
    var classNum by remember { mutableStateOf(log.classNum.removeSuffix("반")) }
    var num by remember { mutableStateOf(log.num) }
    var name by remember { mutableStateOf(log.name) }
    var kind by remember { mutableStateOf(if (log.score < 0) "벌점" else "상점") }
    var score by remember { mutableStateOf(abs(log.score).toString()) }
    var reason by remember { mutableStateOf(log.reason) }
    var date by remember { mutableStateOf(log.date) }
    Panel("✏️ 상벌점 고치기", NeonPurple, onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EditField("학년", grade, NeonPurple, Modifier.weight(1f), 1) { grade = it }
            EditField("반", classNum, NeonPurple, Modifier.weight(1f), 2) { classNum = it }
            EditField("번호", num, NeonPurple, Modifier.weight(1f), 2) { num = it }
        }
        EditField("이름", name, NeonPurple, max = 30) { name = it }
        PlusMinus("상점", "벌점", kind) { kind = it }
        EditField("점수", score, NeonPurple, digits = 3) { score = it }
        EditField("부여 사유", reason, NeonPurple) { reason = it }
        DateButton(date) { date = it }
        val g = grade.toIntOrNull() ?: 0; val c = classNum.toIntOrNull() ?: 0; val n = num.toIntOrNull() ?: 0; val s = score.toIntOrNull() ?: 0
        MainButton("저장", g in 1..6 && c in 1..30 && n > 0 && s > 0 && name.isNotBlank() && reason.isNotBlank(), NeonPurple) {
            viewModel.editMeritLog(log.copy(grade = "${g}학년", classNum = "${c}반", num = "$n", name = name.trim(), score = if (kind == "벌점") -s else s, reason = reason.trim(), date = date))
            onClose()
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("취소", color = SpaceTextSoft) }
    }
}

@Composable
internal fun FundEditDialog(viewModel: MainViewModel, fund: FundEntity, onClose: () -> Unit) {
    var type by remember { mutableStateOf(fund.type) }
    var title by remember { mutableStateOf(fund.title) }
    var amount by remember { mutableStateOf(fund.amount.toString()) }
    var memo by remember { mutableStateOf(fund.memo) }
    var date by remember { mutableStateOf(fund.date) }
    Panel("✏️ 학급비 내역 고치기", NeonCyan, onClose) {
        PlusMinus("수입", "지출", type) { type = it }
        EditField("항목명", title, NeonCyan, max = 50) { title = it }
        EditField("금액 (원)", amount, NeonCyan, digits = 9) { amount = it }
        EditField("비고 (선택)", memo, NeonCyan) { memo = it }
        DateButton(date) { date = it }
        val won = amount.toIntOrNull() ?: 0
        MainButton("저장", won > 0 && title.isNotBlank(), NeonCyan) {
            viewModel.editFund(fund.copy(type = type, title = title.trim(), amount = won, memo = memo.trim(), date = date))
            onClose()
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("취소", color = SpaceTextSoft) }
    }
}
