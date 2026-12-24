package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.awaitAll
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val repository = AppRepository(db.appDao())

    // SharedPreferences for Auto Login
    private val prefs = application.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var isAutoLoginEnabled by mutableStateOf(prefs.getBoolean("auto_login_enabled", false))
        private set

    fun setAutoLogin(enabled: Boolean) {
        isAutoLoginEnabled = enabled
        prefs.edit().putBoolean("auto_login_enabled", enabled).apply()
    }

    // Today's date string (YYYY-MM-DD)
    val todayDateString: String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    // Active session states
    private val authRepository = AuthRepository()
    private var schoolInfo: SchoolInfo? = null

    /** 로그인은 했지만 아직 소속 학교를 정하지 않은 상태 */
    var needsSchool by mutableStateOf(false)
        private set
    var currentUser by mutableStateOf<UserEntity?>(null)
        private set
    var currentSchool by mutableStateOf<SchoolEntity?>(null)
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


    // Active selected grade & class for uniform / attendance checks / votes



    // Filter states for Rental tab
    var rentSearchKeyword by mutableStateOf("")
    var rentStatusFilter by mutableStateOf("전체")

    // Realtime chat states
    var activeChatPeerId by mutableStateOf<String?>(null)
    var activeChatPeerName by mutableStateOf<String?>(null)
    val chatMessages = mutableStateListOf<ChatMessage>()

    // Broadcast list simulation (local node emulation)
    val liveStreams = mutableStateListOf<LiveStreamRoom>()
    var activeLiveStream by mutableStateOf<LiveStreamRoom?>(null) // Broadcaster or Viewer

    // Online presence tracking (simulating multiple school members)
    val simulatedPresenceList = mutableStateListOf<SimulatedUser>()

    // Notification toast stack
    val toasts = mutableStateListOf<String>()

    // Selected items for multi-party calls
    val checkedPresenceUsers = mutableStateMapOf<String, Boolean>()

    // Meal Date State
    var selectedMealDateYmd by mutableStateOf(SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date()))
    var selectedMealDateFormatted by mutableStateOf(SimpleDateFormat("yyyy년 MM월 dd일 (E)", Locale.KOREAN).format(Date()))

    // Friends Flow
    val friendsList: StateFlow<List<FriendEntity>> = snapshotFlow { currentUser?.uid ?: "" }
        .flatMapLatest { uid ->
            if (uid.isNotEmpty()) repository.getFriendsFlow(uid) else flowOf(emptyList())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    // Independent connection states for RTC tab
    var isChatConnected by mutableStateOf(false)
    var isLiveConnected by mutableStateOf(false)

    // Minimization states for ongoing call and live stream
    var isLiveMinimized by mutableStateOf(false)

    val effectiveSchoolId: String get() = currentUser?.schoolId ?: ""

    // Flows driven by the active schoolId
    private val activeSchoolIdFlow = snapshotFlow { effectiveSchoolId }
    private val firestoreSyncManager = FirestoreSyncManager(db.appDao())

    var isFirebaseConnected by mutableStateOf(false)
        private set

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

        // 같은 사람이라도 역할이 바뀌면 읽을 수 있는 자료가 달라지므로 다시 연결합니다.
        viewModelScope.launch {
            var syncedSchool = ""
            snapshotFlow { currentUser?.let { Triple(it.schoolId, it.uid, it.role) } }.collect { session ->
                if (syncedSchool.isNotEmpty() && syncedSchool != session?.first) firestoreSyncManager.stopAndClear(syncedSchool)
                syncedSchool = session?.first.orEmpty()
                if (session != null) firestoreSyncManager.startSync(session.first, session.second, session.third)
            }
        }

        viewModelScope.launch {
            snapshotFlow { currentUser?.schoolId.orEmpty() }.flatMapLatest { id ->
                if (id.isEmpty()) flowOf(null)
                else authRepository.schoolFlow(id).catch { Log.w("MainViewModel", "학교 정보를 읽지 못함", it); emit(null) }
            }.collect { schoolInfo = it; currentSchool = it?.school }
        }

        viewModelScope.launch { repository.erasePasswords() }
        viewModelScope.launch { repository.failures.collect { showToast(it) } }

        // 자동 로그인을 켜지 않았으면 앱을 새로 열 때마다 다시 로그인합니다.
        if (!isAutoLoginEnabled) authRepository.signOut()
        viewModelScope.launch {
            authRepository.userFlow().flatMapLatest { user ->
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
                currentUser = profile
                needsSchool = signedIn && profile == null
                if (isNewLogin || roleChanged) applyRoleAccess()
                if (needsSchool) isAuthModalVisible = true
                if (isNewLogin) {
                    isAuthModalVisible = false
                    showToast("👤 ${profile?.displayName}님 환영합니다!")
                }
            }
        }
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
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val suggestions: StateFlow<List<SuggestionEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getSuggestionsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rosterNames: StateFlow<List<RosterNameEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getRosterNamesFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val uniformChecks: StateFlow<List<UniformCheckEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getUniformChecksFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val attendances: StateFlow<List<AttendanceEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getAttendancesFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val meritLogs: StateFlow<List<MeritLogEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getMeritLogsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cleanZones: StateFlow<List<CleanZoneEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getCleanZonesFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val funds: StateFlow<List<FundEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getFundsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val votes: StateFlow<List<VoteEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getVotesFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lostItems: StateFlow<List<LostItemEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getLostItemsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val itemStocks: StateFlow<List<ItemStockEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getItemStocksFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wrongAnswers: StateFlow<List<WrongAnswerEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getWrongAnswersFlow(schoolId)
        }
        .map { all -> all.map { it.copy(aiAnalysis = realAi(it.aiAnalysis), aiSimilarQuestion = realAi(it.aiSimilarQuestion)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val questions: StateFlow<List<QuestionEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getQuestionsFlow(schoolId)
        }
        .map { all -> all.map { q -> q.copy(answersData = q.answersData.split("\n\n---\n\n").filterNot(::isFakeAi).joinToString("\n\n---\n\n")) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val projectGroups: StateFlow<List<ProjectGroupEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectGroupsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val projectTasks: StateFlow<List<ProjectTaskEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectTasksFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val projectResources: StateFlow<List<ProjectResourceEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectResourcesFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val projectEvaluations: StateFlow<List<ProjectEvaluationEntity>> = activeSchoolIdFlow
        .flatMapLatest { schoolId ->
            if (schoolId.isEmpty()) flowOf(emptyList()) else repository.getProjectEvaluationsFlow(schoolId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var selectedProjectId by mutableStateOf<Long?>(null)

    val allUsers: StateFlow<List<UserEntity>> = repository.getAllUsersFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
        account(onResult) { authRepository.signIn(email.trim(), password) }

    fun signUp(email: String, password: String, onResult: (String?) -> Unit) =
        account(onResult) { authRepository.signUp(email.trim(), password) }

    fun sendPasswordReset(email: String, onResult: (String?) -> Unit) =
        account(onResult) { authRepository.sendPasswordReset(email.trim()) }

    fun joinSchool(code: String, name: String, grade: String, classNum: String, num: String, onResult: (String?) -> Unit) =
        account(onResult) { authRepository.joinSchool(code, name, grade, classNum, num) }

    fun createSchool(schoolName: String, neis: NeisSchool?, name: String, onResult: (String?) -> Unit) =
        account(onResult) { authRepository.createSchool(schoolName, neis, name) }

    fun setMemberRole(user: UserEntity, role: String) =
        account({ showToast(it ?: "👥 ${user.displayName}님의 역할을 바꿨습니다.") }) { authRepository.setMemberRole(user.uid, role) }

    fun removeMember(user: UserEntity) =
        account({ showToast(it ?: "👥 ${user.displayName}님을 학교에서 내보냈습니다.") }) { authRepository.removeMember(user.uid) }

    fun logout() {
        authRepository.signOut()
        isAuthModalVisible = false
        showToast("로그아웃되었습니다.")
    }

    fun withdrawUser(password: String, onResult: (String?) -> Unit) = account({
        if (it == null) showToast("회원 탈퇴가 완료되었습니다. 이용해 주셔서 감사합니다.")
        onResult(it)
    }) { authRepository.deleteAccount(password) }

    fun updateCurrentUserInfo(
        newDisplayName: String, newPhoneNumber: String, inviteCode: String,
        newGrade: String, newClassNum: String, newNum: String, onResult: (String?) -> Unit
    ) = account({
        if (it == null) showToast("✅ 회원 정보가 수정되었습니다.")
        onResult(it)
    }) {
        val code = inviteCode.trim().uppercase()
        if (code.isNotEmpty() && code != currentSchool?.inviteCode) {
            authRepository.joinSchool(code, newDisplayName, newGrade, newClassNum, newNum)
        }
        authRepository.updateProfile(newDisplayName, newPhoneNumber, newGrade, newClassNum, newNum)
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
        }
    }

    private fun rentedCount(itemName: String) = rentals.value.count { it.item == itemName && it.status == "대여중" }

    fun addStockItem(name: String, totalQty: Int) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        if (name.any { it in ".#$[]/" }) {
            showToast("⚠️ 물품 이름에 . # $ [ ] / 는 쓸 수 없습니다.")
            return
        }
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val stock = ItemStockEntity("$schoolId-$name", schoolId, name, totalQty)
            repository.insertItemStock(stock)
            showToast("⚙️ $name ${totalQty}개 추가 완료.")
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
        if (!allow(isLeaderUp(), "반장·실장")) return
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
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val all = uniformChecks.value
            val existing = all.find { it.grade == grade && it.classNum == classNum && it.num == num && it.date == date }
            val id = existing?.id ?: System.currentTimeMillis() + (num.toIntOrNull() ?: 0)
            val newCheck = UniformCheckEntity(id, schoolId, grade, classNum, num, name, status, date)
            repository.insertUniformChecks(listOf(newCheck))
        }
    }

    fun bulkSetUniformStatus(grade: String, classNum: String, status: String, date: String = todayDateString) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val roster = getRosterForClass(grade, classNum)
            val list = mutableListOf<UniformCheckEntity>()
            val baseTime = System.currentTimeMillis()
            roster.filter { it.name.isNotBlank() }.forEach { student ->
                list.add(
                    UniformCheckEntity(
                        uniformChecks.value.find { it.grade == grade && it.classNum == classNum && it.num == student.num.toString() && it.date == date }?.id ?: (baseTime + student.num),
                        schoolId,
                        grade,
                        classNum,
                        student.num.toString(),
                        student.name,
                        status,
                        date
                    )
                )
            }
            repository.insertUniformChecks(list)
            showToast("✅ 일괄 $status 상태로 점검 완료!")
        }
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
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val all = attendances.value
            val existing = all.find { it.grade == grade && it.classNum == classNum && it.num == num && it.date == date }
            val id = existing?.id ?: (System.currentTimeMillis() + (num.toIntOrNull() ?: 0))
            val check = AttendanceEntity(id, schoolId, grade, classNum, num, name, status, date)
            repository.insertAttendances(listOf(check))
        }
    }

    fun bulkSetAttendanceStatus(grade: String, classNum: String, status: String, date: String = todayDateString) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val roster = getRosterForClass(grade, classNum)
            val list = mutableListOf<AttendanceEntity>()
            val baseTime = System.currentTimeMillis()
            roster.filter { it.name.isNotBlank() }.forEach { student ->
                list.add(
                    AttendanceEntity(
                        attendances.value.find { it.grade == grade && it.classNum == classNum && it.num == student.num.toString() && it.date == date }?.id ?: (baseTime + student.num),
                        schoolId,
                        grade,
                        classNum,
                        student.num.toString(),
                        student.name,
                        status,
                        date
                    )
                )
            }
            repository.insertAttendances(list)
            showToast("✅ 일괄 $status(으)로 출결 등록!")
        }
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
            val log = MeritLogEntity(id, schoolId, grade, classNum, num, name, score, reason, todayDateString)
            repository.insertMeritLog(log)
            showToast("⭐ $name 학생에게 $score 점이 등록되었습니다.")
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
            val updated = zone.copy(assignee = assignee)
            repository.insertCleanZone(updated)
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
        if (!allow(isLeaderUp(), "반장·실장")) return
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

    /** 학년이 비어 있으면 학교 전체 투표입니다. */
    fun canVote(vote: VoteEntity): Boolean = vote.grade.isEmpty() || (vote.grade == currentUser?.grade && vote.classNum == currentUser?.classNum)

    fun hasVoted(vote: VoteEntity): Boolean = vote.votersData.split(",").contains(currentUser?.uid)

    fun closeVote(vote: VoteEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.closeVote(vote)
            showToast("🔒 투표가 마감되었습니다.")
        }
    }

    fun deleteVote(vote: VoteEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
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
    var seatNamesText by mutableStateOf("")
    var seatCols by mutableStateOf(5)
    var activeSeatGrid by mutableStateOf<List<String>?>(null)

    fun shuffleSeats() {
        val names = seatNamesText.split(Regex("[,\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) {
            showToast("⚠️ 학생 이름을 먼저 입력해 주세요.")
            return
        }
        val shuffled = names.shuffled()
        activeSeatGrid = shuffled
        showToast("🎲 자리가 무작위로 재배치되었습니다.")
    }

    fun clearSeats() {
        activeSeatGrid = null
        showToast("자리 배치가 지워졌습니다.")
    }

    // -------------------------------------------------------------
    // LOST & FOUND OPERATIONS
    // -------------------------------------------------------------
    fun addLostItem(name: String, location: String, date: String, photoBase64: String) {
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            val id = System.currentTimeMillis()
            val item = LostItemEntity(id, schoolId, name, location, date, "보관중", "", photoBase64, "", "")
            repository.insertLostItem(item)
            showToast("🔍 분실물이 분실물 센터에 등록되었습니다.")
        }
    }

    fun claimLostItem(item: LostItemEntity, claimant: String) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            val updated = item.copy(status = "찾아감", claimant = claimant)
            repository.insertLostItem(updated)
            showToast("✅ [찾아감] 처리 완료.")
        }
    }

    fun deleteLostItem(item: LostItemEntity) {
        if (!allow(isLeaderUp(), "반장·실장")) return
        viewModelScope.launch {
            repository.deleteLostItem(item)
            showToast("🗑 분실물 기록을 삭제했어요.")
        }
    }

    fun clearLostData() {
        if (!allow(isLeaderUp(), "반장·실장")) return
        val schoolId = currentUser?.schoolId ?: return
        viewModelScope.launch {
            repository.clearLostItems(schoolId, lostItems.value.map { it.id })
            showToast("⚠️ 모든 분실물 기록이 초기화되었습니다.")
        }
    }

    // -------------------------------------------------------------
    // REALTIME RTC CHAT, SMS & BROADCAST (Simulated Node Emulation)
    // -------------------------------------------------------------
    val selectedMessageRecipients = mutableStateListOf<UserEntity>()

    fun connectCallTab() {
        showToast("🟢 실시간 네트워크 노드에 접속되었습니다.")
    }

    fun toggleMessageRecipient(user: UserEntity) {
        val existing = selectedMessageRecipients.find { it.uid == user.uid }
        if (existing != null) {
            selectedMessageRecipients.remove(existing)
        } else {
            selectedMessageRecipients.add(user)
        }
    }

    fun addMessageRecipient(user: UserEntity) {
        if (selectedMessageRecipients.none { it.uid == user.uid }) {
            selectedMessageRecipients.add(user)
        }
    }

    fun removeMessageRecipient(user: UserEntity) {
        selectedMessageRecipients.removeAll { it.uid == user.uid }
    }

    fun clearMessageRecipients() {
        selectedMessageRecipients.clear()
    }

    fun openChat(peerId: String, peerName: String) {
        activeChatPeerId = peerId
        activeChatPeerName = peerName
        chatMessages.clear()

        val matchedUser = allUsers.value.find { it.uid == peerId || it.displayName == peerName }
        if (matchedUser != null) {
            addMessageRecipient(matchedUser)
        }
        
        chatMessages.add(ChatMessage(from = "system", fromName = "시스템", text = "📩 회원 검색 및 다중 수신자 지정 문자/메시지 센터가 개설되었습니다.", timestamp = System.currentTimeMillis()))
    }

    fun canEditOrDeleteMessage(timestamp: Long): Boolean {
        return (System.currentTimeMillis() - timestamp) <= 5 * 60 * 1000L
    }

    fun editChatMessage(messageId: String, newText: String) {
        val index = chatMessages.indexOfFirst { it.id == messageId }
        if (index != -1) {
            val msg = chatMessages[index]
            if (canEditOrDeleteMessage(msg.timestamp)) {
                chatMessages[index] = msg.copy(text = newText.trim(), isEdited = true)
                showToast("✏️ 메시지가 수정되었습니다.")
            } else {
                showToast("⚠️ 전송 후 5분이 지난 메시지는 수정할 수 없습니다.")
            }
        }
    }

    fun deleteChatMessage(messageId: String) {
        val index = chatMessages.indexOfFirst { it.id == messageId }
        if (index != -1) {
            val msg = chatMessages[index]
            if (canEditOrDeleteMessage(msg.timestamp)) {
                chatMessages.removeAt(index)
                showToast("🗑️ 메시지가 삭제되었습니다.")
            } else {
                showToast("⚠️ 전송 후 5분이 지난 메시지는 삭제할 수 없습니다.")
            }
        }
    }

    fun sendChatMessage(text: String, fileName: String? = null, fileUri: String? = null, isImage: Boolean = false) {
        if (text.isBlank() && fileName == null) return
        val currentUserName = currentUser?.displayName ?: "나"
        val recipientLabel = if (selectedMessageRecipients.isNotEmpty()) {
            selectedMessageRecipients.joinToString(", ") { it.displayName }
        } else {
            activeChatPeerName ?: "수신자"
        }
        
        // 1. Add sender message with delivery status
        val newMsg = ChatMessage(
            from = "me",
            fromName = "$currentUserName ➔ [$recipientLabel]",
            text = text.trim(),
            timestamp = System.currentTimeMillis(),
            fileName = fileName,
            fileUri = fileUri,
            isImage = isImage
        )
        chatMessages.add(newMsg)
        showToast("✉️ [$recipientLabel] 회원에게 메시지를 전송했습니다.")
    }

    fun closeChat() {
        activeChatPeerId = null
        activeChatPeerName = null
        selectedMessageRecipients.clear()
        chatMessages.clear()
    }

    // -------------------------------------------------------------
    // FRIENDS MANAGEMENT
    // -------------------------------------------------------------
    fun addFriend(friendUid: String, friendName: String, friendPhone: String = "") {
        val me = currentUser ?: return
        if (friendUid == me.uid) {
            showToast("⚠️ 자기 자신은 친구로 추가할 수 없습니다.")
            return
        }
        viewModelScope.launch {
            repository.addFriend(me.uid, friendUid, friendName, friendPhone)
            showToast("👥 '$friendName' 님을 친구 목록에 추가했습니다.")
        }
    }

    fun removeFriend(friendUid: String, friendName: String = "") {
        val me = currentUser ?: return
        viewModelScope.launch {
            repository.removeFriend(me.uid, friendUid)
            showToast("🗑️ '$friendName' 님을 친구 목록에서 삭제했습니다.")
        }
    }

    fun isFriend(friendUid: String): Boolean {
        return friendsList.value.any { it.friendUid == friendUid }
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
    var schoolMealMenu by mutableStateOf<List<String>>(emptyList())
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

    fun fetchSchoolMeal(dateYmd: String = selectedMealDateYmd) {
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
                val json = JSONObject(response)
                if (json.has("mealServiceDietInfo")) {
                    val array = json.getJSONArray("mealServiceDietInfo").getJSONObject(1).getJSONArray("row")
                    val meals = mutableListOf<String>()
                    for (i in 0 until array.length()) {
                        val row = array.getJSONObject(i)
                        val dish = row.optString("DDISH_NM", "").replace("<br/>", "\n").replace(Regex("\\([0-9.]+\\)"), "")
                        val mealType = row.optString("MMEAL_SC_NM", "중식")
                        meals.add("🍱 [$mealType]\n$dish")
                    }
                    schoolMealMenu = meals
                    schoolMealInfoMessage = "✅ 교육청 NEIS 실시간 급식 정보를 불러왔습니다."
                } else {
                    schoolMealMenu = emptyList()
                    schoolMealInfoMessage = "🏫 급식 정보가 없거나 휴업일입니다."
                }
            } catch (e: Exception) {
                schoolMealMenu = emptyList()
                schoolMealInfoMessage = "⚠️ 급식 정보를 불러오지 못했습니다. 잠시 뒤 다시 해 주세요."
            } finally {
                isMealLoading = false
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
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun saveTimetableEntry(dayOfWeek: String, period: Int, subject: String, teacherName: String = "", classroom: String = "") {
        if (!allow(isLeaderUp(), "반장·실장")) return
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

    fun seedDefaultTimetableForClass() {
        if (!allow(isLeaderUp(), "반장·실장")) return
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

    fun startLiveBroadcast(
        type: String,
        title: String,
        audienceScope: String = "전체",
        allowedUserIds: List<String> = emptyList()
    ) {
        val hostName = currentUser?.displayName ?: "선생님"
        val id = "live_" + UUID.randomUUID().toString().substring(0, 6)
        val room = LiveStreamRoom(
            id = id,
            hostName = hostName,
            title = title.ifEmpty { "학급 라이브 방송" },
            type = type,
            viewers = 0,
            audienceScope = audienceScope,
            allowedUserIds = allowedUserIds
        )
        liveStreams.add(room)
        activeLiveStream = room
        isLiveMinimized = false
        showToast("🔴 [$audienceScope 시청 대상] 라이브 방송을 시작했습니다!")
    }

    fun stopLiveBroadcast() {
        val active = activeLiveStream ?: return
        liveStreams.remove(active)
        activeLiveStream = null
        isLiveMinimized = false
        showToast("🔴 라이브 방송을 종료했습니다.")
    }

    fun watchLiveStream(room: LiveStreamRoom) {
        activeLiveStream = room.copy(viewers = room.viewers + 1)
        showToast("👀 ${room.hostName}님의 방송을 시청합니다.")
    }

    fun stopWatchingLive() {
        activeLiveStream = null
        showToast("방송 시청을 종료했습니다.")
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
            contributionWeight = contributionWeight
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
            repository.insertProjectTask(updatedTask)
            val msg = when (newStatus) {
                "완료" -> "🎉 '${task.taskName}' 과제가 완료로 변경되었습니다!"
                "진행중" -> "⚡ '${task.taskName}' 과제가 진행 중으로 전환되었습니다."
                else -> "⏸️ '${task.taskName}' 상태가 대기로 전환되었습니다."
            }
            showToast(msg)
        }
    }

    fun deleteProjectTask(task: ProjectTaskEntity) {
        if (!allowProject(task.projectId)) return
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

    fun submitProjectEvaluation(
        projectId: Long,
        targetMemberName: String,
        responsibilityScore: Int,
        qualityScore: Int,
        collaborationScore: Int,
        comment: String
    ) {
        val schoolId = currentUser?.schoolId ?: return
        val evaluator = currentUser?.displayName ?: "익명"
        if (!allowProject(projectId)) return
        val eval = ProjectEvaluationEntity(
            id = System.currentTimeMillis(),
            projectId = projectId,
            schoolId = schoolId,
            evaluatorName = evaluator,
            targetMemberName = targetMemberName,
            responsibilityScore = responsibilityScore,
            qualityScore = qualityScore,
            collaborationScore = collaborationScore,
            comment = comment,
            date = todayDateString
        )
        viewModelScope.launch {
            repository.insertProjectEvaluation(eval)
            showToast("⭐ ${targetMemberName} 팀원에 대한 상호평가가 제출되었습니다!")
        }
    }
}

// -----------------------------------------------------------------
// MODEL STRUCTS FOR THE REVENUE FLOWS
// -----------------------------------------------------------------
data class ChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val from: String, // "me", "peer", "system"
    val fromName: String,
    val text: String,
    val timestamp: Long,
    val isEdited: Boolean = false,
    val fileName: String? = null,
    val fileUri: String? = null,
    val isImage: Boolean = false
)

data class LiveStreamRoom(
    val id: String,
    val hostName: String,
    val title: String,
    val type: String, // "audio", "video"
    val viewers: Int,
    val audienceScope: String = "전체", // "전체", "1학년", "2학년", "3학년", "1반", "2반", "3반", "선택한 회원만"
    val allowedUserIds: List<String> = emptyList()
)

data class SimulatedUser(
    val id: String,
    val name: String,
    val isOnline: Boolean
)
