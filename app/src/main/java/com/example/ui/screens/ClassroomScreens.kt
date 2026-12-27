package com.example.ui.screens

import android.app.Dialog
import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.*
import com.example.viewmodel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ClassroomScreens(
    viewModel: MainViewModel,
    tabId: String,
    modifier: Modifier = Modifier
) {
    key(tabId) {
        Box(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            when (tabId) {
                "record-tab" -> RecordTab(viewModel)
                "schedule-tab" -> ScheduleTab(viewModel)
                "notice-tab" -> NoticeTab(viewModel)
                "clean-tab" -> CleanTab(viewModel)
                "fund-tab" -> FundTab(viewModel)
                "vote-tab" -> VoteTab(viewModel)
                "seat-tab" -> SeatTab(viewModel)
                "lost-tab" -> LostTab(viewModel)
            }
        }
    }
}

// -----------------------------------------------------------------
// CLEANING DUTY SCREEN
// -----------------------------------------------------------------
@Composable
fun CleanTab(viewModel: MainViewModel) {
    val cleanZones by viewModel.cleanZones.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var newZoneName by remember { mutableStateOf("") }
    var newZoneAssignee by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<CleanZoneEntity?>(null) }
    editing?.let { z -> OneFieldDialog("${z.zone} 담당", "담당 (비우면 담당 없음)", z.assignee, 40, allowBlank = true, onClose = { editing = null }) { viewModel.updateCleanAssignee(z, it) } }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🧹 구역별 청소 당번표", color = NeonRed, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (viewModel.isLeaderUp()) Row {
                Button(
                    onClick = { showAddDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.15f), contentColor = NeonRed),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("구역 추가", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = askBeforeClear("모든 구역을 아직 안 한 것으로 바꿔요.", "오늘 완료 표시를 모두 지울까요?", "초기화") { viewModel.resetCleanZonesToday() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.05f), contentColor = SpaceTextSoft),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("오늘 완료 초기화", fontSize = 11.sp)
                }
            }
        }

        if (cleanZones.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("🧹 등록된 청소 구역이 없습니다.${if (viewModel.isLeaderUp()) " 구역 추가를 눌러보세요." else ""}", color = SpaceTextSoft, fontSize = 13.sp)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelSolid)
                    .border(1.dp, NeonRed.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            ) {
                cleanZones.forEachIndexed { index, zone ->
                    val isDone = zone.doneDate == viewModel.todayDateString

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.5f)) {
                            Text(zone.zone, color = SpaceText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "담당: ${zone.assignee.ifBlank { "없음" }}${if (viewModel.isLeaderUp()) " ✏️" else ""}", color = SpaceTextSoft, fontSize = 12.sp,
                                modifier = Modifier.clickable(enabled = viewModel.isLeaderUp(), onClickLabel = "담당 고치기") { editing = zone }.padding(vertical = 8.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.weight(1.2f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { viewModel.toggleCleanZoneStatus(zone) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDone) NeonGreen.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.05f),
                                    contentColor = if (isDone) NeonGreen else SpaceTextSoft
                                ),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.height(28.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Text(if (isDone) "✅ 완료됨" else "☐ 미완료", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            if (viewModel.isLeaderUp()) key(zone.id) { IconButton(onClick = askBeforeClear(zone.zone, "이 청소 구역을 삭제할까요?", "삭제") { viewModel.deleteCleanZone(zone) }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = "${zone.zone} 구역 삭제", tint = NeonRed, modifier = Modifier.size(16.dp))
                            } }
                        }
                    }

                    if (index < cleanZones.lastIndex) {
                        HorizontalDivider(color = Color(0x118CAEC6))
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("🧹 새 청소 구역 등록", color = SpaceText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newZoneName,
                        onValueChange = { newZoneName = it },
                        placeholder = { Text("예: 복도 창틀, 교실 칠판") },
                        label = { Text("청소 구역 명칭") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                    )
                    OutlinedTextField(
                        value = newZoneAssignee,
                        onValueChange = { newZoneAssignee = it },
                        placeholder = { Text("예: 홍길동, 김철수") },
                        label = { Text("청소 담당 학생") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                    )
                }
            },
            confirmButton = {
                val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                TextButton(onClick = {
                    if (newZoneName.isEmpty()) return@TextButton
                    viewModel.addCleanZone(newZoneName, newZoneAssignee)
                    showAddDialog = false
                    newZoneName = ""
                    newZoneAssignee = ""
                    keyboardController?.hide()
                    focusManager.clearFocus()
                }) {
                    Text("추가", color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("취소", color = SpaceTextSoft)
                }
            }
        )
    }
}

// -----------------------------------------------------------------
// CLASS EXPENSES SCREEN
// -----------------------------------------------------------------
@Composable
fun FundTab(viewModel: MainViewModel) {
    var editing by remember { mutableStateOf<FundEntity?>(null) }
    editing?.let { FundEditDialog(viewModel, it) { editing = null } }
    val funds by viewModel.funds.collectAsState()
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    var fType by remember { mutableStateOf("수입") }
    var fTitle by remember { mutableStateOf("") }
    var fAmount by remember { mutableStateOf("") }
    var fMemo by remember { mutableStateOf("") }

    val incomeTotal = funds.filter { it.type == "수입" }.sumOf { it.amount }
    val expenseTotal = funds.filter { it.type == "지출" }.sumOf { it.amount }
    val balance = incomeTotal - expenseTotal

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!viewModel.fundUnlocked) {
            NoPermissionCard("학급비 장부", "학생회", NeonCyan)
        } else {
            // Dashboard Summary
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelSolid)
                        .border(1.dp, NeonGreen.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("💰 누적 수입", color = SpaceTextSoft, fontSize = 11.sp)
                        Text("+${incomeTotal.toLocaleString()}원", color = NeonGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelSolid)
                        .border(1.dp, NeonRed.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("💸 누적 지출", color = SpaceTextSoft, fontSize = 11.sp)
                        Text("-${expenseTotal.toLocaleString()}원", color = NeonRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelSolid)
                        .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🏦 현재 잔액", color = SpaceTextSoft, fontSize = 11.sp)
                        Text("${balance.toLocaleString()}원", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }

            // Expense log input
            GlassmorphicCard(accentColor = NeonCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("💰 학급 자금 변동 내역 등록", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Type selector
                    Box(modifier = Modifier.weight(1f)) {
                        var expanded by remember { mutableStateOf(false) }
                        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(fType, color = SpaceText)
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("수입", "지출").forEach {
                                DropdownMenuItem(text = { Text(it) }, onClick = { fType = it; expanded = false })
                            }
                        }
                    }

                    OutlinedTextField(
                        value = fTitle,
                        onValueChange = { fTitle = it },
                        label = { Text("항목명", fontSize = 11.sp) },
                        placeholder = { Text("회비 납부 / 간식 구입") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText),
                        modifier = Modifier.weight(1.5f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = fAmount,
                        onValueChange = { if (it.all { c -> c.isDigit() }) fAmount = it },
                        label = { Text("금액 (원)", fontSize = 11.sp) },
                        placeholder = { Text("5000") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText),
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedTextField(
                        value = fMemo,
                        onValueChange = { fMemo = it },
                        label = { Text("비고 (기타 메모)", fontSize = 11.sp) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText),
                        modifier = Modifier.weight(1.5f)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val amt = fAmount.toIntOrNull()
                        if (fTitle.isEmpty() || amt == null || amt <= 0) {
                            viewModel.showToast("⚠️ 정확한 항목명과 금액을 기입하세요.")
                            return@Button
                        }
                        viewModel.addFund(fType, fTitle, amt, fMemo)
                        fTitle = ""
                        fAmount = ""
                        fMemo = ""
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("내역 기입 및 자금 변동 저장", fontWeight = FontWeight.Bold)
                }
            }

            // Funds List
            Text("📋 자금 내역 장부", color = SpaceTextSoft, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CopyButtons(viewModel, "학급비") { fundRows(funds) } }
            if (funds.isNotEmpty()) TextButton(onClick = askBeforeClear("우리 학교의 수입과 지출 내역을 모두 지워요.") { viewModel.clearFundData() }, modifier = Modifier.align(Alignment.End)) {
                Text("전체초기화", color = NeonRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (funds.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("아직 등록된 입출금 기록이 없습니다.", color = SpaceTextSoft, fontSize = 12.sp)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(PanelSolid)
                        .border(1.dp, BorderGlow.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                ) {
                    funds.reversed().forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val badgeColor = if (item.type == "수입") NeonGreen else NeonRed
                                    Text(
                                        text = item.type,
                                        color = badgeColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(badgeColor.copy(alpha = 0.1f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(item.title, color = SpaceText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(listOf(item.date, item.memo).filter { it.isNotEmpty() }.joinToString(" · "), color = SpaceTextSoft, fontSize = 11.sp)
                                EditedLine(item.editedBy, item.editedAt)
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (item.type == "수입") "+${item.amount.toLocaleString()}원" else "-${item.amount.toLocaleString()}원",
                                    color = if (item.type == "수입") NeonGreen else NeonRed,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                IconButton(onClick = { editing = item }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "${item.title} 내역 고치기", tint = NeonCyan, modifier = Modifier.size(16.dp))
                                }
                                key(item.id) { IconButton(onClick = askBeforeClear("${item.type} · ${item.title} · ${item.amount.toLocaleString()}원", "이 내역을 삭제할까요?", "삭제") { viewModel.deleteFund(item) }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "${item.title} 내역 삭제", tint = NeonRed, modifier = Modifier.size(16.dp))
                                } }
                            }
                        }

                        if (index < funds.lastIndex) {
                            HorizontalDivider(color = Color(0x118CAEC6))
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------
// CLASS VOTE / POLLS SCREEN
// -----------------------------------------------------------------
@Composable
fun VoteTab(viewModel: MainViewModel) {
    val votes by viewModel.votes.collectAsState()
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var selectedGradeLocal by remember { mutableStateOf(viewModel.myGrade()) }
    var selectedClassLocal by remember { mutableStateOf(viewModel.myClass()) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var voteQuestion by remember { mutableStateOf("") }
    var voteOptionsText by remember { mutableStateOf("") }
    var voteForClass by remember { mutableStateOf(false) }

    val filteredVotes = votes.filter {
        it.grade.isEmpty() || (it.grade == selectedGradeLocal && it.classNum == selectedClassLocal && (viewModel.canVote(it) || viewModel.isStaffUp()))
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🗳️ 학급 투표 및 의사결정", color = NeonMagenta, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (viewModel.isLeaderUp()) Button(
                onClick = { showCreateDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = NeonMagenta.copy(alpha = 0.15f), contentColor = NeonMagenta),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text("새 투표 등록", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Filter Grade/Class
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                var expanded by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("${selectedGradeLocal}학년", color = SpaceText)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (1..6).map { "$it" }.forEach {
                        DropdownMenuItem(text = { Text("${it}학년") }, onClick = { selectedGradeLocal = it; expanded = false })
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                var expanded by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("${selectedClassLocal}반", color = SpaceText)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (1..20).map { "$it" }.forEach {
                        DropdownMenuItem(text = { Text("${it}반") }, onClick = { selectedClassLocal = it; expanded = false })
                    }
                }
            }
        }

        if (filteredVotes.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("🗳️ 선택된 학급에 개설된 투표 안건이 없습니다.", color = SpaceTextSoft, fontSize = 13.sp)
            }
        } else {
            filteredVotes.reversed().forEach { vote ->
                val totalVotes = viewModel.parseVoteOptions(vote.optionsData).sumOf { it.second }
                val isClosed = vote.status == "closed"

                GlassmorphicCard(accentColor = if (isClosed) SpaceTextSoft else NeonMagenta) {
                    Text(
                        text = if (isClosed) "🔒 [마감] ${vote.question}" else "🗳️ ${vote.question}",
                        color = if (isClosed) SpaceTextSoft else SpaceText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp
                    )
                    Text("${if (vote.grade.isEmpty()) "🏫 학교 전체" else "👥 ${vote.grade}학년 ${vote.classNum}반"} · 📅 ${vote.date} 등록 · 총 $totalVotes 표", color = SpaceTextSoft, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))

                    Spacer(modifier = Modifier.height(10.dp))

                    val parsedOptions = viewModel.parseVoteOptions(vote.optionsData)
                    parsedOptions.forEachIndexed { optIdx, option ->
                        val ratio = if (totalVotes > 0) option.second.toFloat() / totalVotes else 0f
                        val percentage = (ratio * 100).toInt()

                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(option.first, color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("${option.second}표 ($percentage%)", color = SpaceTextSoft, fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(ratio)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (isClosed) SpaceTextSoft else NeonCyan)
                                )
                            }

                            if (!isClosed && viewModel.canVote(vote) && !viewModel.hasVoted(vote)) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = {
                                        viewModel.castVote(vote, optIdx)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = SpaceText),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.height(28.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                ) {
                                    Text("이 항목에 투표", fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    if (!isClosed && viewModel.canManageVote(vote)) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                viewModel.closeVote(vote)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.12f), contentColor = NeonRed),
                            modifier = Modifier.fillMaxWidth().height(36.dp),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text("투표 종료 및 마감", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (viewModel.canManageVote(vote)) key(vote.id) {
                        TextButton(onClick = askBeforeClear("'${vote.question}' 투표와 결과를 지워요.", "투표를 삭제할까요?", "삭제") { viewModel.deleteVote(vote) }, modifier = Modifier.align(Alignment.End)) {
                            Text("🗑 삭제", color = NeonRed, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("🗳️ 새 투표 개설", color = SpaceText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("문항과 쉼표로 나열한 선택지(2~6개)를 입력하세요.", color = SpaceTextSoft, fontSize = 12.sp)
                    OutlinedTextField(
                        value = voteQuestion,
                        onValueChange = { voteQuestion = it },
                        placeholder = { Text("예: 축제 장기자랑 준비곡 결정") },
                        label = { Text("투표 안건 질문") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                    )
                    OutlinedTextField(
                        value = voteOptionsText,
                        onValueChange = { voteOptionsText = it },
                        placeholder = { Text("예: 밴드합주, 댄스무대, 보컬독창") },
                        label = { Text("선택지 (쉼표 구분)") },
                        colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                    )
                    // 반장은 자기 반 투표만 만듭니다.
                    if (!viewModel.isStaffUp()) Text("우리 반(${viewModel.myGrade()}학년 ${viewModel.myClass()}반) 투표로 만들어요. 학교 전체 투표는 학생회나 선생님이 만들 수 있어요.", color = SpaceTextSoft, fontSize = 12.sp)
                    else listOf(false to "학교 전체", true to "${selectedGradeLocal}학년 ${selectedClassLocal}반만").forEach { (forClass, label) ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { voteForClass = forClass }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = voteForClass == forClass, onClick = { voteForClass = forClass })
                            Text(label, color = SpaceText, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val opts = voteOptionsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (voteQuestion.isEmpty() || opts.size !in 2..6) {
                        viewModel.showToast("⚠️ 안건과 선택지 2~6개를 적어 주세요.")
                        return@TextButton
                    }
                    if (!viewModel.isStaffUp()) viewModel.addVote(voteQuestion, viewModel.myGrade(), viewModel.myClass(), opts)
                    else viewModel.addVote(voteQuestion, if (voteForClass) selectedGradeLocal else "", if (voteForClass) selectedClassLocal else "", opts)
                    showCreateDialog = false
                    voteQuestion = ""
                    voteOptionsText = ""
                    keyboardController?.hide()
                    focusManager.clearFocus()
                }) {
                    Text("투표 등록", color = NeonCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("취소", color = SpaceTextSoft)
                }
            }
        )
    }
}

// -----------------------------------------------------------------
// SEAT ARRANGEMENT SCREEN
// -----------------------------------------------------------------
@Composable
fun SeatTab(viewModel: MainViewModel) {
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val saved by viewModel.savedSeats.collectAsState()
    val (grade, classNum) = viewModel.seatClass()
    var namesText by remember(grade, classNum) { mutableStateOf("") }
    var seatCols by remember(grade, classNum) { mutableStateOf(5) }
    var typed by remember(grade, classNum) { mutableStateOf(false) }
    LaunchedEffect(grade, classNum, saved) { if (!typed) { namesText = saved?.names?.joinToString("\n").orEmpty(); saved?.let { seatCols = it.cols } } }
    val draft = viewModel.seatDraft
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("🪑 자리 배치표 제어", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 15.sp)

        ClassPick(grade, classNum, viewModel.isStaffUp(), viewModel::pickSeatClass)

        // 학생은 저장된 자리를 보기만 합니다.
        if (viewModel.isLeaderUp()) GlassmorphicCard(accentColor = NeonAmber) {
            Text("학생 명단 기입", color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedTextField(
                value = namesText,
                onValueChange = { namesText = it.take(4000); typed = true },
                placeholder = { Text("홍길동, 김철수, 이영희 (쉼표 또는 줄바꿈 구분)") },
                modifier = Modifier.fillMaxWidth().height(100.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("배치 열 수:", color = SpaceTextSoft, fontSize = 12.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    listOf(4, 5, 6).forEach { col ->
                        OutlinedButton(
                            onClick = { seatCols = col },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (seatCols == col) NeonAmber.copy(alpha = 0.15f) else Color.Transparent,
                                contentColor = if (seatCols == col) NeonAmber else SpaceTextSoft
                            ),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.padding(horizontal = 2.dp).height(32.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("${col}열", fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        viewModel.shuffleSeats(namesText, seatCols)
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color.Black),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("랜덤 배치 실행", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.width(10.dp))
                if (draft != null || saved != null) Button(
                    onClick = if (draft != null) ({ viewModel.seatDraft = null }) else askBeforeClear("${grade}학년 ${classNum}반에 저장된 자리 배치를 지워요.", "자리 배치를 지울까요?", "지우기") { viewModel.clearSeats() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.05f), contentColor = SpaceTextSoft),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(if (draft != null) "취소" else "지우기")
                }
            }
        }

        // Draw Seat Grid
        val plan = draft ?: saved
        if (draft != null) {
            Button(onClick = { viewModel.saveSeats(); typed = false }, colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = Color.Black), shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth()) { Text("💾 이 자리로 저장", fontWeight = FontWeight.Bold) }
            Text("아직 저장하지 않았어요. 저장하면 이 반 모두가 볼 수 있어요.", color = NeonAmber, fontSize = 12.sp)
        }
        if (plan == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("저장된 자리 배치가 없어요.", color = SpaceTextSoft, fontSize = 12.5.sp, textAlign = TextAlign.Center)
            }
        } else {
            Text("🪑 배치 레이아웃 (${plan.cols}열 구성, 위가 칠판 쪽)", color = SpaceTextSoft, fontSize = 13.sp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelSolid)
                    .border(1.dp, BorderGlow.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    .padding(14.dp)
            ) {
                val grid = plan.names
                val cols = plan.cols
                val rows = (grid.size + cols - 1) / cols

                for (r in 0 until rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (c in 0 until cols) {
                            val idx = r * cols + c
                            if (idx < grid.size) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.03f))
                                        .border(1.dp, BorderGlow.copy(alpha = 0.15f), RoundedCornerShape(6.dp))
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${idx + 1}번 자리", color = SpaceTextSoft, fontSize = 9.sp)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(grid[idx], color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Box(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------
// LOST & FOUND SCREEN
// -----------------------------------------------------------------
@Composable
fun LostTab(viewModel: MainViewModel) {
    var claiming by remember { mutableStateOf<com.example.data.LostItemEntity?>(null) }
    val lostItems by viewModel.lostItems.collectAsState()
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val context = LocalContext.current

    var photo by remember { mutableStateOf<com.example.data.LostPhotoData?>(null) }
    var reading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            val read = withContext(Dispatchers.IO) { runCatching { shrinkPhoto(context, uri) }.getOrNull() }
            if (read == null) viewModel.showToast("⚠️ 사진을 읽을 수 없어요.") else photo = read
            reading = false
        }
    }

    var lName by remember { mutableStateOf("") }
    var lLoc by remember { mutableStateOf("") }
    var pickedLostDate by remember { mutableStateOf<String?>(null) } // 고르지 않았으면 오늘
    val lDate = pickedLostDate ?: viewModel.todayDateString

    val calendar = java.util.Calendar.getInstance()
    val datePickerDialog = remember(context) {
        android.app.DatePickerDialog(
            context,
            { _, selectedYear, selectedMonth, selectedDayOfMonth ->
                pickedLostDate = String.format("%04d-%02d-%02d", selectedYear, selectedMonth + 1, selectedDayOfMonth)
            },
            calendar.get(java.util.Calendar.YEAR),
            calendar.get(java.util.Calendar.MONTH),
            calendar.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("🔍 분실물 보관 센터", color = NeonGreen, fontWeight = FontWeight.Bold, fontSize = 15.sp)

        // Submit Form
        GlassmorphicCard(accentColor = NeonGreen) {
            Text("📥 분실물 습득 등록", color = NeonGreen, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = lName,
                onValueChange = { lName = it },
                placeholder = { Text("검정 장우산, 가디건 등") },
                label = { Text("습득 물품명") },
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = lLoc,
                    onValueChange = { lLoc = it },
                    placeholder = { Text("2층 복도, 체육관 등", fontSize = 12.sp) },
                    label = { Text("습득 장소", fontSize = 11.sp) },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText),
                    modifier = Modifier.weight(0.8f)
                )

                Box(
                    modifier = Modifier
                        .weight(1.2f)
                        .clickable { datePickerDialog.show() }
                ) {
                    OutlinedTextField(
                        value = lDate,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("습득 일자 📅", fontSize = 11.sp) },
                        trailingIcon = {
                            IconButton(onClick = { datePickerDialog.show() }) {
                                Icon(Icons.Default.CalendarToday, contentDescription = "날짜 선택", tint = NeonGreen)
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText,
                            focusedIndicatorColor = NeonGreen,
                            unfocusedIndicatorColor = SpaceTextSoft
                        ),
                        modifier = Modifier.fillMaxWidth().clickable { datePickerDialog.show() }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(if (reading) "읽는 중…" else if (photo == null) "📷 사진 넣기 (선택)" else "📷 사진 바꾸기", color = NeonGreen, fontSize = 12.sp)
                }
                if (photo != null) TextButton(onClick = { photo = null }) { Text("사진 빼기", color = SpaceTextSoft, fontSize = 12.sp) }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = {
                    if (lName.isEmpty()) {
                        viewModel.showToast("⚠️ 보관 물품명을 기입해 주세요.")
                        return@Button
                    }
                    if (reading) { viewModel.showToast("사진을 읽는 중이에요. 잠시 뒤 다시 눌러 주세요."); return@Button }
                    viewModel.addLostItem(lName, lLoc, lDate, photo)
                    photo = null
                    lName = ""
                    lLoc = ""
                    keyboardController?.hide()
                    focusManager.clearFocus()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("보관 등록 완료", fontWeight = FontWeight.Bold)
            }
        }

        if (viewModel.isStaffUp()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔧 분실물 관리", color = NeonAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Button(
                    onClick = askBeforeClear("우리 학교의 분실물 기록과 사진을 모두 지워요.") { viewModel.clearLostData() },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.15f), contentColor = NeonRed)
                ) {
                    Text("대장 전체초기화")
                }
            }
        }

        // Lost items list
        if (lostItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("🔍 현재 보관실에 영치된 분실물이 없습니다.", color = SpaceTextSoft, fontSize = 12.sp)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PanelSolid)
                    .border(1.dp, BorderGlow.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            ) {
                lostItems.reversed().forEachIndexed { index, item ->
                    val isClaimed = item.status == "찾아감"

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            key(item.id) { LostPhoto(viewModel, item) }
                            Text(item.name, color = SpaceText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text("📍 장소: ${item.location} · 습득: ${item.date}", color = SpaceTextSoft, fontSize = 11.5.sp)
                            if (isClaimed) {
                                Text("찾아간 사람: ${item.claimant}", color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val badgeColor = if (isClaimed) NeonGreen else NeonAmber
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(badgeColor.copy(alpha = 0.1f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(item.status, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            if (!isClaimed && viewModel.lostAdminUnlocked) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        claiming = item
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen.copy(alpha = 0.15f), contentColor = NeonGreen),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.height(28.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text("찾아감 처리", fontSize = 11.sp)
                                }
                            }
                            if (viewModel.lostAdminUnlocked) key(item.id) {
                                IconButton(onClick = askBeforeClear("'${item.name}' 기록과 사진을 지워요.", "분실물을 삭제할까요?", "삭제") { viewModel.deleteLostItem(item) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "${item.name} 삭제", tint = NeonRed, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    if (index < lostItems.lastIndex) {
                        HorizontalDivider(color = Color(0x118CAEC6))
                    }
                }
            }
        }
    }

    claiming?.let { item ->
        var claimant by remember(item.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { claiming = null }, containerColor = PanelSolid,
            title = { Text("'${item.name}' 찾아간 사람", color = SpaceText, fontSize = 16.sp) },
            text = {
                OutlinedTextField(
                    value = claimant, onValueChange = { claimant = it.take(40) }, singleLine = true, placeholder = { Text("예: 1-2 홍길동") },
                    colors = TextFieldDefaults.colors(focusedContainerColor = PanelSolid, unfocusedContainerColor = PanelSolid, focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                )
            },
            confirmButton = { TextButton(enabled = claimant.isNotBlank(), onClick = { viewModel.claimLostItem(item, claimant.trim()); claiming = null }) { Text("저장", color = NeonGreen) } },
            dismissButton = { TextButton(onClick = { claiming = null }) { Text("취소", color = SpaceTextSoft) } }
        )
    }
}

/** 웹의 shrink(pages.js)와 같게 긴 쪽이 900px인 큰 사진과 240px인 작은 사진을 JPG로 만듭니다. */
private fun shrinkPhoto(context: Context, uri: android.net.Uri): com.example.data.LostPhotoData {
    val source = if (android.os.Build.VERSION.SDK_INT >= 28) {
        // 사진을 돌려 찍은 정보까지 반영합니다.
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            val k = minOf(1f, 900f / maxOf(info.size.width, info.size.height))
            d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    } else {
        fun open() = context.contentResolver.openInputStream(uri)!!
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { android.graphics.BitmapFactory.decodeStream(it, null, size) }
        val half = android.graphics.BitmapFactory.Options().apply { inSampleSize = (maxOf(size.outWidth, size.outHeight) / 900).coerceAtLeast(1) }
        val b = open().use { android.graphics.BitmapFactory.decodeStream(it, null, half) }!!
        val k = minOf(1f, 900f / maxOf(b.width, b.height))
        android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }
    fun jpg(b: android.graphics.Bitmap, quality: Int): String {
        val out = java.io.ByteArrayOutputStream()
        b.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)
        return android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }
    val s = minOf(1f, 240f / maxOf(source.width, source.height))
    val small = android.graphics.Bitmap.createScaledBitmap(source, (source.width * s).toInt().coerceAtLeast(1), (source.height * s).toInt().coerceAtLeast(1), true)
    return com.example.data.LostPhotoData(jpg(source, 75), jpg(small, 60))
}

private fun decodePhoto(base64: String) = runCatching {
    val bytes = android.util.Base64.decode(base64.substringAfter("base64,"), android.util.Base64.DEFAULT)
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}.getOrNull()

@Composable
private fun LostPhoto(viewModel: MainViewModel, item: LostItemEntity) {
    if (item.photoBase64.isEmpty()) return
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, item.photoBase64) {
        value = withContext(Dispatchers.IO) { decodePhoto(item.photoBase64) }
    }
    var open by remember { mutableStateOf(false) }
    if (open) {
        var full by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(item.id) {
            full = viewModel.lostPhoto(item)?.let { withContext(Dispatchers.IO) { decodePhoto(it) } }
            failed = full == null
        }
        AlertDialog(
            onDismissRequest = { open = false }, containerColor = PanelSolid,
            title = { Text(item.name, color = SpaceText, fontSize = 16.sp) },
            text = {
                full?.let { Image(it, contentDescription = "${item.name} 큰 사진", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth()) }
                    ?: Text(if (failed) "큰 사진을 불러오지 못했어요." else "불러오는 중…", color = SpaceTextSoft, fontSize = 13.sp)
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("닫기", color = NeonGreen) } }
        )
    }
    image?.let { Image(it, contentDescription = if (item.hasPhoto) "${item.name} 사진 크게 보기" else "${item.name} 사진", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().clickable(enabled = item.hasPhoto) { open = true }.heightIn(max = 220.dp).padding(bottom = 8.dp).clip(RoundedCornerShape(8.dp))) }
}

// Simple locale number formatting helper
fun Int.toLocaleString(): String {
    return String.format("%,d", this)
}
