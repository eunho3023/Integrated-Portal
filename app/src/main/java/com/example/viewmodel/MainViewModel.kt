package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repository = AppRepository(db.appDao()) { isFirebaseConnected }

    // SharedPreferences for Auto Login
    private val prefs = application.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var isAutoLoginEnabled by mutableStateOf(prefs.getBoolean("auto_login_enabled", false))
        private set

    fun setAutoLogin(enabled: Boolean) {
        isAutoLoginEnabled = enabled
        prefs.edit().putBoolean("auto_login_enabled", enabled).apply()
    }

    // Today's date string (YYYY-MM-DD)
    var todayDateString by mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        private set

    /** 앱을 켜 둔 채 날이 바뀌면 "오늘"도 넘깁니다. 보고 있던 급식이 오늘 것이었으면 함께 넘깁니다. */
    fun refreshToday() {
        val now = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (now == todayDateString) return
        val mealWasToday = selectedMealDateYmd == todayDateString.replace("-", "")
        todayDateString = now
        if (mealWasToday) setMealDateAndFetch(specificYmd = now.replace("-", ""))
    }

    // Active session states
    private val authRepository = AuthRepository()
    private var schoolInfo by mutableStateOf<SchoolInfo?>(null)

    /** 로그인은 했지만 아직 소속 학교를 정하지 않은 상태 */
    var needsSchool by mutableStateOf(false)
        private set
    var currentUser by mutableStateOf<UserEntity?>(null)
        private set
    var currentSchool by mutableStateOf<SchoolEntity?>(null)
        private set
    /** 우리 학교의 초대 코드. 교사가 아니면 비어 있습니다. */
    var inviteCode by mutableStateOf("")
        private set
    var isAuthModalVisible by mutableStateOf(false)

    // Active tab state
    var activeTab by mutableStateOf("home-tab")
    val tabHistory = mutableStateListOf<String>()

    fun selectTab(tabId: String) {
        if (activeTab != tabId) {
            if (activeTab.isNotEmpty()) {
                if (tabHistory.isEmpty() || tabHistory.last() != activeTab) {
                    tabHistory.add(activeTab)
                }
            }
            activeTab = tabId
        }
    }

    fun navigateBack(): Boolean {
        if (tabHistory.isNotEmpty()) {
            val prevTab = tabHistory.removeAt(tabHistory.size - 1)
            activeTab = prevTab
            return true
        } else if (activeTab != "home-tab") {
            activeTab = "home-tab"
            return true
        }
        return false
    }

    // UI unlock/security states (역할에 따라 applyRoleAccess 가 정함)
    var rentAdminUnlocked by mutableStateOf(false)
    var uniformUnlocked by mutableStateOf(false)
    var attendUnlocked by mutableStateOf(false)
    var meritUnlocked by mutableStateOf(false)
    var fundUnlocked by mutableStateOf(false)
    var lostAdminUnlocked by mutableStateOf(false)


    // Filter states for Rental tab
    var rentSearchKeyword by mutableStateOf("")
    var rentStatusFilter by mutableStateOf("전체")

    // Notification toast stack
    val toasts = mutableStateListOf<String>()

    // Meal Date State
    var selectedMealDateYmd by mutableStateOf(SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date()))
    var selectedMealDateFormatted by mutableStateOf(SimpleDateFormat("yyyy년 MM월 dd일 (E)", Locale.KOREAN).format(Date()))

    /** 교사와 학생회가 고른 반. 나머지는 자기 반만 봅니다. */
    private var schedulePick by mutableStateOf<Pair<String, String>?>(null)
    private var seatPick by mutableStateOf<Pair<String, String>?>(null)
    /** 아직 저장하지 않은 자리 */
    var seatDraft by mutableStateOf<SeatPlan?>(null)

    val effectiveSchoolId: String get() = currentUser?.schoolId ?: ""

    // Flows driven by the active schoolId
    private val activeSchoolIdFlow = snapshotFlow { effectiveSchoolId }
    private val firestoreSyncManager = FirestoreSyncManager(db.appDao(), application.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE))

    var isFirebaseConnected by mutableStateOf(false)
        private set

    /** 지난번에 못 보낸 기록을 보내는 중. 아직 계정이 연결되어 있지만 화면에는 로그인하지 않은 것으로 보입니다. */
    private var sendingOld by mutableStateOf(false)
    private var sendJob: kotlinx.coroutines.Job? = null
    private var warnedOld = false
    /** 폰의 자료를 지울 때마다 올려, 같은 사람이 다시 들어와도 자료를 새로 받게 합니다. */
    private val cacheRound = MutableStateFlow(0)
    /** 화면을 떠난 목록도 메모리에 남으므로, 폰의 자료를 지울 때 함께 비웁니다. */
    private val whileViewed = SharingStarted { viewers ->
        cacheRound.flatMapLatest { round ->
            val usual = SharingStarted.WhileSubscribed(5000).command(viewers)
            if (round == 0) usual else usual.onStart { emit(SharingCommand.STOP_AND_RESET_REPLAY_CACHE) }
        }
    }

    init {
        try {
            val connectedRef = Fb.db.getReference(".info/connected")
            connectedRef.addValueEventListener(object : com.google.firebase.database.ValueEventListener {
                override fun onDataChange(snapshot: com.google.firebase.database.DataSnapshot) {
                    isFirebaseConnected = snapshot.getValue(Boolean::class.java) ?: false
                }
                override fun onCancelled(error: com.google.firebase.database.DatabaseError) {
                    isFirebaseConnected = false
                }
            })
        } catch (e: Exception) {
            android.util.Log.e("MainViewModel", "Failed to setup Firebase connected listener", e)
            isFirebaseConnected = false
        }

        // 끊긴 지 오래되면 Firebase 가 다시 연결하는 데 30초쯤 걸리므로, 인터넷이 돌아오면 바로 연결합니다.
        viewModelScope.launch {
            var lost = false
            // 인터넷 상태를 알 수 없는 폰에서는 예전처럼 Firebase 가 알아서 다시 연결합니다.
            authRepository.network(application).catch { Log.w("MainViewModel", "인터넷 상태를 읽지 못함", it) }.collectLatest { network ->
                if (network == null) { lost = true; return@collectLatest }
                // 막 켜진 인터넷이 자리 잡을 시간. 앱을 켤 때는 처음 연결하는 중이므로 더 기다립니다.
                delay(if (lost) 1_000 else 5_000)
                if (!isFirebaseConnected && authRepository.signedIn != null) authRepository.reconnect()
            }
        }

        // 같은 사람이라도 역할이나 반이 바뀌면 읽을 수 있는 자료가 달라지므로 다시 연결합니다.
        viewModelScope.launch {
            combine(cacheRound, snapshotFlow { currentUser?.let { listOf(it.schoolId, it.uid, it.role, myClassKey()) } }) { round, session -> round to session }.distinctUntilChanged().collect {
                // 알림이 늦게 오면 앞사람일 수 있어, 지금 로그인한 사람을 다시 봅니다.
                val me = currentUser
                if (me != null) firestoreSyncManager.startSync(me.schoolId, me.uid, me.role, myClassKey()) else firestoreSyncManager.stopSync()
            }
        }

        viewModelScope.launch {
            snapshotFlow { currentUser?.schoolId.orEmpty() }.flatMapLatest { id ->
                if (id.isEmpty()) flowOf(null)
                else authRepository.schoolFlow(id).catch { Log.w("MainViewModel", "학교 정보를 읽지 못함", it); emit(null) }
            }.collect { schoolInfo = it; currentSchool = it?.school }
        }
        viewModelScope.launch {
            snapshotFlow { currentUser?.takeIf { it.role == "teacher" }?.schoolId.orEmpty() }.flatMapLatest { id ->
                if (id.isEmpty()) flowOf("") else authRepository.inviteCodeFlow(id).catch { Log.w("MainViewModel", "초대 코드를 읽지 못함", it); emit("") }
            }.collect { inviteCode = it }
        }

        viewModelScope.launch { repository.erasePasswords() }
        viewModelScope.launch { repository.failures.collect { showToast(it) } }

        // 자동 로그인을 켜지 않았으면 앱을 새로 열 때마다 다시 로그인합니다. 못 보낸 기록이 있으면 로그인 화면을 보여 준 채 먼저 보냅니다.
        Unsent.init(application)
        if (Unsent.any.value || Unsent.hidden) {
            sendingOld = authRepository.signedIn != null && (Unsent.hidden || !isAutoLoginEnabled)
            Unsent.hidden = sendingOld
            if (sendingOld) showToast("📤 지난번에 저장한 기록이 남아 있어요. 인터넷에 연결되면 보내요.")
            sendOld()
        }
        if (!isAutoLoginEnabled && !sendingOld) authRepository.signOut()
        viewModelScope.launch {
            combine(authRepository.userFlow(), snapshotFlow { sendingOld }) { _, hidden -> if (hidden) null else authRepository.signedIn }.distinctUntilChanged().flatMapLatest { user ->
                if (user == null) flowOf(false to null)
                else authRepository.profileFlow(user).map { true to it }.catch {
                    Log.w("MainViewModel", "회원 정보를 읽지 못함", it)
                    if (Fb.auth.currentUser != null) showToast("⚠️ 회원 정보를 읽지 못했습니다. 잠시 뒤 다시 로그인해 주세요.")
                    emit(false to null)
                }
            }.collect { (signedIn, profile) ->
                if (!signedIn && (currentUser != null || needsSchool)) isAuthModalVisible = false
                val isNewLogin = profile != null && profile.uid != currentUser?.uid
                val roleChanged = profile?.role != currentUser?.role
                // 앞사람 자료를 다 지운 뒤에 화면을 엽니다.
                if (firestoreSyncManager.openFor(profile?.schoolId.orEmpty(), profile?.uid.orEmpty())) cacheRound.value++
                if (profile?.uid != currentUser?.uid || profile?.schoolId != currentUser?.schoolId) schoolWeek = null
                currentUser = profile
                needsSchool = signedIn && profile == null
                // 자동 로그인을 끈 사람도 알림은 계속 받도록, 로그인하지 않은 상태에서는 그대로 둡니다.
                if (signedIn) Push.sync(getApplication(), profile)
                if (isNewLogin || roleChanged) applyRoleAccess()
                if (needsSchool) isAuthModalVisible = true
                if (isNewLogin) {
                    seatDraft = null; seatPick = null; schedulePick = null
                    isAuthModalVisible = false
                    showToast("👤 ${profile?.displayName}님 환영합니다!")
                }
            }
        }
    }

    private fun sendOld() {
        sendJob = viewModelScope.launch {
            authRepository.awaitSent()
            Unsent.sent()
            if (sendingOld) { authRepository.signOut(); Unsent.hidden = false; sendingOld = false }
        }
    }

    /** 로그인하기 전에 앞사람이 못 보낸 기록을 먼저 보냅니다. */
    private suspend fun enter(mail: String, signIn: suspend () -> Unit) {
        if (!isFirebaseConnected) authRepository.reconnect()
        if (sendingOld) withTimeoutOrNull(10_000) { sendJob?.join() }
        if (!sendingOld) return signIn()
        if (!warnedOld && !mail.equals(authRepository.signedIn?.email, ignoreCase = true)) {
            warnedOld = true
            throw UserMessageException("앞사람이 인터넷 없이 저장한 기록을 아직 보내지 못했어요. 인터넷을 확인하고 잠시 뒤 다시 해 주세요. 지금 한 번 더 누르면 그 기록은 사라지고 로그인돼요.")
        }
        sendJob?.cancel()
        try { signIn(); Unsent.hidden = false; sendingOld = false } finally { sendOld() }
    }

    /** 회원과 학교 정보는 늦게 저장되면 안 되므로 인터넷에 연결됐을 때만 바꿉니다. */
    private suspend fun needInternet() {
        if (isFirebaseConnected) return
        authRepository.reconnect()
        withTimeoutOrNull(5_000) { snapshotFlow { isFirebaseConnected }.first { it } } ?: throw UserMessageException("인터넷에 연결되지 않아 저장하지 못했어요. 연결을 확인하고 다시 해 주세요.")
    }

    override fun onCleared() {
        super.onCleared()
        firestoreSyncManager.stopSync()
    }

    private suspend fun fetchFromNeis(urlStr: String): String = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(urlStr)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        } finally {
            connection?.disconnect()
        }
    }

    private val activeSchoolApiKey: String
        get() {
            val configKey = com.example.BuildConfig.NEIS_API_KEY
            return if (configKey.isNullOrEmpty() || configKey == "MY_NEIS_API_KEY" || configKey == "58dd3d1833f0420cb1b15a5635252679") {
                "58dd3d1833f0420cb1b15a5635252679"
            } else {
                configKey
            }
        }

    /** 학교 이름으로 교육청(NEIS) 자료를 찾습니다. */
    suspend fun findSchools(query: String): List<NeisSchool> {
        val name = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val response = fetchFromNeis("https://open.neis.go.kr/hub/schoolInfo?KEY=$activeSchoolApiKey&Type=json&pIndex=1&pSize=20&SCHUL_NM=$name")
        if (response.isEmpty()) throw UserMessageException("교육청 서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.")
        val rows = JSONObject(response).optJSONArray("schoolInfo")?.optJSONObject(1)?.optJSONArray("row") ?: return emptyList()
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map {
            NeisSchool(it.optString("SCHUL_NM"), it.optString("ORG_RDNMA"), it.optString("ATPT_OFCDC_SC_CODE"), it.optString("SD_SCHUL_CODE"))
        }
    }

    fun showToast(msg: String) {
        toasts.add(msg)
        if (toasts.size > 5) {
            toasts.removeAt(0)
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            toasts.remove(msg)
        }
    }

    private fun allow(ok: Boolean, who: String): Boolean {
        if (!ok) showToast("🔒 $who 이상만 할 수 있습니다.")
        return ok
    }

    // Role convenience methods
    fun isTeacher(): Boolean = currentUser?.role == "teacher"
    fun isStaffUp(): Boolean = isTeacher() || currentUser?.role == "staff"
    fun isLeaderUp(): Boolean = isStaffUp() || currentUser?.role == "leader"

    val rentals: StateFlow<List<RentalEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getRentalsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val suggestions: StateFlow<List<SuggestionEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getSuggestionsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val rosterNames: StateFlow<List<RosterNameEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getRosterNamesFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val uniformChecks: StateFlow<List<UniformCheckEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getUniformChecksFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val attendances: StateFlow<List<AttendanceEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getAttendancesFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val meritLogs: StateFlow<List<MeritLogEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getMeritLogsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val cleanZones: StateFlow<List<CleanZoneEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getCleanZonesFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val funds: StateFlow<List<FundEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getFundsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val votes: StateFlow<List<VoteEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getVotesFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val lostItems: StateFlow<List<LostItemEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getLostItemsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val itemStocks: StateFlow<List<ItemStockEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getItemStocksFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val wrongAnswers: StateFlow<List<WrongAnswerEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getWrongAnswersFlow(schoolId)
        }
        .map { all -> all.map { it.copy(aiAnalysis = realAi(it.aiAnalysis), aiSimilarQuestion = realAi(it.aiSimilarQuestion)) } }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val questions: StateFlow<List<QuestionEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getQuestionsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val projectGroups: StateFlow<List<ProjectGroupEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectGroupsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val projectTasks: StateFlow<List<ProjectTaskEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectTasksFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val projectResources: StateFlow<List<ProjectResourceEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectResourcesFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    val projectEvaluations: StateFlow<List<ProjectEvaluationEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectEvaluationsFlow(schoolId)
        }
        .stateIn(viewModelScope, whileViewed, emptyList())

    var selectedProjectId by mutableStateOf<Long?>(null)

    val allUsers: StateFlow<List<UserEntity>> = repository.getAllUsersFlow()
        .stateIn(viewModelScope, whileViewed, emptyList())

    // -------------------------------------------------------------
    // AUTHENTICATION AND SCHOOL CODES FLOW
    // -------------------------------------------------------------
    /** 화면의 버튼에서 부르는 계정 작업. 실패하면 이유를, 성공하면 null 을 돌려줍니다. */
    private fun account(onResult: (String?) -> Unit, work: suspend () -> Unit) {
        viewModelScope.launch {
            val error = try {
                work()
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainViewModel", "계정 작업 실패", e)
                AuthRepository.message(e)
            }
            onResult(error)
        }
    }

    fun login(email: String, password: String, onResult: (String?) -> Unit) =
        account(onResult) { enter(authRepository.mailOf(email.trim())) { authRepository.signIn(email.trim(), password) } }

    fun signUp(email: String, password: String, onResult: (String?) -> Unit) =
        account(onResult) { enter(email.trim()) { authRepository.signUp(email.trim(), password) } }

    fun sendPasswordReset(email: String, onResult: (String?) -> Unit) =
        account(onResult) { authRepository.sendPasswordReset(email.trim()) }

    fun joinSchool(code: String, name: String, grade: String, classNum: String, num: String, onResult: (String?) -> Unit) =
        account(onResult) { needInternet(); authRepository.joinSchool(code, name, grade, classNum, num) }

    fun createSchool(schoolName: String, neis: NeisSchool?, name: String, onResult: (String?) -> Unit) =
        account(onResult) { needInternet(); authRepository.createSchool(schoolName, neis, name) }

    fun setMemberRole(user: UserEntity, role: String) =
        account({ showToast(it ?: "👥 ${user.displayName}님의 역할을 바꿨습니다.") }) { needInternet(); authRepository.setMemberRole(user.schoolId, user.uid, role) }

    fun setMemberClass(user: UserEntity, grade: String, classNum: String, num: String, onResult: (String?) -> Unit) = account({
        if (it == null) showToast("👥 ${user.displayName}님의 학년과 반을 바꿨습니다.")
        onResult(it)
    }) { needInternet(); authRepository.setMemberClass(user.uid, grade, classNum, num) }

    fun changeInviteCode() {
        val school = currentSchool ?: return
        account({ showToast(it ?: "🔑 새 초대 코드를 만들었습니다.") }) { needInternet(); authRepository.changeInviteCode(school.schoolId) }
    }

    fun removeMember(user: UserEntity, newCode: Boolean) {
        account({ showToast(it ?: if (newCode) "👥 ${user.displayName}님을 내보내고 초대 코드를 새로 만들었습니다." else "👥 ${user.displayName}님을 학교에서 내보냈습니다.") }) { needInternet(); authRepository.removeMember(user.schoolId, user.uid, newCode) }
    }

    fun logout() {
        Push.sync(getApplication(), null)
        authRepository.signOut()
        Unsent.sent()
        isAuthModalVisible = false
        showToast("로그아웃되었습니다.")
    }

    fun withdrawUser(password: String, onResult: (String?) -> Unit) = account({
        if (it == null) showToast("회원 탈퇴가 완료되었습니다. 이용해 주셔서 감사합니다.")
        if (it == null) Push.sync(getApplication(), null)
        onResult(it)
    }) { needInternet(); authRepository.deleteAccount(currentUser?.schoolId.orEmpty(), password) }

    fun updateCurrentUserInfo(
        newDisplayName: String, inviteCode: String,
        newGrade: String, newClassNum: String, newNum: String, onResult: (String?) -> Unit
    ) = account({
        if (it == null) showToast("✅ 회원 정보가 수정되었습니다.")
        onResult(it)
    }) {
        needInternet()
        val code = inviteCode.trim().uppercase()
        if (code.isNotEmpty()) {
            authRepository.keepTeacher()
            authRepository.joinSchool(code, newDisplayName, newGrade, newClassNum, newNum)
        }
        authRepository.updateProfile(newDisplayName, newGrade, newClassNum, newNum)
    }

    /** 화면 잠금을 역할에 맞춥니다. 서버 규칙(database.rules.json)도 같은 기준으로 막습니다. */
    private fun applyRoleAccess() {
        rentAdminUnlocked = isLeaderUp()
        lostAdminUnlocked = isLeaderUp()
        uniformUnlocked = isLeaderUp()
        attendUnlocked = isLeaderUp()
        fundUnlocked = isStaffUp()
        meritUnlocked = isTeacher()
    }

    // -------------------------------------------------------------
    // RENTAL OPERATIONS
    // -------------------------------------------------------------
    fun addRental(grade: String, classNum: String, num: String, name: String, item: String, rentDate: String, returnDate: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val newRental = RentalEntity(id, schoolId, grade, classNum, num, name, item, rentDate, returnDate, "대여중")
            saveRental("📦 $name 학생 대여 등록 완료.", "❌ 남은 물품이 없거나 대여할 권한이 없어요.") { repository.rent(newRental) }
        }
    }

    fun returnRental(rental: RentalEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            val stockExists = itemStocks.value.any { it.itemName == rental.item }
            saveRental("🔄 ${rental.name} 학생 반납 완료.", "❌ 이미 반납했거나 반납할 권한이 없어요.") { repository.returnRental(rental, stockExists) }
        }
    }

    /** 재고는 서버가 확인하므로 답을 받은 뒤에 알립니다. */
    private suspend fun saveRental(done: String, refused: String, work: suspend () -> Unit) = saveOnline("대여 기록", done, refused, work)

    private suspend fun saveOnline(what: String, done: String, refused: String, work: suspend () -> Unit) {
        if (!isFirebaseConnected) { showToast("⚠️ ${what}은 인터넷에 연결된 뒤 바꿀 수 있어요."); return }
        try {
            showToast(if (withTimeoutOrNull(10_000) { work(); true } == true) done else "⏳ 연결이 느려요. ${what}이 저장됐는지 확인해 주세요.")
        } catch (e: com.google.firebase.database.DatabaseException) {
            Log.w("MainViewModel", "$what 저장 실패", e)
            showToast(refused)
        } catch (e: UserMessageException) {
            showToast("⏳ ${e.message}")
        }
    }

    private fun rentedCount(itemName: String) = rentals.value.count { it.item == itemName && it.status == "대여중" }

    /** 새 물품을 넣습니다. 이미 있는 물품의 수량은 updateStockQty 로만 바꿉니다. 저장이 끝나면 [onSaved] 를 부릅니다. */
    fun addStockItem(name: String, totalQty: Int, onSaved: () -> Unit) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        if (name.any { it in ".#$[]/" }) {
            showToast("⚠️ 물품 이름에 . # $ [ ] / 는 쓸 수 없습니다.")
            return
        }
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            if (itemStocks.value.any { it.itemName == name }) { showToast("⚠️ '$name'은(는) 이미 있어요. 수량은 재고 현황에서 바꿔 주세요."); return@launch }
            saveOnline("물품", "🎒 '$name' ${totalQty}개를 추가했어요.", "❌ 이미 있는 물품이거나 추가할 권한이 없어요.") { repository.addItemStock(ItemStockEntity("$schoolId-$name", schoolId, name, totalQty)); onSaved() }
        }
    }

    fun deleteStockItem(itemName: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            if (rentedCount(itemName) > 0) { showToast("⚠️ 빌려준 물품이 있어요. 모두 반납받은 뒤 삭제해 주세요."); return@launch }
            val stock = ItemStockEntity("$schoolId-$itemName", schoolId, itemName, 0)
            repository.deleteItemStock(stock)
            showToast("🗑 '$itemName' 물품이 삭제되었습니다.")
        }
    }

    fun clearRentals() {
        if (!allow(isStaffUp(), "학생회")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            saveRental("⚠️ 모든 대여 기록이 삭제되었습니다.", "❌ 방금 바뀐 대여 기록이 있어요. 다시 해 주세요.") { repository.clearRentals(schoolId, rentals.value.map { it.id }, itemStocks.value) }
        }
    }

    fun updateStockQty(itemName: String, newQty: Int) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            if (newQty < rentedCount(itemName)) { showToast("⚠️ 지금 ${rentedCount(itemName)}개를 빌려줬어요. 그보다 적게 줄일 수 없어요."); return@launch }
            val stock = ItemStockEntity("$schoolId-$itemName", schoolId, itemName, newQty)
            repository.insertItemStock(stock)
            showToast("⚙️ $itemName 총 보유수량이 ${newQty}개로 변경되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // SUGGESTION OPERATIONS
    // -------------------------------------------------------------
    fun addSuggestion(type: String, content: String) {
        val me = currentUser ?: return
        val schoolId = me.schoolId
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val suggest = SuggestionEntity(id, schoolId, type, "익명", content.take(3000), "접수대기", "")
            repository.addSuggestion(suggest, me.uid)
            showToast("💡 건의사항이 정상 접수되었습니다.")
        }
    }

    fun updateSuggestionStatus(suggest: SuggestionEntity, newStatus: String) {
        if (!allow(isTeacher(), "교사")) return
        viewModelScope.launch {
            val updated = suggest.copy(status = newStatus)
            repository.answerSuggestion(updated)
            showToast("⚙️ 처리 상태가 [$newStatus](으)로 변경되었습니다.")
        }
    }

    fun addSuggestionComment(suggest: SuggestionEntity, comment: String) {
        if (!allow(isTeacher(), "교사")) return
        viewModelScope.launch {
            val updated = suggest.copy(comment = comment)
            repository.answerSuggestion(updated)
            showToast("💬 댓글이 성공적으로 추가되었습니다.")
        }
    }

    fun deleteSuggestion(suggest: SuggestionEntity) {
        if (!allow(isTeacher(), "교사")) return
        viewModelScope.launch {
            repository.deleteSuggestion(suggest)
            showToast("🗑️ 건의 사항이 삭제되었습니다.")
        }
    }

    fun clearSuggestions() {
        if (!allow(isTeacher(), "교사")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearSuggestions(schoolId, suggestions.value.map { it.id })
            showToast("⚠️ 건의사항이 전체 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // UNIFORM CHECK OPERATIONS
    // -------------------------------------------------------------
    fun getRosterForClass(grade: String, classNum: String): List<RosterNameEntity> {
        val all = rosterNames.value
        val schoolId = currentUser?.schoolId ?: return emptyList()
        val filtered = all.filter { it.grade == grade && it.classNum == classNum }
        // Create empty list if doesn't exist
        val existingMap = filtered.associateBy { it.num }
        val finalRoster = mutableListOf<RosterNameEntity>()
        for (i in 1..maxOf(24, existingMap.keys.maxOrNull() ?: 0)) {
            val item = existingMap[i] ?: RosterNameEntity("$schoolId-$grade-$classNum-$i", schoolId, grade, classNum, i, "")
            finalRoster.add(item)
        }
        return finalRoster
    }

    fun saveRosterName(grade: String, classNum: String, num: Int, name: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val roster = RosterNameEntity("$schoolId-$grade-$classNum-$num", schoolId, grade, classNum, num, name)
            repository.insertRosterNames(listOf(roster))
            showToast("✅ $grade $classNum ${num}번 이름을 저장했어요.")
        }
    }

    fun removeRosterName(student: RosterNameEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.removeRosterName(student)
            showToast("🗑 ${student.num}번 ${student.name} 학생을 명단에서 뺐어요.")
        }
    }

    val rosterBackups: StateFlow<Map<String, List<String>>> get() = firestoreSyncManager.rosterBackups

    val rosterLoaded: StateFlow<Boolean> get() = firestoreSyncManager.rosterLoaded

    private fun currentNames(grade: String, classNum: String): List<String> =
        getRosterForClass(grade, classNum).map { it.name.trim() }.dropLastWhile { it.isEmpty() }

    /** 저장 전에 보여줄 바뀌는 내용. 바꿀 것이 없으면 null. 웹의 rosterDiff(pages.js)와 같은 문구를 씁니다. */
    fun rosterDiff(grade: String, classNum: String, names: List<String>): String? {
        val before = currentNames(grade, classNum)
        val next = names.dropLastWhile { it.isEmpty() }
        if (!rosterLoaded.value || next.isEmpty() || before == next) return null
        fun minus(a: List<String>, b: List<String>): List<String> { val left = b.toMutableList(); return a.filter { !left.remove(it) && it.isNotEmpty() } }
        fun line(title: String, list: List<String>) = "$title ${list.size}명" +
            (if (list.isEmpty()) "" else ": " + list.take(10).joinToString(", ")) + (if (list.size > 10) " 외 ${list.size - 10}명" else "")
        val added = minus(next, before)
        val moved = next.filterIndexed { i, n -> n.isNotEmpty() && n != before.getOrNull(i) && n !in added }
        return listOf(line("추가", added), line("빠짐", minus(before, next)), line("번호 바뀜", moved),
            "전체 ${before.count { it.isNotEmpty() }}명 → ${next.count { it.isNotEmpty() }}명").joinToString("\n")
    }

    fun replaceRoster(grade: String, classNum: String, names: List<String>) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val oldIds = rosterNames.value.filter { it.grade == grade && it.classNum == classNum }.map { it.id }
            saveOnline("명단", "📥 $grade $classNum 명단을 바꿨어요.", "❌ 명단을 바꿀 권한이 없어요.") {
                repository.replaceRoster(schoolId, grade, classNum, oldIds, currentNames(grade, classNum), names.dropLastWhile { it.isEmpty() })
            }
        }
    }

    fun setUniformStatus(grade: String, classNum: String, num: String, name: String, status: String, date: String = todayDateString) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        if (name.isBlank()) { showToast("⚠️ 이름을 먼저 적어 주세요."); return }
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val all = uniformChecks.value
            val existing = all.find { it.grade == grade && it.classNum == classNum && it.num == num && it.date == date }
            val id = existing?.id ?: checkId(date, grade, classNum, num)
            val newCheck = UniformCheckEntity(id, schoolId, grade, classNum, num, name, status, date)
            repository.insertUniformChecks(listOf(newCheck))
        }
    }

    /**
     * 한 반을 한꺼번에 점검합니다. 폰에 남은 옛 자료를 믿으면 다른 사람이 적은 지각과 결석을 덮어쓰므로, 서버에 있는 기록을 먼저 확인합니다.
     * [onlyMissing] 이면 이미 점검한 학생은 그대로 둡니다. [save] 는 점검할 학생과 기록 id 를 받습니다.
     */
    private fun markAll(path: String, grade: String, classNum: String, date: String, onlyMissing: Boolean, done: String, save: suspend (String, List<Pair<RosterNameEntity, Long>>) -> Unit) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            try {
                needInternet()
                // 방금 다시 연결됐으면, 서버가 답할 때까지 기다려야 새 기록이 들어와 있습니다.
                val now = withTimeoutOrNull(10_000) { authRepository.awaitSent(); repository.checksNow(path, schoolId, "$grade-$classNum", date) }
                    ?: throw UserMessageException("연결이 느려서 점검하지 못했어요. 잠시 뒤 다시 해 주세요.")
                val named = getRosterForClass(grade, classNum).filter { it.name.isNotBlank() }
                val list = named.filter { !onlyMissing || "${it.num}" !in now }.map { it to (now["${it.num}"] ?: checkId(date, grade, classNum, "${it.num}")) }
                if (list.isEmpty()) { showToast(nobody(named.isEmpty())); return@launch }
                save(schoolId, list)
                showToast(done)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { Log.w("MainViewModel", "한꺼번에 점검하지 못함", e); showToast("⚠️ ${AuthRepository.message(e)}") }
        }
    }

    private fun nobody(noRoster: Boolean) = if (noRoster) "⚠️ 이 반의 명단이 없어요. 이름을 먼저 등록해 주세요." else "✅ 남은 학생이 없어요. 모두 점검했어요."

    fun bulkSetUniformStatus(grade: String, classNum: String, status: String, date: String, onlyMissing: Boolean = false) =
        markAll("uniform_checks", grade, classNum, date, onlyMissing, "✅ 일괄 $status 상태로 점검 완료!") { schoolId, list ->
            repository.insertUniformChecks(list.map { (s, id) -> UniformCheckEntity(id, schoolId, grade, classNum, "${s.num}", s.name, status, date) })
        }

    fun deleteUniformCheck(id: Long) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.deleteUniformCheck(effectiveSchoolId, id)
            showToast("🗑 점검 기록이 삭제되었습니다.")
        }
    }

    fun clearUniformData() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearUniformChecks(schoolId, uniformChecks.value.map { it.id })
            showToast("⚠️ 교복 점검 기록이 삭제되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // ATTENDANCE OPERATIONS
    // -------------------------------------------------------------
    fun setAttendanceStatus(grade: String, classNum: String, num: String, name: String, status: String, date: String = todayDateString) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        if (name.isBlank()) { showToast("⚠️ 이름을 먼저 적어 주세요."); return }
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val all = attendances.value
            val existing = all.find { it.grade == grade && it.classNum == classNum && it.num == num && it.date == date }
            val id = existing?.id ?: checkId(date, grade, classNum, num)
            val check = AttendanceEntity(id, schoolId, grade, classNum, num, name, status, date)
            repository.insertAttendances(listOf(check))
        }
    }

    fun bulkSetAttendanceStatus(grade: String, classNum: String, status: String, date: String, onlyMissing: Boolean = false) =
        markAll("attendances", grade, classNum, date, onlyMissing, "✅ 일괄 $status(으)로 출결 등록!") { schoolId, list ->
            repository.insertAttendances(list.map { (s, id) -> AttendanceEntity(id, schoolId, grade, classNum, "${s.num}", s.name, status, date) })
        }

    fun deleteAttendance(id: Long) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.deleteAttendance(effectiveSchoolId, id)
            showToast("출결 기록이 삭제되었습니다.")
        }
    }

    fun clearAttendData() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearAttendances(schoolId, attendances.value.map { it.id })
            showToast("⚠️ 출결 데이터가 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // MERIT OPERATIONS
    // -------------------------------------------------------------
    fun addMeritLog(grade: String, classNum: String, num: String, name: String, score: Int, reason: String) {
        if (!allow(isTeacher(), "교사")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val log = MeritLogEntity(id, schoolId, grade, classNum, num.trim().toIntOrNull()?.toString() ?: num.trim(), name.trim(), score, reason, todayDateString)
            repository.insertMeritLog(log)
            showToast("⭐ $name 학생에게 $score 점이 등록되었습니다.")
        }
    }

    fun editMeritLog(log: MeritLogEntity) {
        if (!allow(isTeacher(), "교사")) return
        val me = currentUser ?: return
        viewModelScope.launch {
            repository.editMeritLog(log.copy(editedBy = me.displayName, editedAt = System.currentTimeMillis()), me.uid)
            showToast("✏️ 상벌점 기록을 고쳤어요.")
        }
    }

    fun deleteMeritLog(log: MeritLogEntity) {
        if (!allow(isTeacher(), "교사")) return
        viewModelScope.launch {
            repository.deleteMeritLog(log)
            showToast("상벌점 로그가 삭제되었습니다.")
        }
    }

    fun clearMeritData() {
        if (!allow(isTeacher(), "교사")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearMeritLogs(schoolId, meritLogs.value.map { it.id })
            showToast("⚠️ 상벌점 데이터가 전체 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // CLEANING OPERATIONS
    // -------------------------------------------------------------
    fun addCleanZone(zone: String, assignee: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val newZone = CleanZoneEntity(id, schoolId, zone, assignee, "")
            repository.insertCleanZone(newZone)
            showToast("🧹 청소 구역 [$zone] 추가되었습니다.")
        }
    }

    fun toggleCleanZoneStatus(zone: CleanZoneEntity) {
        viewModelScope.launch {
            val newDoneDate = if (zone.doneDate == todayDateString) "" else todayDateString
            repository.setCleanZonesDone(listOf(zone), newDoneDate)
            showToast(if (newDoneDate.isNotEmpty()) "✅ 청소 완료 체크!" else "🔄 완료 취소")
        }
    }

    fun updateCleanAssignee(zone: CleanZoneEntity, assignee: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.setCleanAssignee(zone, assignee.trim())
            showToast("🧹 ${zone.zone} 담당을 고쳤어요.")
        }
    }

    fun deleteCleanZone(zone: CleanZoneEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.deleteCleanZone(zone)
            showToast("청소 구역이 삭제되었습니다.")
        }
    }

    fun resetCleanZonesToday() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.setCleanZonesDone(cleanZones.value.filter { it.schoolId == schoolId }, "")
            showToast("🔄 오늘 구역별 완료 상태가 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // FUND OPERATIONS
    // -------------------------------------------------------------
    fun addFund(type: String, title: String, amount: Int, memo: String) {
        if (!allow(isStaffUp(), "학생회")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val fund = FundEntity(id, schoolId, type, title, amount, memo, todayDateString)
            repository.insertFund(fund)
            showToast("💰 [$type] ${title} 등록 완료.")
        }
    }

    fun editFund(fund: FundEntity) {
        if (!allow(isStaffUp(), "학생회")) return
        val me = currentUser ?: return
        viewModelScope.launch {
            repository.editFund(fund.copy(editedBy = me.displayName, editedAt = System.currentTimeMillis()), me.uid)
            showToast("✏️ 학급비 내역을 고쳤어요.")
        }
    }

    fun deleteFund(fund: FundEntity) {
        if (!allow(isStaffUp(), "학생회")) return
        viewModelScope.launch {
            repository.deleteFund(fund)
            showToast("학급비 내역이 삭제되었습니다.")
        }
    }

    fun clearFundData() {
        if (!allow(isStaffUp(), "학생회")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearFunds(schoolId, funds.value.map { it.id })
            showToast("⚠️ 학급비 데이터가 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // VOTE OPERATIONS
    // -------------------------------------------------------------
    fun addVote(question: String, grade: String, classNum: String, options: List<String>) {
        if (!allow(isStaffUp() || (isLeaderUp() && isMyClass(grade, classNum)), if (isLeaderUp()) "학생회" else "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val optionsSerialized = options.joinToString("\n") { "${it.replace("::", ":").replace("\n", " ")}::0" }
            val newVote = VoteEntity(id, schoolId, question, grade, classNum, "open", todayDateString, optionsSerialized, "")
            repository.addVote(newVote)
            showToast("🗳️ 새 투표가 생성되었습니다.")
        }
    }

    fun castVote(vote: VoteEntity, optionIndex: Int) {
        val me = currentUser ?: return
        if (!canVote(vote)) { showToast("🔒 ${vote.grade}학년 ${vote.classNum}반만 참여하는 투표예요."); return }
        if (hasVoted(vote)) {
            showToast("❌ 이미 참여하신 투표입니다.")
            return
        }
        repository.castVote(vote, optionIndex, me.uid)
        showToast("🗳️ 투표했습니다.")
    }

    fun myGrade(): String = currentUser?.grade.orEmpty().ifBlank { "1" }
    fun myClass(): String = currentUser?.classNum.orEmpty().ifBlank { "1" }

    fun myClassKey(): String = "${myGrade()}학년-${myClass()}반"

    /** 학년이 비어 있으면 학교 전체 투표입니다. */
    fun canVote(vote: VoteEntity): Boolean = vote.grade.isEmpty() || isMyClass(vote.grade, vote.classNum)
    fun isMyClass(grade: String, classNum: String): Boolean = grade == currentUser?.grade && classNum == currentUser?.classNum
    /** 반장은 자기 반 투표만 만들고, 마감하고, 지웁니다. */
    fun canManageVote(vote: VoteEntity): Boolean = isStaffUp() || (isLeaderUp() && isMyClass(vote.grade, vote.classNum))

    fun hasVoted(vote: VoteEntity): Boolean = vote.votersData.split(",").contains(currentUser?.uid)

    fun closeVote(vote: VoteEntity) {
        if (!allow(canManageVote(vote), "학생회")) return
        viewModelScope.launch {
            repository.closeVote(vote)
            showToast("🔒 투표가 마감되었습니다.")
        }
    }

    fun deleteVote(vote: VoteEntity) {
        if (!allow(canManageVote(vote), "학생회")) return
        viewModelScope.launch {
            repository.deleteVote(vote)
            showToast("🗑 투표를 삭제했어요.")
        }
    }

    fun parseVoteOptions(serialized: String): List<Pair<String, Int>> {
        if (serialized.isEmpty()) return emptyList()
        return serialized.split("\n").mapNotNull {
            val parts = it.split("::")
            if (parts.size >= 2) {
                parts[0] to (parts[1].toIntOrNull() ?: 0)
            } else null
        }
    }

    // -------------------------------------------------------------
    // SEAT OPERATIONS
    // -------------------------------------------------------------
    fun seatClass(): Pair<String, String> = seatPick?.takeIf { isStaffUp() } ?: (myGrade() to myClass())
    fun pickSeatClass(grade: String, classNum: String) { seatPick = grade to classNum; seatDraft = null }
    private fun seatKey() = seatClass().let { (g, c) -> "${g}학년-${c}반" }

    val savedSeats: StateFlow<SeatPlan?> = snapshotFlow { effectiveSchoolId to seatKey() }.flatMapLatest { (school, key) ->
        if (school.isEmpty()) flowOf(null) else flow<SeatPlan?> {
            emit(null)
            emitAll(repository.seatsFlow(school, key).catch { Log.w("MainViewModel", "자리 배치를 읽지 못함", it); emit(null) })
        }
    }.stateIn(viewModelScope, whileViewed, null)

    fun shuffleSeats(text: String, cols: Int) {
        val names = text.split(Regex("[,\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) { showToast("⚠️ 학생 이름을 먼저 입력해 주세요."); return }
        seatDraft = SeatPlan(names.shuffled(java.security.SecureRandom()), cols)
    }

    fun saveSeats() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val draft = seatDraft ?: return
        val school = effectiveSchoolId; val key = seatKey()
        viewModelScope.launch {
            saveOnline("자리 목록", "🪑 자리 배치를 저장했어요.", "❌ 자리 배치를 저장할 권한이 없어요.") { repository.saveSeats(school, key, draft); if (seatDraft === draft) seatDraft = null }
        }
    }

    fun clearSeats() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val school = effectiveSchoolId; val key = seatKey()
        viewModelScope.launch {
            saveOnline("자리 목록", "자리 배치를 지웠어요.", "❌ 자리 배치를 지울 권한이 없어요.") { repository.saveSeats(school, key, null) }
        }
    }

    // -------------------------------------------------------------
    // MY RECORDS
    // -------------------------------------------------------------
    /** 아직 받지 못했으면 null 입니다. */
    val myRecords: StateFlow<MyRecords?> = snapshotFlow { effectiveSchoolId to currentUser?.uid }.flatMapLatest { (school, uid) ->
        if (school.isEmpty() || uid == null) flowOf(null) else flow<MyRecords?> {
            emit(null)
            emitAll(repository.myRecordsFlow(school, uid).catch { Log.w("MainViewModel", "내 기록을 읽지 못함", it); emit(MyRecords("", emptyList(), emptyList())) })
        }
    }.stateIn(viewModelScope, whileViewed, null)

    /** 교사가 회원에게 열어 준 기록. 아직 받지 못했으면 null 입니다. */
    val recordAccess: StateFlow<Map<String, String>?> = snapshotFlow { if (isTeacher()) effectiveSchoolId else "" }.flatMapLatest { school ->
        if (school.isEmpty()) flowOf(null) else flow<Map<String, String>?> {
            emit(null)
            emitAll(repository.recordAccessFlow(school).catch { Log.w("MainViewModel", "기록 권한을 읽지 못함", it); emit(null) })
        }
    }.stateIn(viewModelScope, whileViewed, null)

    fun setRecordAccess(changes: Map<String, String?>, done: String, onSaved: () -> Unit = {}) {
        if (!allow(isTeacher(), "교사")) return
        val school = effectiveSchoolId
        viewModelScope.launch { saveOnline("기록 보기", done, "❌ 기록 보기를 바꿀 권한이 없어요.") { repository.setRecordAccess(school, changes); onSaved() } }
    }

    /** 글이 저장된 뒤 다른 사람의 휴대폰에 알립니다. 실패해도 글은 그대로입니다. */
    private fun announce(kind: String, key: String, id: Long) {
        viewModelScope.launch { if (!Push.announce(kind, key, id)) showToast("🔕 글은 올라갔지만 휴대폰 알림은 보내지 못했어요.") }
    }

    // -------------------------------------------------------------
    // SCHEDULES
    // -------------------------------------------------------------
    fun scheduleClass(): Pair<String, String> = schedulePick?.takeIf { isStaffUp() } ?: (myGrade() to myClass())
    fun scheduleHomeGrade(): String = myGrade()
    fun pickScheduleClass(grade: String, classNum: String) { schedulePick = grade to classNum }
    fun scheduleKey() = scheduleClass().let { (g, c) -> "${g}학년-${c}반" }

    private fun schedulesOf(key: () -> String): StateFlow<List<Schedule>?> = snapshotFlow { Triple(effectiveSchoolId, currentUser?.uid, key()) }.flatMapLatest { (school, _, k) ->
        if (school.isEmpty()) flowOf(null) else flow<List<Schedule>?> {
            emit(null)
            emitAll(repository.schedulesFlow(school, k).catch { Log.w("MainViewModel", "일정을 읽지 못함", it); emit(emptyList()) })
        }
    }.stateIn(viewModelScope, whileViewed, null)
    /** 고른 반의 일정. 아직 받지 못했으면 null 입니다. */
    val schedules: StateFlow<List<Schedule>?> = schedulesOf { scheduleKey() }
    /** 홈에 보이는 내 반의 일정 */
    val mySchedules: StateFlow<List<Schedule>?> = schedulesOf { myClassKey() }

    /** 오늘 받은 학사일정. 다른 화면에 다녀와도 다시 받지 않습니다. */
    private var savedPlans: Pair<Triple<String, String, String>, List<TermPlan>>? = null
    /** 우리 학교의 학사일정. 받지 못했으면 null 이고 1분 뒤 다시 받습니다. 교육청과 연결되지 않은 학교는 비어 있습니다. */
    val termPlans: StateFlow<List<TermPlan>?> = snapshotFlow { Triple(schoolInfo?.neisOffice.orEmpty(), schoolInfo?.neisCode.orEmpty(), todayDateString) }.flatMapLatest { key ->
        val (office, code, _) = key
        val saved = savedPlans?.takeIf { it.first == key }?.second
        if (code.isEmpty()) flowOf(emptyList()) else if (saved != null) flowOf(saved) else flow<List<TermPlan>?> {
            emit(emptyList())
            while (true) {
                val plans = try { Neis.plans(office, code) } catch (e: java.io.IOException) { Log.w("MainViewModel", "학사일정을 받지 못함", e); null } catch (e: org.json.JSONException) { Log.w("MainViewModel", "학사일정을 읽지 못함", e); null }
                if (plans != null) savedPlans = key to plans
                emit(plans)
                if (plans != null) break
                delay(60_000)
            }
        }
    }.stateIn(viewModelScope, whileViewed, emptyList())

    fun canEditSchedule(s: Schedule): Boolean = isStaffUp() || (isLeaderUp() && s.key != Schedule.WHOLE_SCHOOL)

    /** 저장이 끝나야 [onSaved] 를 부릅니다. 실패하면 쓰던 글이 창에 남습니다. */
    fun saveSchedule(schedule: Schedule, isNew: Boolean, onSaved: () -> Unit) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val school = effectiveSchoolId
        viewModelScope.launch {
            saveOnline("일정", if (isNew) "🗓️ 일정을 올렸어요." else "🗓️ 일정을 고쳤어요.", "❌ 일정을 저장할 권한이 없어요.") { repository.saveSchedule(school, schedule); onSaved(); if (isNew) announce("schedule", schedule.key, schedule.id) }
        }
    }

    fun deleteSchedule(schedule: Schedule) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val school = effectiveSchoolId
        viewModelScope.launch {
            saveOnline("일정", "🗑 일정을 삭제했어요.", "❌ 일정을 삭제할 권한이 없어요.") { repository.deleteSchedule(school, schedule) }
        }
    }

    // -------------------------------------------------------------
    // NOTICES
    // -------------------------------------------------------------
    /** 아직 받지 못했으면 null 입니다. */
    val notices: StateFlow<List<Notice>?> = snapshotFlow { effectiveSchoolId to currentUser?.uid }.flatMapLatest { (school, _) ->
        if (school.isEmpty()) flowOf(null) else flow<List<Notice>?> {
            emit(null)
            emitAll(repository.noticesFlow(school).catch { Log.w("MainViewModel", "공지를 읽지 못함", it); emit(emptyList()) })
        }
    }.stateIn(viewModelScope, whileViewed, null)

    /** 저장이 끝나야 [onSaved] 를 부릅니다. 실패하면 쓰던 글이 창에 남습니다. */
    fun saveNotice(notice: Notice, isNew: Boolean, onSaved: () -> Unit) {
        if (!allow(isTeacher(), "교사")) return
        val school = effectiveSchoolId
        viewModelScope.launch {
            saveOnline("공지", if (isNew) "📢 공지를 올렸어요." else "📢 공지를 고쳤어요.", "❌ 공지를 저장할 권한이 없어요.") { repository.saveNotice(school, notice); onSaved(); if (isNew) announce("notice", "all", notice.id) }
        }
    }

    fun deleteNotice(notice: Notice) {
        if (!allow(isTeacher(), "교사")) return
        val school = effectiveSchoolId
        viewModelScope.launch {
            saveOnline("공지", "🗑 공지를 삭제했어요.", "❌ 공지를 삭제할 권한이 없어요.") { repository.deleteNotice(school, notice.id) }
        }
    }

    // -------------------------------------------------------------
    // LOST & FOUND OPERATIONS
    // -------------------------------------------------------------
    fun addLostItem(name: String, location: String, date: String, photo: LostPhotoData?) {
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val item = LostItemEntity(id, schoolId, name, location, date, "보관중", "", photo?.small.orEmpty(), "", "", photo != null)
            repository.addLostItem(item, photo?.full.orEmpty())
            showToast("🔍 분실물이 분실물 센터에 등록되었습니다.")
        }
    }

    fun claimLostItem(item: LostItemEntity, claimant: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            val updated = item.copy(status = "찾아감", claimant = claimant)
            repository.claimLostItem(updated)
            showToast("✅ [찾아감] 처리 완료.")
        }
    }

    suspend fun lostPhoto(item: LostItemEntity): String? = try {
        withTimeoutOrNull(10_000) { repository.lostPhoto(item) }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w("MainViewModel", "사진 불러오기 실패", e); null }

    fun deleteLostItem(item: LostItemEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.deleteLostItem(item)
            showToast("🗑 분실물 기록을 삭제했어요.")
        }
    }

    fun clearLostData() {
        if (!allow(isStaffUp(), "학생회")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearLostItems(schoolId, lostItems.value.map { it.id })
            showToast("⚠️ 모든 분실물 기록이 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // SCHOOL MAP SEARCH NAME CLEANER
    // -------------------------------------------------------------
    fun cleanSchoolNameForMap(rawName: String): String {
        if (rawName.isBlank()) return "학교"
        var cleaned = rawName
            .replace(Regex("\\{[^}]*\\}"), "")
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("\\([^)]*\\)"), "")
            .trim()
        cleaned = cleaned.replace(Regex(".*?교육청\\s*"), "").trim()
        if (cleaned.isBlank()) {
            cleaned = rawName.replace(Regex("[{}\\[\\]()]"), "").split("/").lastOrNull()?.trim() ?: rawName
        }
        return cleaned
    }

    // -------------------------------------------------------------
    // SCHOOL MEAL / LUNCH CHECK METHODS WITH DATE PICKER
    // -------------------------------------------------------------
    var schoolMealMenu by mutableStateOf<List<Meal>>(emptyList())
    var isMealLoading by mutableStateOf(false)
    var schoolMealInfoMessage by mutableStateOf("")

    fun setMealDateAndFetch(daysOffset: Int = 0, specificYmd: String? = null) {
        val sdfYmd = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
        val sdfDisp = SimpleDateFormat("yyyy년 MM월 dd일 (E)", Locale.KOREAN)
        val cal = Calendar.getInstance()

        if (!specificYmd.isNullOrEmpty()) {
            try {
                val parsed = sdfYmd.parse(specificYmd)
                if (parsed != null) cal.time = parsed
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            try {
                val current = sdfYmd.parse(selectedMealDateYmd)
                if (current != null) cal.time = current
            } catch (e: Exception) {
                e.printStackTrace()
            }
            cal.add(Calendar.DAY_OF_YEAR, daysOffset)
        }

        selectedMealDateYmd = sdfYmd.format(cal.time)
        selectedMealDateFormatted = sdfDisp.format(cal.time)
        fetchSchoolMeal(selectedMealDateYmd)
    }

    private var mealRound = 0

    fun fetchSchoolMeal(dateYmd: String = selectedMealDateYmd) {
        val round = ++mealRound // 늦게 온 다른 날이나 다른 학교의 급식이 보이지 않게 합니다.
        schoolMealMenu = emptyList()
        isMealLoading = false
        val info = schoolInfo ?: return
        if (info.neisCode.isEmpty()) {
            schoolMealMenu = emptyList()
            schoolMealInfoMessage = "🏫 교육청 정보와 연결되지 않은 학교라 급식을 볼 수 없습니다."
            return
        }
        viewModelScope.launch {
            isMealLoading = true
            try {
                val url = "https://open.neis.go.kr/hub/mealServiceDietInfo?KEY=$activeSchoolApiKey&Type=json&pIndex=1&pSize=5&ATPT_OFCDC_SC_CODE=${info.neisOffice}&SD_SCHUL_CODE=${info.neisCode}&MLSV_YMD=$dateYmd"
                val response = fetchFromNeis(url)
                if (round != mealRound || schoolInfo?.neisCode != info.neisCode) return@launch
                val json = JSONObject(response)
                if (json.has("mealServiceDietInfo")) {
                    val array = json.getJSONArray("mealServiceDietInfo").getJSONObject(1).getJSONArray("row")
                    schoolMealMenu = (0 until array.length()).map { array.getJSONObject(it) }
                        .map { Meal(it.optString("MMEAL_SC_NM", "중식"), readDishes(it.optString("DDISH_NM"))) }
                    schoolMealInfoMessage = "✅ 교육청 NEIS 실시간 급식 정보를 불러왔습니다."
                } else {
                    if (json.optJSONObject("RESULT")?.optString("CODE") != "INFO-200") error("NEIS 오류")
                    schoolMealMenu = emptyList()
                    schoolMealInfoMessage = "🏫 급식 정보가 없거나 휴업일입니다."
                }
            } catch (e: Exception) {
                if (round != mealRound) return@launch
                schoolMealMenu = emptyList()
                schoolMealInfoMessage = "⚠️ 급식 정보를 불러오지 못했습니다. 잠시 뒤 다시 해 주세요."
            } finally {
                if (round == mealRound) isMealLoading = false
            }
        }
    }


    // -------------------------------------------------------------
    // TIMETABLE METHODS
    // -------------------------------------------------------------
    /** 시간표에서 고른 반(고른 사람 uid, 학년, 반). 고르지 않았으면 내 반을 봅니다. */
    private var timetablePick by mutableStateOf<Triple<String, String, String>?>(null)
    fun timetableClass(): Pair<String, String> = timetablePick?.takeIf { it.first == currentUser?.uid }?.let { it.second to it.third }
        ?: (myGrade() to myClass())
    /** 반장은 자기 반 시간표만 고칩니다. */
    fun canEditTimetable(): Boolean = isStaffUp() || (isLeaderUp() && timetableClass().let { isMyClass(it.first, it.second) })
    fun pickTimetableClass(grade: String, classNum: String) { timetablePick = Triple(currentUser?.uid ?: return, grade, classNum) }

    val timetableList: StateFlow<List<TimetableEntity>> = snapshotFlow {
        val (grade, classNum) = timetableClass()
        Triple(currentSchool?.schoolId ?: "", grade, classNum)
    }.flatMapLatest { (schId, gr, cl) ->
        if (schId.isNotEmpty()) {
            repository.getTimetableFlow(schId, gr, cl)
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, whileViewed, emptyList())

    fun saveTimetableEntry(dayOfWeek: String, period: Int, subject: String, teacherName: String = "", classroom: String = "") {
        if (!allow(canEditTimetable(), "학생회")) return
        val user = currentUser ?: return
        val (grade, classNum) = timetableClass()
        viewModelScope.launch {
            val id = "${user.schoolId}-${grade}-${classNum}-$dayOfWeek-$period"
            val entry = TimetableEntity(
                id = id,
                schoolId = user.schoolId,
                grade = grade,
                classNum = classNum,
                dayOfWeek = dayOfWeek,
                period = period,
                subject = subject.trim(),
                teacherName = teacherName.trim(),
                classroom = classroom.trim()
            )
            if (entry.subject.isEmpty()) {
                repository.deleteTimetable(entry)
                showToast("📅 ${dayOfWeek}요일 ${period}교시를 비웠어요.")
                return@launch
            }
            repository.insertTimetables(listOf(entry))
            showToast("📅 ${dayOfWeek}요일 ${period}교시 [$subject] 시간표가 저장되었습니다.")
        }
    }

    val isNeisSchool: Boolean get() = !schoolInfo?.neisCode.isNullOrEmpty()
    var isWeekLoading by mutableStateOf(false)
        private set
    /** 넣기 전에 보여 주는 학교 시간표와 바뀌는 칸. 로그인한 사람이나 학교가 바뀌면 지웁니다. */
    var schoolWeek by mutableStateOf<Pair<SchoolWeek, List<TimetableEntity>>?>(null)
        private set
    fun closeSchoolWeek() { schoolWeek = null }

    fun fetchSchoolWeek() {
        if (isWeekLoading || !allow(canEditTimetable(), "학생회")) return
        val info = schoolInfo ?: return
        val schoolId = currentUser?.schoolId ?: return
        val uid = currentUser?.uid
        val (grade, classNum) = timetableClass()
        isWeekLoading = true
        viewModelScope.launch {
            try {
                needInternet()
                val week = Neis.week(info.neisOffice, info.neisCode, grade, classNum)
                val changes = week?.let { weekChanges(it, schoolId, withTimeoutOrNull(10_000) { repository.subjectsNow(schoolId, grade, classNum) } ?: throw java.io.IOException("시간표 읽기 지연")) }
                if (uid != currentUser?.uid || schoolId != currentUser?.schoolId || timetableClass() != grade to classNum) return@launch
                if (changes == null) showToast("교육청에 올라온 ${grade}학년 ${classNum}반 시간표가 없어요.")
                else if (changes.isEmpty()) showToast("이미 학교 시간표와 같아요.")
                else schoolWeek = week to changes
            } catch (e: UserMessageException) { showToast("⚠️ 인터넷에 연결된 뒤 다시 해 주세요.")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { Log.w("MainViewModel", "시간표를 받지 못함", e); showToast("⚠️ 시간표를 받지 못했어요. 잠시 뒤 다시 해 주세요.")
            } finally { isWeekLoading = false }
        }
    }

    /** 지금과 과목이 다른 칸. 과목이 같은 칸의 선생님과 교실은 남기고, 나이스에 과목이 없는 칸은 건드리지 않습니다. 웹의 fetchWeek 와 같습니다. */
    private fun weekChanges(w: SchoolWeek, schoolId: String, now: Map<String, String>): List<TimetableEntity> = listOf("월", "화", "수", "목", "금").flatMap { day ->
        w.week[day].orEmpty().mapIndexedNotNull { i, subject ->
            if (subject.isEmpty() || now["$day-${i + 1}"] == subject) null
            else TimetableEntity(id = "$schoolId-${w.grade}-${w.classNum}-$day-${i + 1}", schoolId = schoolId, grade = w.grade, classNum = w.classNum, dayOfWeek = day, period = i + 1, subject = subject, teacherName = "", classroom = "")
        }
    }

    fun importSchoolWeek() {
        val changes = schoolWeek?.second ?: return
        schoolWeek = null
        if (changes.any { it.schoolId != currentUser?.schoolId } || !allow(isStaffUp() || (isLeaderUp() && changes.all { isMyClass(it.grade, it.classNum) }), "학생회")) return
        viewModelScope.launch { repository.insertTimetables(changes); showToast("🏫 학교 시간표를 넣었어요.") }
    }

    fun seedDefaultTimetableForClass() {
        if (!allow(canEditTimetable(), "학생회")) return
        val user = currentUser ?: return
        val (grade, classNum) = timetableClass()
        viewModelScope.launch {
            val days = listOf("월", "화", "수", "목", "금")
            val sampleSubjects = listOf(
                listOf("국어", "수학", "영어", "사회", "과학", "체육", "자율"),
                listOf("수학", "영어", "국어", "역사", "음악", "미술", "동아리"),
                listOf("영어", "국어", "수학", "과학", "기술가정", "체육", "진로"),
                listOf("사회", "과학", "국어", "수학", "영어", "한문", "자율"),
                listOf("과학", "사회", "체육", "국어", "수학", "영어", "창체")
            )
            val list = mutableListOf<TimetableEntity>()
            days.forEachIndexed { dayIdx, day ->
                val subjects = sampleSubjects[dayIdx]
                subjects.forEachIndexed { pIdx, sub ->
                    val period = pIdx + 1
                    val id = "${user.schoolId}-${grade}-${classNum}-$day-$period"
                    list.add(
                        TimetableEntity(
                            id = id,
                            schoolId = user.schoolId,
                            grade = grade,
                            classNum = classNum,
                            dayOfWeek = day,
                            period = period,
                            subject = sub,
                            teacherName = "",
                            classroom = ""
                        )
                    )
                }
            }
            repository.insertTimetables(list)
            showToast("📅 ${grade}학년 ${classNum}반 표준 시간표가 생성되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // WRONG ANSWERS & Q&A METHODS
    // 이 앱에는 아직 AI가 연결되어 있지 않습니다. 키는 앱에 넣지 말고 서버에 둬야 합니다.
    // -------------------------------------------------------------
    // --- Wrong Answer Methods ---
    fun addWrongAnswer(
        subject: String,
        problemTitle: String,
        problemDescription: String,
        studentAnswer: String,
        correctAnswer: String,
        errorReason: String
    ) {
        val schoolId = currentUser?.schoolId ?: return
        val item = WrongAnswerEntity(
            id = System.currentTimeMillis(),
            schoolId = schoolId,
            studentUid = currentUser?.uid ?: "",
            studentName = currentUser?.displayName ?: "학생",
            subject = subject,
            problemTitle = problemTitle,
            problemDescription = problemDescription,
            studentAnswer = studentAnswer,
            correctAnswer = correctAnswer,
            errorReason = errorReason,
            date = todayDateString
        )
        viewModelScope.launch {
            repository.insertWrongAnswer(item)
            showToast("📝 오답노트가 성공적으로 등록되었습니다.")
        }
    }

    fun deleteWrongAnswer(wrongAnswer: WrongAnswerEntity) {
        viewModelScope.launch {
            repository.deleteWrongAnswer(wrongAnswer)
            showToast("오답노트 항목이 삭제되었습니다.")
        }
    }

    // --- Question & Answer Methods ---
    fun addQuestion(
        subject: String,
        level: String,
        title: String,
        content: String
    ) {
        val schoolId = currentUser?.schoolId ?: return
        val item = QuestionEntity(
            id = System.currentTimeMillis(),
            schoolId = schoolId,
            authorUid = currentUser?.uid ?: "",
            authorName = currentUser?.displayName ?: "익명",
            subject = subject,
            level = level,
            title = title,
            content = content,
            status = "답변대기",
            date = todayDateString
        )
        viewModelScope.launch {
            repository.insertQuestion(item)
            showToast("❓ 질문을 올렸어요. 우리 학교 모두가 볼 수 있어요.")
        }
    }

    fun addHumanAnswerToQuestion(question: QuestionEntity, answerText: String) {
        val me = currentUser ?: return
        if (!question.isPublic) {
            showToast("🔒 비공개 질문에는 답변을 달 수 없어요.")
            return
        }
        repository.addAnswer(question, me, answerText, todayDateString)
        showToast("💬 답변이 등록되었습니다.")
    }

    fun deleteQuestion(question: QuestionEntity) {
        if (!allow(question.authorUid == currentUser?.uid || isTeacher(), "작성자나 교사")) return
        viewModelScope.launch {
            repository.deleteQuestion(question)
            showToast("질문 항목이 삭제되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // PROJECT & TEAM COLLABORATION METHODS
    // -------------------------------------------------------------
    fun createProjectGroup(title: String, subject: String, dueDate: String, membersData: String) {
        val schoolId = currentUser?.schoolId ?: return
        val newGroup = ProjectGroupEntity(
            id = System.currentTimeMillis(),
            schoolId = schoolId,
            title = title,
            subject = subject,
            dueDate = dueDate,
            membersData = membersData,
            status = "진행중",
            createdAt = todayDateString
        )
        val ownerUid = currentUser?.uid ?: return
        viewModelScope.launch {
            repository.addProjectGroup(newGroup, ownerUid)
            selectedProjectId = newGroup.id
            showToast("🚀 '${title}' 모둠 프로젝트가 생성되었습니다!")
        }
    }

    val projectAccess: StateFlow<Map<Long, ProjectAccess>> get() = firestoreSyncManager.projectAccess
    fun ownsProject(id: Long): Boolean = isTeacher() || (currentUser != null && projectAccess.value[id]?.ownerUid == currentUser?.uid)
    fun canEditProject(id: Long): Boolean = ownsProject(id) || projectAccess.value[id]?.members?.containsKey(currentUser?.uid) == true
    private fun allowProject(id: Long): Boolean {
        if (!canEditProject(id)) showToast("🔒 모둠원만 할 수 있어요. 먼저 참여를 신청해 주세요.")
        return canEditProject(id)
    }
    fun requestJoinProject(group: ProjectGroupEntity, join: Boolean) {
        val me = currentUser ?: return
        repository.requestJoin(group, me.uid, if (join) me.displayName else null)
        showToast(if (join) "🙋 참여를 신청했어요. 만든 사람이 승인하면 할 일을 고칠 수 있어요." else "신청을 취소했어요.")
    }
    fun answerJoinRequest(group: ProjectGroupEntity, uid: String, name: String?) {
        if (ownsProject(group.id)) repository.answerJoin(group, uid, name)
    }
    fun removeProjectMember(group: ProjectGroupEntity, uid: String) {
        if (ownsProject(group.id) || uid == currentUser?.uid) repository.removeProjectMember(group, uid)
    }

    fun deleteProjectGroup(group: ProjectGroupEntity) {
        if (!ownsProject(group.id)) { showToast("🔒 만든 사람이나 교사만 삭제할 수 있어요."); return }
        viewModelScope.launch {
            repository.deleteProjectGroup(group, mapOf(
                "project_tasks" to projectTasks.value.filter { it.projectId == group.id }.map { it.id },
                "project_resources" to projectResources.value.filter { it.projectId == group.id }.map { it.id },
                "project_evaluations" to projectEvaluations.value.filter { it.projectId == group.id }.map { it.id }
            ))
            if (selectedProjectId == group.id) {
                selectedProjectId = null
            }
            showToast("🗑️ 프로젝트가 삭제되었습니다.")
        }
    }

    fun addProjectTask(
        projectId: Long,
        taskName: String,
        assigneeName: String,
        roleCategory: String,
        dueDate: String,
        contributionWeight: Int
    ) {
        val schoolId = currentUser?.schoolId ?: return
        if (!allowProject(projectId)) return
        val newTask = ProjectTaskEntity(
            id = System.currentTimeMillis(),
            projectId = projectId,
            schoolId = schoolId,
            taskName = taskName,
            assigneeName = assigneeName,
            roleCategory = roleCategory,
            dueDate = dueDate,
            status = "대기",
            contributionWeight = contributionWeight,
            createdBy = currentUser?.uid.orEmpty()
        )
        viewModelScope.launch {
            repository.insertProjectTask(newTask)
            showToast("📌 [${roleCategory}] '${taskName}' 할일이 등록되었습니다.")
        }
    }

    fun updateProjectTaskStatus(task: ProjectTaskEntity, newStatus: String) {
        if (!allowProject(task.projectId)) return
        val updatedTask = task.copy(status = newStatus)
        viewModelScope.launch {
            repository.setTaskStatus(updatedTask)
            val msg = when (newStatus) {
                "완료" -> "🎉 '${task.taskName}' 과제가 완료로 변경되었습니다!"
                "진행중" -> "⚡ '${task.taskName}' 과제가 진행 중으로 전환되었습니다."
                else -> "⏸️ '${task.taskName}' 상태가 대기로 전환되었습니다."
            }
            showToast(msg)
        }
    }

    /** 모둠을 만든 사람, 그 할 일을 만든 사람, 교사만 지웁니다. */
    fun canDeleteTask(task: ProjectTaskEntity) = ownsProject(task.projectId) || (canEditProject(task.projectId) && task.createdBy == currentUser?.uid)

    fun deleteProjectTask(task: ProjectTaskEntity) {
        if (!canDeleteTask(task)) { showToast("🔒 할 일은 모둠이나 할 일을 만든 사람과 교사만 지울 수 있어요."); return }
        viewModelScope.launch {
            repository.deleteProjectTask(task)
            showToast("할일 항목이 삭제되었습니다.")
        }
    }

    fun addProjectResource(
        projectId: Long,
        title: String,
        linkOrContent: String,
        resourceType: String
    ) {
        val schoolId = currentUser?.schoolId ?: return
        val uploader = currentUser?.displayName ?: "팀원"
        if (!allowProject(projectId)) return
        val newResource = ProjectResourceEntity(
            id = System.currentTimeMillis(),
            projectId = projectId,
            schoolId = schoolId,
            uploaderName = uploader,
            title = title,
            linkOrContent = linkOrContent,
            resourceType = resourceType,
            date = todayDateString
        )
        viewModelScope.launch {
            repository.insertProjectResource(newResource)
            showToast("📂 '${title}' 자료가 공유되었습니다.")
        }
    }

    fun deleteProjectResource(resource: ProjectResourceEntity) {
        if (!allowProject(resource.projectId)) return
        viewModelScope.launch {
            repository.deleteProjectResource(resource)
            showToast("공유 자료가 삭제되었습니다.")
        }
    }

    /** 자기 자신은 평가할 수 없으므로, 내 이름과 모둠에 적힌 내 이름을 함께 봅니다. */
    fun isMyName(projectId: Long, name: String) = name == currentUser?.displayName || name == projectAccess.value[projectId]?.members?.get(currentUser?.uid)

    fun submitProjectEvaluation(
        projectId: Long,
        targetMemberName: String,
        responsibilityScore: Int,
        qualityScore: Int,
        collaborationScore: Int,
        comment: String
    ) {
        val schoolId = currentUser?.schoolId ?: return
        val me = currentUser ?: return
        if (!allowProject(projectId)) return
        if (isMyName(projectId, targetMemberName)) { showToast("⚠️ 자기 자신은 평가할 수 없어요."); return }
        val eval = ProjectEvaluationEntity(
            id = "${projectId}_${me.uid}_${targetMemberName.replace(Regex("[.#$\\[\\]/]"), "_")}",
            projectId = projectId,
            schoolId = schoolId,
            evaluatorUid = me.uid,
            evaluatorName = me.displayName,
            targetMemberName = targetMemberName,
            responsibilityScore = responsibilityScore,
            qualityScore = qualityScore,
            collaborationScore = collaborationScore,
            comment = comment,
            date = todayDateString
        )
        viewModelScope.launch {
            saveOnline("평가 내용", "⭐ ${targetMemberName} 팀원 평가를 제출했어요.", "❌ 이 팀원은 평가할 수 없어요. 모둠과 이름을 확인해 주세요.") { repository.saveProjectEvaluation(eval) }
        }
    }
}
