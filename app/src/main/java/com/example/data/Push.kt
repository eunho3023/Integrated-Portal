package com.example.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 새 공지와 우리 반 숙제·시험을 휴대폰에 알려 줍니다. 보내는 일은 functions/api/notify.js 가 합니다. */
object Push {
    private const val CHANNEL = "news"
    private const val TAG = "Push"
    private val url = if (BuildConfig.FIREBASE_EMULATOR) "http://10.0.2.2:8788/api/notify" else "https://school-note.pages.dev/api/notify"
    private val tabs = setOf("notice-tab", "schedule-tab")

    /** 알림을 눌러 들어왔을 때 열 메뉴 */
    var openTab by mutableStateOf<String?>(null)
    /** 내가 방금 올린 글. 내 휴대폰에는 알리지 않습니다. */
    private var lastSent = ""
    private var wanted = emptySet<String>()

    private fun prefs(context: Context) = context.getSharedPreferences("push", Context.MODE_PRIVATE)
    fun isOn(context: Context) = prefs(context).getBoolean("on", true)
    fun wasAsked(context: Context) = prefs(context).getBoolean("asked", false)
    fun setAsked(context: Context) = prefs(context).edit().putBoolean("asked", true).apply()
    fun setOn(context: Context, on: Boolean, user: UserEntity?) { prefs(context).edit().putBoolean("on", on).apply(); sync(context, user) }

    /** 알림을 받는 묶음의 이름. functions/api/notify.js 의 topicOf 와 같습니다. */
    private fun topic(schoolId: String, scope: String) = (if (BuildConfig.FIREBASE_EMULATOR) "t_" else "n_") +
        MessageDigest.getInstance("SHA-256").digest("$schoolId/$scope".toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    /** 지금 회원의 학교와 반 알림만 받도록 맞춥니다. [user] 가 없으면 모두 끊습니다. */
    fun sync(context: Context, user: UserEntity?) {
        val now = if (user == null || user.schoolId.isEmpty() || !isOn(context)) emptySet() else setOfNotNull(
            topic(user.schoolId, "all"), if (user.role == "teacher") null else topic(user.schoolId, "${user.grade}학년-${user.classNum}반"))
        val p = prefs(context)
        // 끊는 데 실패한 묶음도 남겨 두었다가 다음에 다시 끊습니다.
        val known = p.getStringSet("topics", emptySet()).orEmpty()
        if (now == wanted && known == now) return
        wanted = now
        p.edit().putStringSet("topics", known + now).apply()
        createChannel(context)
        try {
            val fcm = FirebaseMessaging.getInstance()
            now.forEach { t -> fcm.subscribeToTopic(t).addOnFailureListener { Log.w(TAG, "알림 신청 실패", it); wanted = emptySet() } }
            (known - now).forEach { t ->
                fcm.unsubscribeFromTopic(t).addOnSuccessListener {
                    if (t !in wanted) p.edit().putStringSet("topics", p.getStringSet("topics", emptySet()).orEmpty() - t).apply()
                }.addOnFailureListener { Log.w(TAG, "알림 끊기 실패", it) }
            }
        } catch (e: Exception) { Log.w(TAG, "알림을 쓸 수 없는 휴대폰", e) }
    }

    /** 방금 올린 글을 알립니다. 보내지 못하면 false 입니다. */
    suspend fun announce(kind: String, key: String, id: Long): Boolean = withContext(Dispatchers.IO) {
        lastSent = id.toString()
        try {
            val token = Fb.auth.currentUser?.getIdToken(false)?.awaitTask()?.token ?: return@withContext false
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 15_000
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("kind", kind).put("key", key).put("id", id.toString()).toString().toByteArray()) }
                (c.responseCode == 200).also { if (!it) Log.w(TAG, "알림 서버 응답 ${c.responseCode}") }
            } finally { c.disconnect() }
        } catch (e: Exception) { Log.w(TAG, "알림을 보내지 못함", e); false }
    }

    /** 다른 앱도 이 화면을 열 수 있으므로 정해 둔 메뉴만 받습니다. */
    fun readTab(intent: Intent?) { intent?.getStringExtra("tab")?.takeIf { it in tabs }?.let { openTab = it } }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "공지와 숙제·시험", NotificationManager.IMPORTANCE_HIGH))
    }

    /** 앱을 보고 있을 때는 휴대폰이 알림을 대신 띄워 주지 않으므로 직접 띄웁니다. */
    fun show(context: Context, title: String, body: String, tab: String, id: String) {
        val manager = NotificationManagerCompat.from(context)
        if (id == lastSent || !isOn(context) || !manager.areNotificationsEnabled()) return
        createChannel(context)
        val open = Intent(context, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, tab.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            manager.notify(tab.removeSuffix("-tab"), 0, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title).setContentText(body).setContentIntent(tap).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build())
        } catch (e: SecurityException) { Log.w(TAG, "알림 권한이 없음", e) }
    }
}

class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val n = message.notification ?: return
        Push.show(this, n.title.orEmpty(), n.body.orEmpty(), message.data["tab"].orEmpty(), message.data["id"].orEmpty())
    }
}
