package com.example.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 새 버전 안내 파일(app.json). tools/release-app.sh 가 만듭니다. */
data class AppManifest(val versionCode: Long, val versionName: String, val file: String, val sha256: String, val size: Long, val minSdk: Int, val notes: String) {
    companion object {
        fun parse(text: String): AppManifest? = runCatching {
            val o = JSONObject(text)
            AppManifest(o.getLong("versionCode"), o.getString("versionName"), o.getString("file"), o.getString("sha256").lowercase(), o.getLong("size"), o.optInt("minSdk", 24), o.optString("notes"))
                .takeIf { Regex("[A-Za-z0-9._-]+\\.apk").matches(it.file) && Regex("[0-9a-f]{64}").matches(it.sha256) && it.size in 1..300_000_000L }
        }.getOrNull()
    }
}

/**
 * 앱 업데이트. 하루 한 번 안내 파일을 보고 새 버전이면 창으로 알립니다(와이파이면 미리 받아 둠).
 * 설치 전에 크기, SHA-256, 앱 이름, 버전, 서명이 모두 맞는지 확인하고 하나라도 다르면 지웁니다.
 * 플레이스토어에 올릴 때는 이 기능과 REQUEST_INSTALL_PACKAGES 를 빼야 합니다.
 */
object AppUpdate {
    private const val TAG = "AppUpdate"
    private const val DAY_MS = 24 * 3600_000L
    private const val WRONG_FILE = "받은 파일이 올바르지 않아 지웠어요. 잠시 뒤 다시 해 주세요."

    sealed interface State {
        data object None : State
        data object Checking : State
        data class Found(val m: AppManifest) : State
        data class Downloading(val m: AppManifest, val percent: Int) : State
        data class Ready(val m: AppManifest) : State
        data class Installing(val m: AppManifest) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.None)
    val state = _state.asStateFlow()
    private val _visible = MutableStateFlow(false)
    val visible = _visible.asStateFlow()
    val enabled: Boolean get() = BuildConfig.APP_UPDATE_URL.isNotEmpty()

    private val running = Mutex()
    private val client by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app_update", Context.MODE_PRIVATE)
    private fun apk(ctx: Context) = File(File(ctx.noBackupFilesDir, "update"), "new.apk")
    private fun metered(ctx: Context) = (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered != false

    /** 앱을 열 때 하루 한 번. 실패해도 조용히 넘어가고 다음에 다시 합니다. */
    suspend fun auto(ctx: Context) {
        if (!enabled || _state.value !is State.None) return
        exclusive {
            val now = System.currentTimeMillis()
            if (now - prefs(ctx).getLong("last", 0) in 0 until DAY_MS) return@exclusive
            try {
                val m = fetch(ctx)
                if (m == null) apk(ctx).delete()
                else {
                    if (problem(ctx, m) == null) _state.value = State.Ready(m)
                    else if (metered(ctx)) _state.value = State.Found(m)
                    else { download(ctx, m); _state.value = State.Ready(m) }
                    _visible.value = true
                }
                prefs(ctx).edit().putLong("last", now).apply()
            } catch (e: Exception) {
                Log.w(TAG, "업데이트 확인 실패", e)
                _state.value = State.None
            }
        }
    }

    /** 메뉴의 "업데이트 확인". 최신이면 false */
    suspend fun checkNow(ctx: Context): Boolean {
        when (_state.value) {
            is State.None, is State.Failed -> Unit
            else -> { _visible.value = true; return true }
        }
        var found = true
        exclusive {
            _state.value = State.Checking
            _state.value = try {
                val m = fetch(ctx)
                if (m == null) { found = false; State.None } else if (problem(ctx, m) == null) State.Ready(m) else State.Found(m)
            } catch (e: Exception) {
                Log.w(TAG, "업데이트 확인 실패", e)
                State.Failed("새 버전을 확인하지 못했어요. 인터넷 연결을 확인해 주세요.")
            }
        }
        if (found) _visible.value = true
        return found
    }

    /** 업데이트 버튼: 받고, 설치 허용이 없으면 허용 화면을 열고, 있으면 설치합니다. */
    suspend fun update(ctx: Context) {
        val s = _state.value
        val m = (s as? State.Found)?.m ?: (s as? State.Ready)?.m ?: return
        exclusive {
            if (s is State.Found) {
                try { download(ctx, m); _state.value = State.Ready(m) } catch (e: Exception) {
                    Log.w(TAG, "앱 받기 실패", e)
                    _state.value = State.Failed("새 버전을 받지 못했어요. 잠시 뒤 다시 해 주세요.")
                    return@exclusive
                }
            }
            if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
                // 허용하고 돌아와 "업데이트"를 다시 누릅니다.
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return@exclusive
            }
            problem(ctx, m)?.let { Log.w(TAG, it); apk(ctx).delete(); _state.value = State.Failed(WRONG_FILE); return@exclusive }
            _state.value = State.Installing(m)
            try { install(ctx, m) } catch (e: Exception) {
                Log.w(TAG, "설치 시작 실패", e)
                _state.value = State.Failed("설치를 시작하지 못했어요. 잠시 뒤 다시 해 주세요.")
            }
        }
    }

    fun close() {
        _visible.value = false
        if (_state.value is State.Failed) _state.value = State.None
    }

    private suspend fun exclusive(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        if (running.tryLock()) try { block() } finally { running.unlock() }
    }

    /** 새 버전이 없으면 null */
    private fun fetch(ctx: Context): AppManifest? {
        val request = Request.Builder().url(BuildConfig.APP_UPDATE_URL).header("Cache-Control", "no-cache").build()
        val text = client.newCall(request).execute().use { r -> if (!r.isSuccessful) error("안내 파일 HTTP ${r.code}"); r.body?.string().orEmpty() }
        val m = AppManifest.parse(text) ?: error("안내 파일 형식 오류")
        return m.takeIf { it.versionCode > BuildConfig.VERSION_CODE && Build.VERSION.SDK_INT >= it.minSdk }
    }

    private fun download(ctx: Context, m: AppManifest) {
        val f = apk(ctx)
        f.parentFile?.mkdirs()
        _state.value = State.Downloading(m, 0)
        val request = Request.Builder().url(BuildConfig.APP_UPDATE_URL.substringBeforeLast('/') + "/" + m.file).header("Accept-Encoding", "identity").build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) error("앱 파일 HTTP ${r.code}")
            val input = r.body?.byteStream() ?: error("빈 응답")
            f.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var got = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    got += n
                    if (got > m.size) error("파일이 안내보다 큼")
                    out.write(buf, 0, n)
                    _state.value = State.Downloading(m, (got * 100 / m.size).toInt())
                }
            }
        }
        problem(ctx, m)?.let { f.delete(); error(it) }
    }

    /** 받은 파일에 문제가 있으면 이유, 설치해도 되면 null */
    private fun problem(ctx: Context, m: AppManifest): String? {
        val f = apk(ctx)
        if (f.length() != m.size) return "크기가 다름"
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        if (md.digest().joinToString("") { "%02x".format(it) } != m.sha256) return "검증값이 다름"
        val pm = ctx.packageManager
        val new = pm.getPackageArchiveInfo(f.path, signFlag) ?: return "앱 파일이 아님"
        if (new.packageName != ctx.packageName) return "다른 앱"
        if (code(new) != m.versionCode || code(new) <= BuildConfig.VERSION_CODE) return "버전이 다름"
        val mine = signers(pm.getPackageInfo(ctx.packageName, signFlag))
        return if (mine.isEmpty() || signers(new) != mine) "서명이 다름" else null
    }

    @Suppress("DEPRECATION")
    private val signFlag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    private fun code(p: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> =
        (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures).orEmpty().map { it.toCharsString() }.toSet()

    private fun install(ctx: Context, m: AppManifest) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(m.size)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app", 0, m.size).use { out -> apk(ctx).inputStream().use { it.copyTo(out, 1 shl 16) }; session.fsync(out) }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(ctx, 7301, Intent(ctx, AppUpdateReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) { runCatching { installer.abandonSession(id) }; throw e }
    }

    /** 안드로이드가 알려 준 설치 결과 */
    fun onResult(ctx: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> { _state.value = State.None; _visible.value = false }
            else -> {
                Log.w(TAG, "설치 실패 $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                val m = (_state.value as? State.Installing)?.m
                _state.value = when {
                    status == PackageInstaller.STATUS_FAILURE_ABORTED && m != null -> State.Ready(m) // 확인 창에서 취소
                    status == PackageInstaller.STATUS_FAILURE_STORAGE -> State.Failed("저장 공간이 모자라 설치하지 못했어요.")
                    else -> State.Failed("설치하지 못했어요. 잠시 뒤 다시 해 주세요.")
                }
            }
        }
    }
}

class AppUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdate.onResult(context.applicationContext, intent)
}
