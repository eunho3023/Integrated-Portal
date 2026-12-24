package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.AppUpdate
import com.example.data.AppUpdate.State
import com.example.ui.theme.*
import kotlinx.coroutines.launch

/** 앱을 열 때 새 버전을 확인하고, 있으면 창으로 알립니다. */
@Composable
fun AppUpdateDialog() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { AppUpdate.auto(ctx) }
    val visible by AppUpdate.visible.collectAsState()
    val state by AppUpdate.state.collectAsState()
    if (!visible) return
    val s = state
    val m = when (s) { is State.Found -> s.m; is State.Downloading -> s.m; is State.Ready -> s.m; is State.Installing -> s.m; else -> null }
    if (m == null && s !is State.Failed) return
    AlertDialog(
        onDismissRequest = { AppUpdate.close() },
        title = { Text(if (m != null) "새 버전 ${m.versionName}이 나왔어요" else "업데이트하지 못했어요", color = SpaceText, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (m != null && m.notes.isNotBlank()) Text(m.notes, color = SpaceText, fontSize = 13.sp)
                when (s) {
                    is State.Found -> Text("약 ${m!!.size / 1_000_000}MB를 받아요. 와이파이가 아니면 데이터 요금이 들 수 있어요.", color = SpaceTextSoft, fontSize = 12.sp)
                    is State.Downloading -> { LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = NeonCyan); Text("받는 중 ${s.percent}%", color = SpaceTextSoft, fontSize = 12.sp) }
                    is State.Ready -> Text("설치하면 앱이 잠깐 닫혀요. 처음에는 휴대폰이 '이 출처 허용'을 물을 수 있어요. 허용한 뒤 돌아와 업데이트를 다시 눌러 주세요.", color = SpaceTextSoft, fontSize = 12.sp)
                    is State.Installing -> Text("설치하는 중이에요.", color = SpaceTextSoft, fontSize = 12.sp)
                    is State.Failed -> Text(s.message, color = SpaceTextSoft, fontSize = 13.sp)
                    else -> Unit
                }
            }
        },
        confirmButton = {
            if (s is State.Found || s is State.Ready) TextButton(onClick = { scope.launch { AppUpdate.update(ctx) } }) { Text("업데이트", color = NeonCyan, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { AppUpdate.close() }) { Text(if (s is State.Found || s is State.Ready) "나중에" else "닫기", color = SpaceTextSoft) } }
    )
}

/** 메뉴 맨 아래의 버전 표시. 누르면 바로 확인합니다. */
@Composable
fun AppVersionButton() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    TextButton(enabled = AppUpdate.enabled, onClick = {
        scope.launch { if (!AppUpdate.checkNow(ctx)) Toast.makeText(ctx, "최신 버전이에요.", Toast.LENGTH_SHORT).show() }
    }) { Text("앱 버전 ${BuildConfig.VERSION_NAME} · 업데이트 확인", color = SpaceTextSoft, fontSize = 12.sp) }
}
