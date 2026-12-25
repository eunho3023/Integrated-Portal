package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.data.Push
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

/** 홈의 알림 켜고 끄기. 처음 로그인하면 휴대폰의 알림 허용을 한 번 묻습니다. */
@Composable
fun PushCard(viewModel: MainViewModel) {
    val user = viewModel.currentUser ?: return
    val context = LocalContext.current
    var on by remember { mutableStateOf(Push.isOn(context)) }
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    fun request() { Push.setAsked(context); if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = NotificationManagerCompat.from(context).areNotificationsEnabled() }
    LaunchedEffect(user.uid) { if (on && !allowed && !Push.wasAsked(context)) request() }

    GlassmorphicCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🔔 휴대폰 알림", color = NeonCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(if (user.role == "teacher") "새 공지와 학교 전체 일정을 알려 드려요." else "새 공지와 우리 반 숙제·시험을 알려 드려요.", color = SpaceTextSoft, fontSize = 12.sp)
            }
            Switch(checked = on, onCheckedChange = { on = it; Push.setOn(context, it, user); if (it && !allowed && !Push.wasAsked(context)) request() })
        }
        if (on && !allowed) {
            Text("휴대폰에서 스쿨노트 알림이 꺼져 있어요.", color = NeonAmber, fontSize = 12.sp)
            TextButton(onClick = {
                context.startActivity(if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }) { Text("휴대폰 설정에서 켜기", color = NeonCyan) }
        }
    }
}
