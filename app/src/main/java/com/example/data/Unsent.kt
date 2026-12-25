package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 아직 서버의 답을 받지 못한 저장이 있는지 기억합니다. 인터넷 없이 저장한 뒤 앱을 닫아도 남도록 폰에 표시해 둡니다.
 * 이 표시가 있으면 앱을 다시 열 때 바로 로그아웃하지 않고, 먼저 보냅니다. 로그아웃하면 서버가 거절해서 사라지기 때문입니다.
 */
object Unsent {
    private const val KEY = "unsent_writes"
    private const val HIDDEN = "hidden_session"
    private var prefs: SharedPreferences? = null
    private var waiting = 0
    /** 지난번에 앱을 닫을 때 남아 있던 것 */
    private var carried = false
    private val _any = MutableStateFlow(false)
    val any = _any.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        carried = prefs?.getBoolean(KEY, false) == true
        _any.value = carried
    }

    /** 로그인 화면 뒤에 앞사람의 계정이 남아 있는지. "로그인 유지"를 켜고 앱을 다시 열어도 그 계정이 열리지 않게 폰에 적어 둡니다. */
    var hidden: Boolean
        get() = prefs?.getBoolean(HIDDEN, false) == true
        set(on) { prefs?.edit()?.putBoolean(HIDDEN, on)?.commit() }

    fun <T> track(task: Task<T>): Task<T> {
        change { waiting++ }
        return task.addOnCompleteListener { change { waiting-- } }
    }

    /** 지난번에 남은 것까지 서버가 모두 답했습니다. */
    fun sent() = change { carried = false }

    @Synchronized
    private fun change(work: () -> Unit) {
        work()
        val now = carried || waiting > 0
        if (now == _any.value) return
        _any.value = now
        prefs?.edit()?.putBoolean(KEY, now)?.apply()
    }
}
