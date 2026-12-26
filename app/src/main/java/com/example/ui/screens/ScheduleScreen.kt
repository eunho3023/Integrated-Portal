package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Schedule
import com.example.data.TermPlan
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// 종류와 순서는 웹(pages.js 의 KINDS)과 같습니다.
private val KINDS = linkedMapOf("숙제" to NeonAmber, "수행평가" to NeonCyan, "시험" to NeonRed, "행사" to NeonGreen)

private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.KOREAN).format(Date())
private fun parse(date: String): Date? = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.KOREAN).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(date) }.getOrNull()

/** 오늘부터 남은 날. 지났으면 음수입니다. */
private fun daysLeft(date: String): Long = ((parse(date)?.time ?: 0L) - (parse(today())?.time ?: 0L)) / 86_400_000L

private fun Schedule.whenText(): String {
    val left = daysLeft(date)
    return "${if (left < 0) "지남" else if (left == 0L) "D-DAY" else "D-$left"} · ${dayText(date)}"
}
private fun dayText(date: String): String =
    "$date (${parse(date)?.let { SimpleDateFormat("E", Locale.KOREAN).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(it) } ?: "?"})"

/** 나이스의 학사일정에서 그 학년에 있고 아직 끝나지 않은 것 */
private fun List<TermPlan>?.of(grade: String) = orEmpty().filter { grade.toIntOrNull() in it.grades && daysLeft(it.end) >= 0 }

/** 학사일정은 보기만 합니다. 웹의 termRow 와 같습니다. */
@Composable
private fun TermRow(p: TermPlan) {
    val left = daysLeft(p.date)
    Text("[학사일정]${if (p.rest) " 쉬는 날" else ""}", color = if (p.rest) NeonRed else NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Text(p.title, color = SpaceText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Text("${if (left < 0) "진행 중" else if (left == 0L) "D-DAY" else "D-$left"} · ${dayText(p.date)}${if (p.end == p.date) "" else " ~ ${dayText(p.end)}"}", color = SpaceTextSoft, fontSize = 11.sp)
}

/** 학년과 반을 고릅니다. 자기 반만 다루는 사람에게는 눌리지 않습니다. */
@Composable
fun ClassPick(grade: String, classNum: String, enabled: Boolean, onPick: (String, String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Triple(grade, "학년", 6), Triple(classNum, "반", 20)).forEach { (now, unit, max) ->
            Box(modifier = Modifier.weight(1f)) {
                var expanded by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("$now$unit", color = SpaceText) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (1..max).forEach { n -> DropdownMenuItem(text = { Text("$n$unit") }, onClick = { expanded = false; if (unit == "학년") onPick("$n", classNum) else onPick(grade, "$n") }) }
                }
            }
        }
    }
}

@Composable
private fun ScheduleRow(s: Schedule) {
    Text("[${s.kind}]${if (s.key == Schedule.WHOLE_SCHOOL) " 학교 전체" else ""}", color = KINDS[s.kind] ?: NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Text(s.title, color = SpaceText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Text(s.whenText(), color = SpaceTextSoft, fontSize = 11.sp)
}

/** 홈의 다가오는 일정. 없으면 보이지 않습니다. */
@Composable
fun HomeScheduleCard(viewModel: MainViewModel) {
    val coming = viewModel.mySchedules.collectAsState().value.orEmpty().filter { daysLeft(it.date) >= 0 }
    // 숙제와 시험이 밀리지 않게, 학사일정은 가장 가까운 하나만 아래에 보여 줍니다.
    val term = viewModel.termPlans.collectAsState().value.of(viewModel.scheduleHomeGrade())
    if (coming.isEmpty() && term.isEmpty()) return
    GlassmorphicCard(accentColor = NeonMagenta) {
        Text("🗓️ 다가오는 일정", color = NeonMagenta, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        coming.take(3).forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = NeonMagenta.copy(alpha = 0.2f))
            Column(Modifier.fillMaxWidth().clickable { viewModel.selectTab("schedule-tab") }.padding(vertical = 8.dp)) { ScheduleRow(s) }
        }
        term.firstOrNull()?.let { p ->
            if (coming.isNotEmpty()) HorizontalDivider(color = NeonMagenta.copy(alpha = 0.2f))
            Column(Modifier.fillMaxWidth().clickable { viewModel.selectTab("schedule-tab") }.padding(vertical = 8.dp)) { TermRow(p) }
        }
        if (coming.size > 3 || term.size > 1) TextButton(onClick = { viewModel.selectTab("schedule-tab") }) { Text("모두 보기 (${coming.size + term.size}개)", color = NeonCyan) }
    }
}

@Composable
fun ScheduleTab(viewModel: MainViewModel) {
    val all = viewModel.schedules.collectAsState().value
    val (grade, classNum) = viewModel.scheduleClass()
    var writing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Schedule?>(null) }
    var showPast by remember { mutableStateOf(false) }
    if (writing) ScheduleDialog(viewModel, null) { writing = false }
    editing?.let { s -> ScheduleDialog(viewModel, s) { editing = null } }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("🗓️ 숙제·시험 일정", color = NeonMagenta, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        ClassPick(grade, classNum, viewModel.isStaffUp(), viewModel::pickScheduleClass)
        if (viewModel.isLeaderUp()) MainButton("🗓️ 일정 쓰기", true, NeonMagenta) { writing = true }

        val (coming, past) = all.orEmpty().partition { daysLeft(it.date) >= 0 }
        val plans = viewModel.termPlans.collectAsState().value
        val term = plans.of(grade)
        if (all == null || (coming.isEmpty() && term.isEmpty())) Text(if (all == null) "불러오는 중…" else "다가오는 일정이 없어요.", color = SpaceTextSoft, fontSize = 13.sp)
        // 이미 시작한 학사일정은 오늘 자리에 둡니다.
        (coming.map { it.date to it } + term.map { maxOf(it.date, today()) to it }).sortedBy { it.first }.forEach { (_, x) ->
            if (x is Schedule) key(x.key, x.id) { ScheduleCard(viewModel, x) { editing = x } }
            else if (x is TermPlan) key(x) { GlassmorphicCard(accentColor = if (x.rest) NeonRed else NeonGreen) { TermRow(x) } }
        }
        if (plans == null) Text("학사일정을 불러오지 못했어요. 잠시 뒤 다시 불러올게요.", color = SpaceTextSoft, fontSize = 12.sp)
        if (past.isNotEmpty()) TextButton(onClick = { showPast = !showPast }) { Text(if (showPast) "지난 일정 닫기" else "지난 일정 ${past.size}개 보기", color = NeonCyan) }
        if (showPast) past.asReversed().forEach { s -> key(s.key, s.id) { ScheduleCard(viewModel, s) { editing = s } } }
    }
}

@Composable
private fun ScheduleCard(viewModel: MainViewModel, s: Schedule, onEdit: () -> Unit) = GlassmorphicCard(accentColor = NeonMagenta) {
    ScheduleRow(s)
    if (s.memo.isNotEmpty()) Text(s.memo, color = SpaceText, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
    if (viewModel.canEditSchedule(s)) Row {
        TextButton(onClick = onEdit) { Text("고치기", color = NeonCyan) }
        TextButton(onClick = askBeforeClear(s.title, "이 일정을 삭제할까요?", "삭제") { viewModel.deleteSchedule(s) }) { Text("삭제", color = NeonRed) }
    }
}

@Composable
private fun ScheduleDialog(viewModel: MainViewModel, schedule: Schedule?, onClose: () -> Unit) {
    // 저장이 늦어 다시 눌러도 같은 일정으로 저장되도록 번호와 반을 한 번만 정합니다.
    val id = remember { schedule?.id ?: System.currentTimeMillis() }
    val classKey = remember { schedule?.key ?: viewModel.scheduleKey() }
    var kind by remember { mutableStateOf(schedule?.kind ?: KINDS.keys.first()) }
    var title by remember { mutableStateOf(schedule?.title.orEmpty()) }
    var memo by remember { mutableStateOf(schedule?.memo.orEmpty()) }
    var date by remember { mutableStateOf(schedule?.date ?: today()) }
    var whole by remember { mutableStateOf(false) }
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText,
        focusedLabelColor = NeonMagenta, unfocusedLabelColor = SpaceTextSoft
    )
    Panel(if (schedule == null) "🗓️ ${classKey.replace("-", " ")} 일정 쓰기" else "✏️ 일정 고치기", NeonMagenta, onClose) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            KINDS.forEach { (name, color) ->
                FilterChip(selected = kind == name, onClick = { kind = name }, label = { Text(name) },
                    colors = FilterChipDefaults.filterChipColors(labelColor = SpaceTextSoft, selectedContainerColor = color.copy(alpha = 0.25f), selectedLabelColor = color))
            }
        }
        DateButton(date) { date = it }
        OutlinedTextField(title, { title = it.take(60) }, label = { Text("제목", fontSize = 12.sp) }, placeholder = { Text("수학 익힘책 32쪽") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(memo, { memo = it.take(1000) }, label = { Text("메모 (선택)", fontSize = 12.sp) }, minLines = 3, maxLines = 6, colors = colors, modifier = Modifier.fillMaxWidth())
        if (schedule == null && viewModel.isStaffUp()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { whole = !whole }) {
            Checkbox(checked = whole, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = NeonMagenta, checkmarkColor = Color.Black), modifier = Modifier.padding(8.dp))
            Text("학교 전체에 보이기", color = SpaceText, fontSize = 13.sp)
        }
        MainButton(if (schedule == null) "올리기" else "저장", title.isNotBlank(), NeonMagenta) {
            viewModel.saveSchedule(
                Schedule(id, if (whole) Schedule.WHOLE_SCHOOL else classKey, kind, title.trim(), memo.trim(), date, schedule?.authorName ?: viewModel.currentUser?.displayName.orEmpty()),
                schedule == null, onClose
            )
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("취소", color = SpaceTextSoft) }
    }
}
