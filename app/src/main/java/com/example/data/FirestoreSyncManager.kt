package com.example.data

import android.content.SharedPreferences
import android.util.Log
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.Query
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

/**
 * 서버 자료를 로컬 DB로 옮깁니다. 목록 전체를 받을 때마다 통째로 바꾸므로,
 * 다른 기기에서 지운 기록이나 서버가 거절한 기록이 폰에 남지 않습니다.
 * 역할에 따라 읽을 수 있는 자료만 요청합니다 (database.rules.json 과 같은 기준).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreSyncManager(private val dao: AppDao, private val prefs: SharedPreferences) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var opening = false
    private val _projectAccess = MutableStateFlow<Map<Long, ProjectAccess>>(emptyMap())
    val projectAccess = _projectAccess.asStateFlow()
    private val _rosterBackups = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val _rosterLoaded = MutableStateFlow(false)
    /** 서버의 명단을 받은 뒤에만 통째로 바꿀 수 있습니다. */
    val rosterLoaded = _rosterLoaded.asStateFlow()
    /** "1학년-1반" → 바꾸기 전 명단(1번부터). 폰 DB에는 저장하지 않습니다. */
    val rosterBackups = _rosterBackups.asStateFlow()

    /** [classKey] 는 내 반("1학년-1반"). 반장은 자기 반의 명단과 점검만 읽습니다. */
    fun startSync(schoolId: String, uid: String, role: String, classKey: String) {
        if (opening) return // 자료를 지우는 중입니다. 다 지우면 다시 불립니다.
        val previous = job
        previous?.cancel()
        job = scope.launch {
            previous?.join()
            _rosterLoaded.value = false
            val rank = listOf("student", "leader", "staff", "teacher").indexOf(role)
            fun at(path: String) = Fb.root.child(path).child(schoolId)
            fun <T> sync(query: Query, parse: (DataSnapshot) -> T?, save: suspend (List<T>) -> Unit) = launch {
                values(query).catch { Log.w(TAG, "동기화 중단", it) }.collect { s -> save(s.children.mapNotNull(parse)) }
            }

            // 모둠의 자료와 평가는 모둠원과 교사만 읽습니다. 교사가 아니면 자기 모둠 것만 하나씩 받습니다.
            fun <T> syncTeams(path: String, parse: (DataSnapshot) -> T?, save: suspend (List<T>) -> Unit) = if (rank >= 3) sync(at(path), parse, save) else launch {
                values(at("project_groups")).map { all ->
                    all.children.filter { it.str("ownerUid") == uid || it.child("memberUids").hasChild(uid) }.mapNotNull { it.key }
                }.distinctUntilChanged().flatMapLatest { ids ->
                    val each = ids.map { id ->
                        values(at(path).orderByChild("gid").equalTo(id)).map { s -> s.children.mapNotNull(parse) }
                            // 인터넷 없이 만든 모둠은 서버에 올라가기 전까지 거절되므로 조금 뒤 다시 물어봅니다.
                            .retryWhen { _, n -> emit(emptyList()); delay(minOf(2_000L * (n + 1), 30_000L)); true }
                    }
                    if (each.isEmpty()) flowOf(emptyList()) else combine(each) { it.toList().flatten() }
                }.catch { Log.w(TAG, "동기화 중단", it) }.collect { save(it) }
            }

            // 누가 빌렸는지는 반장부터 봅니다. 학생은 item_stocks 의 빌려준 개수만 받습니다.
            if (rank < 1) dao.clearRentals(schoolId) else sync(at("rentals"), { s -> s.id()?.let { RentalEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.str("item"), s.str("rentDate"), s.str("returnDate"), s.str("status")) } }) { dao.replaceRentals(schoolId, it) }
            sync(at("item_stocks"), { s -> ItemStockEntity(s.key!!, schoolId, s.str("itemName"), s.int("totalQty"), s.int("rented")) }) { dao.replaceItemStocks(schoolId, it) }
            sync(at("clean_zones"), { s -> s.id()?.let { CleanZoneEntity(it, schoolId, s.str("zone"), s.str("assignee"), s.str("doneDate")) } }) { dao.replaceCleanZones(schoolId, it) }
            sync(at("lost_items"), { s -> s.id()?.let { LostItemEntity(it, schoolId, s.str("name"), s.str("location"), s.str("date"), s.str("status"), s.str("claimant"), s.str("photoBase64"), s.str("fileName"), s.str("fileDataBase64"), s.child("hasPhoto").value == true) } }) { dao.replaceLostItems(schoolId, it) }
            sync(at("timetables"), { s -> TimetableEntity(s.key!!, schoolId, s.str("grade"), s.str("classNum"), s.str("dayOfWeek"), s.int("period"), s.str("subject"), s.str("teacherName"), s.str("classroom")) }) { dao.replaceTimetables(schoolId, it) }
            sync(at("votes"), { s -> s.toVote(schoolId) }) { dao.replaceVotes(schoolId, it) }
            sync(at("questions"), { s -> s.toQuestion(schoolId) }) { dao.replacePublicQuestions(schoolId, it) }
            sync(at("project_groups"), { s -> s.id()?.let { ProjectGroupEntity(it, schoolId, s.str("title"), s.str("subject"), s.str("dueDate"), s.str("membersData"), s.str("status", "진행중"), s.str("createdAt")) } }) { dao.replaceProjectGroups(schoolId, it) }
            sync(at("project_groups"), { s -> s.id()?.let { id ->
                fun names(key: String) = s.child(key).children.associate { it.key!! to (it.value as? String).orEmpty() }
                id to ProjectAccess(s.str("ownerUid"), names("memberUids"), names("joinRequests"))
            } }) { _projectAccess.value = it.toMap() }
            sync(at("project_tasks"), { s -> s.id()?.let { ProjectTaskEntity(it, s.long("projectId"), schoolId, s.str("taskName"), s.str("assigneeName"), s.str("roleCategory"), s.str("dueDate"), s.str("status", "대기"), s.int("contributionWeight", 3), s.str("createdBy")) } }) { dao.replaceProjectTasks(schoolId, it) }
            syncTeams("project_resources", { s -> s.id()?.let { ProjectResourceEntity(it, s.long("projectId"), schoolId, s.str("uploaderName"), s.str("title"), s.str("linkOrContent"), s.str("resourceType"), s.str("date")) } }) { dao.replaceProjectResources(schoolId, it) }
            syncTeams("project_evaluations", { s -> s.key?.let { ProjectEvaluationEntity(it, s.long("projectId"), schoolId, s.str("evaluatorName"), s.str("targetMemberName"), s.int("responsibilityScore", 5), s.int("qualityScore", 5), s.int("collaborationScore", 5), s.str("comment"), s.str("date"), s.str("evaluatorUid")) } }) { dao.replaceProjectEvaluations(schoolId, it) }
            sync(at("wrong_answers").orderByChild("studentUid").equalTo(uid), { s -> s.id()?.let { WrongAnswerEntity(it, schoolId, s.str("studentUid"), s.str("studentName"), s.str("subject"), s.str("problemTitle"), s.str("problemDescription"), s.str("studentAnswer"), s.str("correctAnswer"), s.str("errorReason"), s.str("date"), s.str("aiAnalysis"), s.str("aiSimilarQuestion")) } }) { dao.replaceWrongAnswers(schoolId, it) }

            if (rank >= 1) {
                fun mine(path: String): Query = if (rank >= 2) at(path) else at(path).orderByChild("classKey").equalTo(classKey)
                sync(mine("roster_names"), { s -> RosterNameEntity(s.key!!, schoolId, s.str("grade"), s.str("classNum"), s.int("num"), s.str("name")) }) { dao.replaceRosterNames(schoolId, it); _rosterLoaded.value = true }
                if (rank >= 2) sync(at("roster_backups"), { s -> s.key!! to s.str("names").split("\n") }) { _rosterBackups.value = it.toMap() }
                else launch {
                    values(at("roster_backups").child(classKey)).catch { Log.w(TAG, "동기화 중단", it) }
                        .collect { s -> _rosterBackups.value = if (s.exists()) mapOf(classKey to s.str("names").split("\n")) else emptyMap() }
                }
                sync(mine("uniform_checks"), { s -> s.id()?.let { UniformCheckEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.str("status"), s.str("date")) } }) { dao.replaceUniformChecks(schoolId, it) }
                sync(mine("attendances"), { s -> s.id()?.let { AttendanceEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.str("status"), s.str("date")) } }) { dao.replaceAttendances(schoolId, it) }
            } else { _rosterBackups.value = emptyMap(); dao.clearRosterNames(schoolId); dao.clearUniformChecks(schoolId); dao.clearAttendances(schoolId) }

            if (rank >= 2) sync(at("funds"), { s -> s.id()?.let { FundEntity(it, schoolId, s.str("type"), s.str("title"), s.int("amount"), s.str("memo"), s.str("date"), s.child("editedBy").value as? String, s.child("editedAt").value as? Long) } }) { dao.replaceFunds(schoolId, it) }
            else dao.clearFunds(schoolId)

            if (rank >= 3) {
                sync(at("merit_logs"), { s -> s.id()?.let { MeritLogEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.int("score"), s.str("reason"), s.str("date"), s.child("editedBy").value as? String, s.child("editedAt").value as? Long) } }) { dao.replaceMeritLogs(schoolId, it) }
                sync(at("suggestions"), { s -> s.toSuggestion(schoolId) }) { dao.replaceSuggestions(schoolId, it) }
                sync(Fb.root.child("users").orderByChild("schoolId").equalTo(schoolId), { s -> s.toUser() }) { dao.replaceUsers(schoolId, it) }
            } else {
                dao.clearMeritLogs(schoolId)
                dao.clearUsers(schoolId)
                // 교사가 아니면 자기가 보낸 건의만 번호로 하나씩 읽습니다.
                launch {
                    values(at("suggestion_authors").child(uid)).flatMapLatest { ids ->
                        val each = ids.children.mapNotNull { it.key }.map { id ->
                            values(at("suggestions").child(id)).map { it.toSuggestion(schoolId) }.catch { emit(null) }
                        }
                        if (each.isEmpty()) flowOf(emptyList()) else combine(each) { it.filterNotNull() }
                    }.catch { Log.w(TAG, "동기화 중단", it) }.collect { dao.replaceSuggestions(schoolId, it) }
                }
            }
        }
    }

    fun stopSync() { job?.cancel(); job = null }

    /**
     * 여러 사람이 쓰는 폰에 앞사람이 받은 학교 자료가 남지 않게, 폰에 있는 자료의 주인이 바뀌면 지웁니다. 서버 자료는 그대로입니다.
     * 새 사람의 화면을 열기 전에 불러야 합니다. 주인을 폰에 적어 두므로 앱을 껐다 켜도 알아봅니다.
     * 로그인하지 않았으면 [uid]와 [schoolId]가 비어 있습니다. 지웠으면 true 를 돌려줍니다.
     */
    suspend fun openFor(schoolId: String, uid: String): Boolean {
        val owner = "$schoolId/$uid"
        val before = prefs.getString(OWNER, null)
        if (before == owner) return false
        opening = true
        try {
            job?.cancelAndJoin()
            job = null
            _projectAccess.value = emptyMap()
            _rosterBackups.value = emptyMap()
            dao.cachedSchools().forEach { dao.clearSchoolCache(it) }
            prefs.edit().putString(OWNER, owner).apply()
        } finally { opening = false }
        return true
    }

    private companion object { const val TAG = "RealtimeSync"; const val OWNER = "cache_owner" }
}

/** 모둠 자료를 고칠 수 있는 사람. 폰 DB에는 저장하지 않습니다. */
data class ProjectAccess(val ownerUid: String, val members: Map<String, String>, val requests: Map<String, String>)

private fun DataSnapshot.id(): Long? = key?.toLongOrNull()

private fun DataSnapshot.toSuggestion(schoolId: String): SuggestionEntity? =
    if (!exists()) null else id()?.let { SuggestionEntity(it, schoolId, str("type"), str("studentId"), str("content"), str("status"), str("comment")) }

/** 표 수는 tally 에, 참여한 사람은 voters 에 따로 저장됩니다. 화면이 쓰던 형식으로 합칩니다. */
private fun DataSnapshot.toVote(schoolId: String): VoteEntity? = id()?.let { id ->
    val options = str("optionsData").split("\n").filter { it.isNotEmpty() }
        .mapIndexed { i, o -> "${o.substringBefore("::")}::${child("tally").int("o$i")}" }.joinToString("\n")
    // 학교 전체 투표는 학년·반을 비워 둡니다.
    val forClass = str("scope") == "class"
    VoteEntity(id, schoolId, str("question"), if (forClass) str("grade") else "", if (forClass) str("classNum") else "", str("status"), str("date"), options, child("voters").children.mapNotNull { it.key }.joinToString(","))
}

private fun DataSnapshot.toQuestion(schoolId: String): QuestionEntity? = id()?.let { id ->
    val all = oldAnswer(str("answersData")) + child("answers").children.map { a -> Answer(a.str("role"), a.str("name"), a.str("date"), a.str("text")) }
        .filter { it.text.isNotEmpty() && !(it.text.startsWith("🤖") && isFakeAi(it.text)) }
    QuestionEntity(id, schoolId, str("authorUid"), str("authorName"), str("subject"), str("level"), str("title"), str("content"),
        if (all.isEmpty()) "답변대기" else "답변완료", str("date"), packAnswers(all), true)
}

