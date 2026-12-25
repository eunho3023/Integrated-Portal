package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Notice
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

private fun Notice.heading() = if (pinned) "📌 $title" else title

/** 홈 맨 위의 공지. 공지가 없으면 교사에게만 보입니다. */
@Composable
fun HomeNoticeCard(viewModel: MainViewModel) {
    val notices = viewModel.notices.collectAsState().value ?: return
    if (notices.isEmpty() && !viewModel.isTeacher()) return
    var writing by remember { mutableStateOf(false) }
    if (writing) NoticeDialog(viewModel, null) { writing = false }

    GlassmorphicCard(accentColor = NeonAmber) {
        Text("📢 공지사항", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        if (notices.isEmpty()) Text("아직 공지가 없어요. 올리면 모두의 홈 맨 위에 보여요.", color = SpaceTextSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        notices.take(3).forEachIndexed { i, n ->
            if (i > 0) HorizontalDivider(color = NeonAmber.copy(alpha = 0.2f))
            Column(Modifier.fillMaxWidth().clickable { viewModel.selectTab("notice-tab") }.padding(vertical = 8.dp)) {
                Text(n.heading(), color = SpaceText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("${n.date} · ${n.authorName}", color = SpaceTextSoft, fontSize = 11.sp)
            }
        }
        Row {
            if (notices.size > 3) TextButton(onClick = { viewModel.selectTab("notice-tab") }) { Text("모두 보기 (${notices.size}개)", color = NeonCyan) }
            if (viewModel.isTeacher()) TextButton(onClick = { writing = true }) { Text("공지 쓰기", color = NeonAmber) }
        }
    }
}

@Composable
fun NoticeTab(viewModel: MainViewModel) {
    val notices by viewModel.notices.collectAsState()
    var writing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Notice?>(null) }
    if (writing) NoticeDialog(viewModel, null) { writing = false }
    editing?.let { n -> NoticeDialog(viewModel, n) { editing = null } }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("📢 공지사항", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (viewModel.isTeacher()) MainButton("📢 공지 쓰기", true, NeonAmber) { writing = true }
        val list = notices
        if (list.isNullOrEmpty()) Text(if (list == null) "불러오는 중…" else "아직 공지가 없어요.", color = SpaceTextSoft, fontSize = 13.sp)
        else list.forEach { n ->
            key(n.id) {
                GlassmorphicCard(accentColor = NeonAmber) {
                    Text(n.heading(), color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("${n.date} · ${n.authorName}", color = SpaceTextSoft, fontSize = 11.sp)
                    SelectionContainer { Text(n.content, color = SpaceText, fontSize = 13.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)) }
                    if (viewModel.isTeacher()) Row {
                        TextButton(onClick = { editing = n }) { Text("고치기", color = NeonCyan) }
                        TextButton(onClick = askBeforeClear(n.title, "이 공지를 삭제할까요?", "삭제") { viewModel.deleteNotice(n) }) { Text("삭제", color = NeonRed) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeDialog(viewModel: MainViewModel, notice: Notice?, onClose: () -> Unit) {
    // 저장이 늦어 다시 눌러도 같은 공지로 저장되도록 번호를 한 번만 정합니다.
    val id = remember { notice?.id ?: System.currentTimeMillis() }
    var title by remember { mutableStateOf(notice?.title.orEmpty()) }
    var content by remember { mutableStateOf(notice?.content.orEmpty()) }
    var pinned by remember { mutableStateOf(notice?.pinned ?: false) }
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText,
        focusedLabelColor = NeonAmber, unfocusedLabelColor = SpaceTextSoft
    )
    Panel(if (notice == null) "📢 공지 쓰기" else "✏️ 공지 고치기", NeonAmber, onClose) {
        OutlinedTextField(title, { title = it.take(80) }, label = { Text("제목", fontSize = 12.sp) }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(content, { content = it.take(3000) }, label = { Text("내용", fontSize = 12.sp) }, minLines = 5, maxLines = 10, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { pinned = !pinned }) {
            Checkbox(checked = pinned, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = NeonAmber, checkmarkColor = Color.Black), modifier = Modifier.padding(8.dp))
            Text("📌 맨 위에 고정", color = SpaceText, fontSize = 13.sp)
        }
        MainButton(if (notice == null) "올리기" else "저장", title.isNotBlank() && content.isNotBlank(), NeonAmber) {
            viewModel.saveNotice(
                Notice(id, title.trim(), content.trim(), pinned, notice?.authorName ?: viewModel.currentUser?.displayName.orEmpty(), notice?.date ?: java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREAN).format(java.util.Date())),
                notice == null, onClose
            )
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("취소", color = SpaceTextSoft) }
    }
}
