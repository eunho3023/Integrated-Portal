package com.example

import android.app.Activity
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            com.google.firebase.FirebaseApp.initializeApp(this)
        } catch (e: Exception) {
            android.util.Log.e("FirebaseInit", "Failed to initialize FirebaseApp", e)
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                AppScaffold()
            }
        }
    }
}

@Composable
fun AppScaffold() {
    val viewModel: MainViewModel = viewModel()
    val currentUser = viewModel.currentUser
    val currentSchool = viewModel.currentSchool
    var isWithdrawDialogVisible by remember { mutableStateOf(false) }
    var showLogoutConfirmDialog by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showExitAppDialog by remember { mutableStateOf(false) }
    var showApkDownloadInfoDialog by remember { mutableStateOf(false) }

    AppUpdateDialog()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    // 📱 뒤로가기 버튼(BackHandler) 처리: 드로어 닫기, 모달 닫기, 이전 탭으로 이동 또는 앱 종료 확인 알림창
    BackHandler(enabled = true) {
        if (drawerState.isOpen) {
            coroutineScope.launch { drawerState.close() }
        } else if (viewModel.activeChatPeerId != null) {
            viewModel.activeChatPeerId = null
        } else if (viewModel.isAuthModalVisible) {
            viewModel.isAuthModalVisible = false
        } else if (viewModel.navigateBack()) {
            // Navigated back to previous tab item
        } else {
            showExitAppDialog = true
        }
    }

    if (showExitAppDialog) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { showExitAppDialog = false },
            title = { Text("🚪 앱 종료 확인", color = NeonCyan, fontWeight = FontWeight.Bold) },
            text = { Text("스쿨노트 앱을 종료하시겠습니까?", color = SpaceText) },
            confirmButton = {
                Button(
                    onClick = {
                        showExitAppDialog = false
                        (context as? Activity)?.finish()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonRed, contentColor = Color.White)
                ) {
                    Text("종료", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showExitAppDialog = false },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SpaceText)
                ) {
                    Text("취소")
                }
            }
        )
    }

    val tabs = listOf(
        "home-tab" to "🏠 홈",
        "timetable-tab" to "📅 학급 시간표",
        "vulnerability-tab" to "🤖 AI 오답노트 & 취약점 분석",
        "qa-tab" to "🙋 실시간 수준별 Q&A 매칭",
        "project-tab" to "🤝 모둠 프로젝트 & 기여도",
        "rent-tab" to "📦 대여 대장",
        "suggest-tab" to "💬 익명 건의",
        "uniform-tab" to "🧥 교복 점검",
        "attend-tab" to "📝 출석 점검",
        "merit-tab" to "⭐ 상벌점 가감",
        "clean-tab" to "🧹 청소 당번",
        "fund-tab" to "💰 학급 장부",
        "vote-tab" to "🗳️ 투표 안건",
        "seat-tab" to "🪑 자리 배치",
        "lost-tab" to "🔍 분실물 보관"
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = SpaceBackground,
                drawerContentColor = SpaceText,
                modifier = Modifier.width(280.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PanelSolid)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Drawer Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("🏫 메뉴 전체 카테고리", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("이동할 기능 메뉴를 선택하세요", color = SpaceTextSoft, fontSize = 11.sp)
                        }
                        IconButton(onClick = { coroutineScope.launch { drawerState.close() } }) {
                            Icon(Icons.Default.Close, contentDescription = "Close Menu", tint = SpaceTextSoft)
                        }
                    }

                    HorizontalDivider(color = Color(0x228CAEC6))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tabs.forEach { tab ->
                            val isActive = viewModel.activeTab == tab.first
                            val accentColor = when (tab.first) {
                                "home-tab" -> NeonGreen
                                "vulnerability-tab" -> NeonPurple
                                "qa-tab", "rent-tab", "fund-tab", "project-tab" -> NeonCyan
                                "suggest-tab", "vote-tab" -> NeonMagenta
                                "uniform-tab", "seat-tab" -> NeonAmber
                                "attend-tab", "lost-tab" -> NeonGreen
                                "merit-tab" -> NeonPurple
                                else -> NeonRed
                            }

                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        text = tab.second,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isActive) accentColor else SpaceText,
                                        fontSize = 13.sp
                                    )
                                },
                                selected = isActive,
                                onClick = {
                                    viewModel.selectTab(tab.first)
                                    coroutineScope.launch { drawerState.close() }
                                },
                                colors = NavigationDrawerItemDefaults.colors(
                                    selectedContainerColor = accentColor.copy(alpha = 0.15f),
                                    unselectedContainerColor = Color.Transparent
                                ),
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }
                    AppVersionButton()
                }
            }
        }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    // Paint cosmic background
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(SpaceBackground, SpaceDarkGrad)
                        )
                    )

                    // Draw cybernetic grid
                    val gridSpacing = 40.dp.toPx()
                    val lineAlpha = 0.05f

                    var x = 0f
                    while (x < size.width) {
                        drawLine(
                            color = NeonCyan.copy(alpha = lineAlpha),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1f
                        )
                        x += gridSpacing
                    }

                    var y = 0f
                    while (y < size.height) {
                        drawLine(
                            color = NeonCyan.copy(alpha = lineAlpha),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                        y += gridSpacing
                    }
                }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
        ) {
            val isLandscape = maxWidth > maxHeight
            val maxContentWidth = if (isLandscape) 1100.dp else 840.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = maxContentWidth)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = if (isLandscape) 20.dp else 12.dp)
            ) {
                // 1. App Header with Left Navigation Bar Button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Top-Left Navigation Drawer Toggle Button
                        Button(
                            onClick = { coroutineScope.launch { drawerState.open() } },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan.copy(alpha = 0.15f), contentColor = NeonCyan),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Menu, contentDescription = "Menu Drawer", modifier = Modifier.size(16.dp))
                                Text("메뉴", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = "🏫 스쿨노트",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            val currentTabLabel = tabs.find { it.first == viewModel.activeTab }?.second ?: ""
                            Text(
                                text = "현재: $currentTabLabel",
                                color = NeonCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    val isSynced = currentUser != null && currentUser.schoolId.isNotEmpty()
                    val badgeColor = if (isSynced) {
                        if (viewModel.isFirebaseConnected) NeonGreen else NeonRed
                    } else {
                        SpaceTextSoft
                    }
                    val badgeText = if (isSynced) {
                        if (viewModel.isFirebaseConnected) "FIREBASE // ONLINE ⚡" else "FIREBASE // OFFLINE ⚠️"
                    } else {
                        "LOCAL // OFFLINE 🛡️"
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(PanelSolid)
                            .border(
                                1.dp,
                                badgeColor.copy(alpha = 0.6f),
                                RoundedCornerShape(99.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = badgeColor,
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

            // 2. Auth Status
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PanelGlass)
                    .border(1.dp, BorderGlow.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentUser == null) {
                    Text(
                        text = "🔒 로그인이 되어 있지 않습니다.",
                        color = SpaceTextSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = { viewModel.isAuthModalVisible = true },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan.copy(alpha = 0.15f), contentColor = NeonCyan),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(30.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("로그인 / 가입", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    val roleLabelText = when {
                        currentUser.role == "teacher" -> "교사"
                        currentUser.role == "staff" -> "학생회/부장"
                        currentUser.role == "leader" -> "반 실장"
                        else -> "학생"
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Text(
                            text = "👤 ${currentUser.displayName} (${roleLabelText})",
                            color = NeonCyan,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            text = "🏫 소속: ${currentSchool?.name ?: "지정안됨"} (초대코드: ${currentSchool?.inviteCode ?: ""})",
                            color = SpaceTextSoft,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { showEditProfileDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan.copy(alpha = 0.2f), contentColor = NeonCyan),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("✏️ 정보수정", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { showLogoutConfirmDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = SpaceText),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("로그아웃", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { isWithdrawDialogVisible = true },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonRed.copy(alpha = 0.15f), contentColor = NeonRed),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.height(30.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("회원탈퇴", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3. Tab navigation bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tabs.forEach { tab ->
                    val isActive = viewModel.activeTab == tab.first
                    val accentColor = when (tab.first) {
                        "home-tab" -> NeonGreen
                        "vulnerability-tab" -> NeonPurple
                        "qa-tab", "rent-tab", "fund-tab", "project-tab" -> NeonCyan
                        "suggest-tab", "vote-tab" -> NeonMagenta
                        "uniform-tab", "seat-tab" -> NeonAmber
                        "attend-tab", "lost-tab" -> NeonGreen
                        "merit-tab" -> NeonPurple
                        else -> NeonRed
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isActive) accentColor.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.03f))
                            .border(1.dp, if (isActive) accentColor else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { viewModel.selectTab(tab.first) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.second,
                            color = if (isActive) accentColor else SpaceTextSoft,
                            fontSize = 12.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 4. Inner scroll content
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                if (viewModel.activeTab == "home-tab") {
                    HomeScreen(viewModel)
                } else if (currentUser == null) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderGlow.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                        colors = CardDefaults.cardColors(containerColor = PanelSolid.copy(alpha = 0.85f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text("🔒 로그인이 필요한 메뉴입니다", color = SpaceText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("포털 내 본 기능 서비스를 이용하시려면 로그인이 필요합니다.\n로그인하시거나 '🏠 홈' 메뉴에서 시계 및 공지사항을 확인하세요.", color = SpaceTextSoft, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                            Button(
                                onClick = { viewModel.isAuthModalVisible = true },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("로그인 / 회원가입 하러가기", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    when (viewModel.activeTab) {
                        "timetable-tab" -> com.example.ui.screens.TimetableScreen(viewModel)
                        "vulnerability-tab" -> AiLearningScreen(viewModel)
                        "qa-tab" -> QaScreen(viewModel)
                        "project-tab" -> ProjectCollaborationScreen(viewModel)
                        "rent-tab" -> RentalScreen(viewModel)
                        "suggest-tab" -> SuggestScreen(viewModel)
                        "uniform-tab", "attend-tab", "merit-tab" -> ChecksScreen(viewModel, viewModel.activeTab)
                        else -> ClassroomScreens(viewModel, viewModel.activeTab)
                    }
                }
            }
        }

        // Toasts
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 40.dp, start = 14.dp, end = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                viewModel.toasts.forEach { toast ->
                    Card(
                        modifier = Modifier
                            .padding(vertical = 4.dp)
                            .border(1.dp, NeonGreen.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                        colors = CardDefaults.cardColors(containerColor = PanelSolid.copy(alpha = 0.95f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(toast, color = SpaceText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Overlays

        if (viewModel.isAuthModalVisible) {
            AuthModalDialog(viewModel = viewModel)
        }

        if (showEditProfileDialog && currentUser != null) {
            EditProfileModalDialog(
                viewModel = viewModel,
                onDismiss = { showEditProfileDialog = false }
            )
        }

        if (showLogoutConfirmDialog) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showLogoutConfirmDialog = false }) {
                Card(
                    modifier = Modifier
                        .width(320.dp)
                        .wrapContentHeight()
                        .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = PanelSolid),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "🔒 로그아웃 확인",
                            color = NeonCyan,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "정말 로그아웃 하시겠습니까?",
                            color = SpaceText,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showLogoutConfirmDialog = false },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, SpaceTextSoft.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SpaceText)
                            ) {
                                Text("취소", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = {
                                    showLogoutConfirmDialog = false
                                    viewModel.logout()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black)
                            ) {
                                Text("로그아웃", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        if (isWithdrawDialogVisible) {
            WithdrawDialog(viewModel) { isWithdrawDialogVisible = false }
        }
    }
}
}

// -----------------------------------------------------------------
// CAMERA PREVIEW & AUDIO RECORD MONITOR HELPERS
// -----------------------------------------------------------------
@Composable
fun CameraPreviewView(
    modifier: Modifier = Modifier,
    useFrontCamera: Boolean = true
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val cameraSelector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview
                    )
                } catch (e: Exception) {
                    android.util.Log.e("CameraPreview", "Camera initialization failed", e)
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        },
        update = { previewView ->
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            cameraProviderFuture.addListener({
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val cameraSelector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview
                    )
                } catch (e: Exception) {
                    android.util.Log.e("CameraPreview", "Camera update failed", e)
                }
            }, ContextCompat.getMainExecutor(context))
        },
        modifier = modifier
    )
}

@Composable
fun AudioMicLevelMonitor(
    isMuted: Boolean,
    onAmplitudeChanged: (Float) -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(isMuted) {
        if (isMuted) {
            onAmplitudeChanged(0f)
            return@LaunchedEffect
        }
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) return@LaunchedEffect

        withContext(Dispatchers.IO) {
            val sampleRate = 44100
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            if (minBufferSize <= 0) return@withContext

            var audioRecord: AudioRecord? = null
            try {
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBufferSize
                )
                if (audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                    val buffer = ShortArray(minBufferSize)
                    audioRecord.startRecording()

                    while (isActive && !isMuted) {
                        val readSize = audioRecord.read(buffer, 0, buffer.size)
                        if (readSize > 0) {
                            var maxAmp = 0
                            for (i in 0 until readSize) {
                                val absVal = kotlin.math.abs(buffer[i].toInt())
                                if (absVal > maxAmp) maxAmp = absVal
                            }
                            val norm = (maxAmp / 32767f).coerceIn(0f, 1f)
                            onAmplitudeChanged(norm)
                        }
                        delay(60)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("AudioRecord", "Failed recording audio", e)
            } finally {
                try {
                    audioRecord?.stop()
                    audioRecord?.release()
                } catch (_: Exception) {}
            }
        }
    }
}


// -----------------------------------------------------------------
// SIMULATED STREAM ON-AIR BROADCAST OVERLAY
// -----------------------------------------------------------------
@Composable
fun SimulatedBroadcastOverlay(viewModel: MainViewModel) {
    val activeStream = viewModel.activeLiveStream ?: return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpaceBackground.copy(alpha = 0.95f))
            .clickable { /* prevent bubble clicks */ }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(NeonRed)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("ON-AIR", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(activeStream.title, color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("[시청대상: ${activeStream.audienceScope}]", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                Text("👀 시청자 ${activeStream.viewers}명", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelSolid)
                    .border(1.dp, BorderGlow.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Tv, contentDescription = null, tint = NeonRed, modifier = Modifier.size(44.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("실시간 스트리밍 송출 중", color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("주파수 피드가 암호화 연결되어 원격 시청자 단말기로 송출됩니다.", color = SpaceTextSoft, fontSize = 11.sp)
                }
            }

            Button(
                onClick = { viewModel.stopLiveBroadcast() },
                colors = ButtonDefaults.buttonColors(containerColor = NeonRed),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("방송 송출 종료", fontWeight = FontWeight.Bold)
            }
        }
    }
}

// -----------------------------------------------------------------
// PEER CHAT & MULTI-RECIPIENT SMS POPUP WINDOW PANEL
// -----------------------------------------------------------------
@Composable
fun SimulatedChatDialog(viewModel: MainViewModel) {
    val messages = viewModel.chatMessages
    val allUsersList by viewModel.allUsers.collectAsStateWithLifecycle()
    val selectedRecipients = viewModel.selectedMessageRecipients
    var memberSearchQuery by remember { mutableStateOf("") }
    var chatText by remember { mutableStateOf("") }

    // Attachment state
    var pendingAttachmentName by remember { mutableStateOf<String?>(null) }
    var pendingAttachmentIsImage by remember { mutableStateOf(false) }

    // Message Edit State
    var editingMessageId by remember { mutableStateOf<String?>(null) }
    var editingMessageText by remember { mutableStateOf("") }

    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val listState = rememberLazyListState()

    // Auto-scroll to bottom on new message
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // Filter members matching search query
    val matchedMembers = remember(allUsersList, memberSearchQuery) {
        if (memberSearchQuery.isBlank()) {
            allUsersList.take(10)
        } else {
            allUsersList.filter {
                it.displayName.contains(memberSearchQuery, ignoreCase = true) ||
                it.username.contains(memberSearchQuery, ignoreCase = true) ||
                it.phoneNumber.contains(memberSearchQuery, ignoreCase = true) ||
                it.role.contains(memberSearchQuery, ignoreCase = true)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { viewModel.closeChat() },
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
                .clickable { /* prevent closing when clicking inside card */ }
                .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = PanelSolid),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(NeonGreen)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "📩 회원 검색 & 문자/메시지 센터",
                                color = SpaceText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp
                            )
                        }
                        Text(
                            text = "가입된 회원을 검색해 1:1 또는 그룹 대화를 나누고 5분 내 수정/삭제 및 파일 전송을 하세요",
                            color = SpaceTextSoft,
                            fontSize = 10.5.sp
                        )
                    }
                    IconButton(onClick = { viewModel.closeChat() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = SpaceTextSoft)
                    }
                }

                HorizontalDivider(color = Color(0x228CAEC6), modifier = Modifier.padding(vertical = 4.dp))

                // Member Search & Multi-Selection Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.03f))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                        .padding(8.dp)
                ) {
                    OutlinedTextField(
                        value = memberSearchQuery,
                        onValueChange = { memberSearchQuery = it },
                        placeholder = { Text("🔍 회원가입 한 사람 이름/아이디/전화번호 검색...", fontSize = 11.5.sp) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (memberSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { memberSearchQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = null, tint = SpaceTextSoft, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText
                        ),
                        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Member Search Results List (Chips)
                    if (matchedMembers.isEmpty()) {
                        Text(
                            text = "🔍 검색 결과가 없습니다.",
                            color = SpaceTextSoft,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(matchedMembers, key = { it.uid }) { user ->
                                val isSelected = selectedRecipients.any { it.uid == user.uid }
                                val isFriend = viewModel.isFriend(user.uid)
                                val roleText = when (user.role) {
                                    "teacher" -> "교사"
                                    "staff" -> "학생회"
                                    "leader" -> "실장"
                                    "admin" -> "관리자"
                                    else -> "학생"
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { viewModel.toggleMessageRecipient(user) },
                                        label = {
                                            Text(
                                                text = "${if (isFriend) "⭐ " else ""}${user.displayName} ($roleText)${if (isSelected) " ✓" else ""}",
                                                fontSize = 10.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = NeonCyan,
                                            selectedLabelColor = Color.Black,
                                            containerColor = PanelGlass,
                                            labelColor = SpaceText
                                        )
                                    )
                                    // Friend Add / Remove Button
                                    IconButton(
                                        onClick = {
                                            if (isFriend) {
                                                viewModel.removeFriend(user.uid, user.displayName)
                                            } else {
                                                viewModel.addFriend(user.uid, user.displayName, user.phoneNumber)
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Text(if (isFriend) "⭐" else "➕", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Selected Recipients Bar
                    if (selectedRecipients.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "🎯 대화 수신 대상 (총 ${selectedRecipients.size}명 지정):",
                                color = NeonCyan,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "전체 해제 ✕",
                                color = NeonRed,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { viewModel.clearMessageRecipients() }
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            selectedRecipients.forEach { target ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = NeonCyan.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(target.displayName, color = NeonCyan, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)

                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "삭제",
                                            tint = NeonCyan,
                                            modifier = Modifier.size(12.dp).clickable { viewModel.removeMessageRecipient(target) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Message Log List
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(messages) { msg ->
                        val isMe = msg.from == "me"
                        val isSys = msg.from == "system"
                        val canEditOrDelete = isMe && viewModel.canEditOrDeleteMessage(msg.timestamp)

                        if (isSys) {
                            Text(
                                text = msg.text,
                                color = SpaceTextSoft,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
                            ) {
                                Card(
                                    modifier = Modifier
                                        .widthIn(max = 290.dp)
                                        .border(
                                            1.dp,
                                            if (isMe) NeonCyan.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.15f),
                                            RoundedCornerShape(12.dp)
                                        ),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isMe) NeonCyan.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.05f)
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isMe) "📤 ${msg.fromName}" else "📩 ${msg.fromName}",
                                                color = if (isMe) NeonCyan else NeonAmber,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (msg.isEdited) {
                                                Text("(수정됨)", color = SpaceTextSoft, fontSize = 9.sp)
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(2.dp))

                                        // Attachment view if exists
                                        if (msg.fileName != null) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color.Black.copy(alpha = 0.3f),
                                                border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.4f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(
                                                        if (msg.isImage) Icons.Default.Image else Icons.Default.AttachFile,
                                                        contentDescription = null,
                                                        tint = NeonGreen,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column {
                                                        Text(msg.fileName, color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                        Text(if (msg.isImage) "📷 첨부 이미지 파일" else "📄 첨부 문서 파일", color = SpaceTextSoft, fontSize = 9.5.sp)
                                                    }
                                                }
                                            }
                                        }

                                        if (msg.text.isNotEmpty()) {
                                            Text(
                                                text = msg.text,
                                                color = SpaceText,
                                                fontSize = 12.5.sp,
                                                lineHeight = 17.sp,
                                                softWrap = true
                                            )
                                        }

                                        // Edit & Delete Action Buttons (within 5 minutes)
                                        if (canEditOrDelete) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.align(Alignment.End)
                                            ) {
                                                Text(
                                                    text = "✏️ 수정",
                                                    color = NeonCyan,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.clickable {
                                                        editingMessageId = msg.id
                                                        editingMessageText = msg.text
                                                    }
                                                )
                                                Text(
                                                    text = "🗑️ 삭제",
                                                    color = NeonRed,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.clickable {
                                                        viewModel.deleteChatMessage(msg.id)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Pending Attachment Indicator Bar
                if (pendingAttachmentName != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = NeonGreen.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(if (pendingAttachmentIsImage) Icons.Default.Image else Icons.Default.AttachFile, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
                                Text("📎 첨부예정: ${pendingAttachmentName}", color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { pendingAttachmentName = null }, modifier = Modifier.size(20.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "취소", tint = NeonRed)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Input Bar with Image & File Attachment Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Attachment options: Image / File
                    IconButton(
                        onClick = {
                            pendingAttachmentName = "사진_수업자료_${System.currentTimeMillis() % 1000}.png"
                            pendingAttachmentIsImage = true
                            viewModel.showToast("📷 이미지가 전송 첨부 파일에 선택되었습니다.")
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = "사진 첨부", tint = NeonGreen)
                    }

                    IconButton(
                        onClick = {
                            pendingAttachmentName = "과제제출_문서_${System.currentTimeMillis() % 1000}.pdf"
                            pendingAttachmentIsImage = false
                            viewModel.showToast("📄 파일 문서가 전송 첨부 파일에 선택되었습니다.")
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = "파일 첨부", tint = NeonCyan)
                    }

                    OutlinedTextField(
                        value = chatText,
                        onValueChange = { chatText = it },
                        placeholder = { Text("문자/메시지 입력...", fontSize = 12.sp) },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText
                        ),
                        textStyle = LocalTextStyle.current.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                        maxLines = 2,
                        singleLine = false,
                        modifier = Modifier.weight(1f)
                    )

                    Button(
                        onClick = {
                            if (chatText.trim().isEmpty() && pendingAttachmentName == null) return@Button
                            viewModel.sendChatMessage(
                                text = chatText.trim(),
                                fileName = pendingAttachmentName,
                                isImage = pendingAttachmentIsImage
                            )
                            chatText = ""
                            pendingAttachmentName = null
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(44.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text(
                            text = if (selectedRecipients.size > 1) "📤 다중전송" else "📤 전송",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // ✏️ Message Edit Dialog (within 5 minutes)
        if (editingMessageId != null) {
            AlertDialog(
                onDismissRequest = { editingMessageId = null },
                title = { Text("✏️ 메시지 내용 수정 (5분 이내)", color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
                text = {
                    Column {
                        Text("전송 후 5분 이내의 메시지만 수정할 수 있습니다.", color = SpaceTextSoft, fontSize = 11.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = editingMessageText,
                            onValueChange = { editingMessageText = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = false,
                            maxLines = 3,
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = SpaceText, unfocusedTextColor = SpaceText)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            editingMessageId?.let { id ->
                                viewModel.editChatMessage(id, editingMessageText)
                            }
                            editingMessageId = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black)
                    ) {
                        Text("수정 완료", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingMessageId = null }) {
                        Text("취소", color = SpaceTextSoft)
                    }
                }
            )
        }
    }
}

// -----------------------------------------------------------------
// EDIT PROFILE MODAL DIALOG
// -----------------------------------------------------------------
@Composable
fun EditProfileModalDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val currentUser = viewModel.currentUser ?: return
    val currentSchool = viewModel.currentSchool

    var displayNameText by remember { mutableStateOf(currentUser.displayName) }
    var phoneNumberText by remember { mutableStateOf(currentUser.phoneNumber) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var inviteCodeText by remember { mutableStateOf(currentSchool?.inviteCode ?: "") }
    var gradeText by remember { mutableStateOf(currentUser.grade) }
    var classNumText by remember { mutableStateOf(currentUser.classNum) }
    var numText by remember { mutableStateOf(currentUser.num) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .clickable { /* prevent closing when clicking inside */ }
                .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = PanelSolid),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(22.dp))
                        Text("✏️ 회원 로그인 정보 수정", color = SpaceText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = SpaceTextSoft)
                    }
                }

                HorizontalDivider(color = Color(0x228CAEC6))

                // Username (Read only)
                OutlinedTextField(
                    value = currentUser.username,
                    onValueChange = {},
                    enabled = false,
                    label = { Text("로그인 계정 (변경 불가)", fontSize = 11.5.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        disabledContainerColor = Color.White.copy(alpha = 0.03f),
                        disabledTextColor = SpaceTextSoft,
                        disabledLabelColor = SpaceTextSoft
                    )
                )

                // Display Name
                OutlinedTextField(
                    value = displayNameText,
                    onValueChange = { displayNameText = it },
                    label = { Text("이름 / 닉네임", fontSize = 11.5.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = SpaceText,
                        unfocusedTextColor = SpaceText
                    )
                )

                // Phone Number
                OutlinedTextField(
                    value = phoneNumberText,
                    onValueChange = { input -> phoneNumberText = formatPhoneNumber(input) },
                    label = { Text("전화번호 (휴대폰 번호)", fontSize = 11.5.sp) },
                    placeholder = { Text("010-XXXX-XXXX", fontSize = 11.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = SpaceText,
                        unfocusedTextColor = SpaceText
                    )
                )

                // Grade / Class / Number Row
                Text("🏫 학년 / 반 / 번호 정보 수정", color = NeonCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = gradeText,
                        onValueChange = { gradeText = it },
                        label = { Text("학년", fontSize = 11.sp) },
                        placeholder = { Text("1", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText
                        )
                    )
                    OutlinedTextField(
                        value = classNumText,
                        onValueChange = { classNumText = it },
                        label = { Text("반", fontSize = 11.sp) },
                        placeholder = { Text("1", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText
                        )
                    )
                    OutlinedTextField(
                        value = numText,
                        onValueChange = { numText = it },
                        label = { Text("번호", fontSize = 11.sp) },
                        placeholder = { Text("15", fontSize = 11.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = SpaceText,
                            unfocusedTextColor = SpaceText
                        )
                    )
                }

                TextButton(onClick = {
                    viewModel.sendPasswordReset(currentUser.username) { errorText = it ?: "비밀번호를 바꾸는 메일을 보냈어요." }
                }) { Text("🔑 비밀번호 변경 메일 받기", color = NeonCyan, fontSize = 12.sp) }

                // School Invite Code
                OutlinedTextField(
                    value = inviteCodeText,
                    onValueChange = { inviteCodeText = it },
                    label = { Text("소속 학교/학원 초대코드 (선택)", fontSize = 11.5.sp) },
                    placeholder = { Text("초대코드 입력 시 해당 학교로 소속 전환", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = SpaceText,
                        unfocusedTextColor = SpaceText
                    )
                )

                errorText?.let { Text(it, color = NeonAmber, fontSize = 12.sp) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = SpaceText),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("취소")
                    }

                    Button(
                        onClick = {
                            viewModel.updateCurrentUserInfo(
                                newDisplayName = displayNameText,
                                newPhoneNumber = phoneNumberText,
                                inviteCode = inviteCodeText,
                                newGrade = gradeText,
                                newClassNum = classNumText,
                                newNum = numText,
                                onResult = { errorText = it; if (it == null) onDismiss() }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("💾 저장하기", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

fun formatPhoneNumber(input: String): String {
    val digits = input.filter { it.isDigit() }.take(11)
    return when {
        digits.length <= 3 -> digits
        digits.length <= 7 -> "${digits.substring(0, 3)}-${digits.substring(3)}"
        else -> "${digits.substring(0, 3)}-${digits.substring(3, 7)}-${digits.substring(7)}"
    }
}

@Composable
fun HomeScreen(viewModel: MainViewModel) {
    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000L)
        }
    }

    val sdfTime = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREAN) }
    val sdfDate = remember { java.text.SimpleDateFormat("yyyy년 MM월 dd일 (E)", java.util.Locale.KOREAN) }
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)

    val greetingText = when {
        hour in 6..11 -> "좋은 아침입니다! ☀️\n활기찬 하루를 시작해 보세요."
        hour in 12..17 -> "즐거운 오후입니다! ☕\n오늘 하루도 힘내세요!"
        hour in 18..21 -> "편안한 저녁 시간입니다! ✨\n하루를 기분 좋게 마무리해 보세요."
        else -> "고요한 밤입니다! 🌙\n오늘 하루도 정말 수고 많으셨습니다."
    }

    val currentUser = viewModel.currentUser
    val currentSchool = viewModel.currentSchool
    val context = androidx.compose.ui.platform.LocalContext.current

    var showMealDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Glowing Digital Clock Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, BorderGlow.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = PanelSolid.copy(alpha = 0.85f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = sdfDate.format(currentTime),
                    color = SpaceTextSoft,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
                
                Text(
                    text = sdfTime.format(currentTime),
                    color = NeonCyan,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    style = androidx.compose.ui.text.TextStyle(
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = NeonCyan.copy(alpha = 0.6f),
                            offset = androidx.compose.ui.geometry.Offset(0f, 0f),
                            blurRadius = 14f
                        )
                    )
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = BorderGlow.copy(alpha = 0.2f)
                )

                Text(
                    text = greetingText,
                    color = SpaceText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
            }
        }

        // Quick Access Cards Grid for Logged-In Users or Guidance Card
        if (currentUser != null) {
            if (viewModel.isTeacher()) {
                SchoolManageCard(viewModel)
            }

            // User & School Registration Info Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = PanelSolid),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "🏫 ${currentSchool?.name ?: "소속 학교 미지정"}",
                                color = NeonCyan,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "👤 ${currentUser.displayName}" + if (viewModel.isTeacher()) " 교사" else " | ${currentUser.grade}학년 ${currentUser.classNum}반 ${currentUser.num}번",
                                color = SpaceText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "초대 코드: ${currentSchool?.inviteCode ?: "-"}",
                                color = SpaceTextSoft,
                                fontSize = 11.sp
                            )
                        }
                    }

                    HorizontalDivider(color = BorderGlow.copy(alpha = 0.2f))

                    // Buttons for Meal Check and Map Linking
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Meal Check Button
                        Button(
                            onClick = {
                                viewModel.fetchSchoolMeal()
                                showMealDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonAmber.copy(alpha = 0.2f), contentColor = NeonAmber),
                            border = BorderStroke(1.dp, NeonAmber),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Text("🍱 급식 확인하기", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        // Map Application Integration Button
                        Button(
                            onClick = {
                                val rawName = currentSchool?.name ?: "학교"
                                val targetSchool = viewModel.cleanSchoolNameForMap(rawName)
                                val query = android.net.Uri.encode(targetSchool)
                                val geoIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=$query"))
                                val chooser = android.content.Intent.createChooser(geoIntent, "학교 위치를 찾아볼 지도 앱을 선택하세요 (카카오맵 / 네이버지도 / 구글지도)")
                                try {
                                    context.startActivity(chooser)
                                } catch (e: Exception) {
                                    viewModel.showToast("⚠️ 실행 가능한 지도 앱이 설치되어 있지 않습니다.")
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonGreen.copy(alpha = 0.2f), contentColor = NeonGreen),
                            border = BorderStroke(1.dp, NeonGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Text("🗺️ 학교 위치 지도", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NeonGreen.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = PanelGlass),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "🚀 바로가기 퀵 메뉴",
                            color = SpaceText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )

                        TextButton(onClick = { viewModel.selectTab("timetable-tab") }) {
                            Text("📅 내 학급 시간표 보기 >", color = NeonCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Quick access items
                    val quickTabs = listOf(
                        Triple("timetable-tab", "📅 학급 시간표", NeonCyan),
                        Triple("rent-tab", "📦 대여 대장", NeonCyan),
                        Triple("suggest-tab", "💬 익명 건의", NeonMagenta),
                        Triple("attend-tab", "📝 출석 점검", NeonGreen),
                        Triple("uniform-tab", "🧥 교복 점검", NeonAmber),
                        Triple("merit-tab", "⭐ 상벌점 가감", NeonPurple)
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quickTabs.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (tabId, label, color) ->
                                    Button(
                                        onClick = { viewModel.selectTab(tabId) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = color.copy(alpha = 0.12f),
                                            contentColor = color
                                        ),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Welcome Guidance Card for logged out
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, BorderGlow.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = PanelGlass),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "🛠️ 포털 주요 제공 기능",
                        color = NeonPurple,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    val items = listOf(
                        "📦 통합 대여 대장" to "학교 비품, 교복 등 대여 물품을 스마트하게 관리하고 승인하세요.",
                        "💬 익명 소통 창구" to "신원 노출 걱정 없는 100% 실시간 익명 건의함으로 학교 생활을 개선하세요.",
                        "📊 편리한 학급 도구" to "출석 체크, 교복 상태 점검, 벌점 관리, 청소 당번, 학급 장부, 자리 배치까지!",
                        "🔍 스마트 분실물 센터" to "잃어버린 물건을 실시간 사진 및 장소 정보로 쉽게 찾으세요."
                    )

                    items.forEach { (title, desc) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("▪", color = NeonCyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Column {
                                Text(title, color = SpaceText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(desc, color = SpaceTextSoft, fontSize = 11.5.sp, lineHeight = 16.sp)
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { viewModel.isAuthModalVisible = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .border(1.dp, NeonGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonGreen.copy(alpha = 0.15f),
                    contentColor = NeonGreen
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("로그인 / 회원가입하고 시작하기", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showMealDialog) {
        MealCheckModalDialog(
            viewModel = viewModel,
            schoolName = currentSchool?.name ?: "소속 학교",
            onDismiss = { showMealDialog = false }
        )
    }
}

@Composable
fun MealCheckModalDialog(
    viewModel: MainViewModel,
    schoolName: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("🍱 학교 급식 날짜별 메뉴 조회", color = NeonAmber, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "🏫 $schoolName",
                    color = NeonCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )

                // Date Navigation Control Header
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, NeonAmber.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                    colors = CardDefaults.cardColors(containerColor = PanelGlass)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { viewModel.setMealDateAndFetch(-1) },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonAmber.copy(alpha = 0.2f), contentColor = NeonAmber),
                                border = BorderStroke(1.dp, NeonAmber),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("◀ 이전 날", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Text(
                                text = viewModel.selectedMealDateFormatted,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Button(
                                onClick = { viewModel.setMealDateAndFetch(1) },
                                colors = ButtonDefaults.buttonColors(containerColor = NeonAmber.copy(alpha = 0.2f), contentColor = NeonAmber),
                                border = BorderStroke(1.dp, NeonAmber),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text("다음 날 ▶", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "📅 오늘 날짜로 이동",
                                color = NeonCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable {
                                        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(java.util.Date())
                                        viewModel.setMealDateAndFetch(0, today)
                                    }
                                    .padding(vertical = 2.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }

                if (viewModel.schoolMealInfoMessage.isNotEmpty()) {
                    Text(
                        text = viewModel.schoolMealInfoMessage,
                        color = SpaceTextSoft,
                        fontSize = 11.sp
                    )
                }

                HorizontalDivider(color = BorderGlow.copy(alpha = 0.2f))

                if (viewModel.isMealLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = NeonAmber, modifier = Modifier.size(28.dp))
                    }
                } else if (viewModel.schoolMealMenu.isEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, NeonAmber.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                        colors = CardDefaults.cardColors(containerColor = PanelSolid.copy(alpha = 0.9f))
                    ) {
                        Text(
                            text = "해당 날짜의 급식 정보가 준비 중이거나 주말/휴업일입니다.",
                            color = SpaceText,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        viewModel.schoolMealMenu.forEach { item ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, NeonAmber.copy(alpha = 0.3f), RoundedCornerShape(10.dp)),
                                colors = CardDefaults.cardColors(containerColor = PanelSolid.copy(alpha = 0.9f))
                            ) {
                                Text(
                                    text = item,
                                    color = SpaceText,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        },

        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color.Black)
            ) {
                Text("확인", fontWeight = FontWeight.Bold)
            }
        },
        containerColor = PanelSolid,
        shape = RoundedCornerShape(16.dp)
    )
}



