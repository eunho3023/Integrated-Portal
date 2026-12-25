package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.excelText
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

/** 표를 엑셀에 붙여 넣을 수 있게 복사하거나 다른 앱으로 보냅니다. [rows] 의 첫 줄은 제목이고, 기록이 없으면 비어 있습니다. */
@Composable
internal fun CopyButtons(viewModel: MainViewModel, what: String, label: String = "엑셀용 복사", rows: () -> List<List<Any?>>) {
    val context = LocalContext.current
    fun send(work: (String) -> Unit) {
        val table = rows()
        if (table.size < 2) return viewModel.showToast("복사할 $what 기록이 없어요.")
        // 표가 아주 크면 안드로이드가 거절합니다.
        runCatching { work(excelText(table)) }.onFailure { viewModel.showToast("⚠️ 기록이 너무 많아 보내지 못했어요. 웹에서 복사해 주세요.") }
    }
    SmallButton(label, NeonGreen) {
        send {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(what, it))
            viewModel.showToast("📋 $what 기록을 복사했어요. 엑셀에 붙여 넣으세요.")
        }
    }
    SmallButton("공유하기", NeonCyan) {
        send {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "$what 기록")
                putExtra(Intent.EXTRA_TEXT, it)
            }, "$what 기록 공유"))
        }
    }
}

@Composable
private fun SmallButton(text: String, color: Color, onClick: () -> Unit) = Button(
    onClick = onClick,
    colors = ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.15f), contentColor = color),
    shape = RoundedCornerShape(8.dp), modifier = Modifier.height(36.dp), contentPadding = PaddingValues(horizontal = 12.dp)
) { Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
