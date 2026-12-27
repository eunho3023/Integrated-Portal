package com.example.data

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseException
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 저장을 보내고 답을 기다립니다. */
private suspend fun Task<Void>.awaitSaved() = Unsent.track(this).awaitTask()

suspend fun <T> Task<T>?.awaitTask(): T? = if (this == null) null else suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        if (task.isSuccessful) {
            continuation.resume(task.result)
        } else {
            continuation.resumeWithException(task.exception ?: RuntimeException("Task failed"))
        }
    }
}

/** 한 반의 자리. 폰 DB에는 저장하지 않습니다. */
data class SeatPlan(val names: List<String>, val cols: Int)

/** 학생이 보는 자기 기록. [owner] 는 교사가 확인해 준 "1학년-1반-7-이름"이고, 아직이면 비어 있습니다. */
data class MyRecords(val owner: String, val merits: List<MeritLogEntity>, val attendances: List<AttendanceEntity>)

/** 숙제·시험 일정. [key] 는 반("1학년-1반")이나 학교 전체("all")입니다. 폰 DB에는 저장하지 않습니다. */
data class Schedule(val id: Long, val key: String, val kind: String, val title: String, val memo: String, val date: String, val authorName: String) {
    companion object { const val WHOLE_SCHOOL = "all" }
}

/** 학교 전체 공지. 폰 DB에는 저장하지 않습니다. */
data class Notice(val id: Long, val title: String, val content: String, val pinned: Boolean, val authorName: String, val date: String)

/**
 * 로컬 DB에 먼저 반영하고 서버로 보냅니다. 서버가 거절하면 FirestoreSyncManager 가 서버 내용으로 되돌리고,
 * [failures] 로 알립니다. 인터넷이 없을 때는 보관했다가 연결되면 보내므로 완료를 기다리지 않습니다.
 */
class AppRepository(private val appDao: AppDao, private val isOnline: () -> Boolean) {
    private val _failures = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val failures = _failures.asSharedFlow()

    private fun send(path: String, changes: Map<String, Any?>) {
        if (changes.isEmpty()) return
        try {
            val target = if (path.isEmpty()) Fb.root else Fb.root.child(path)
            if (!isOnline()) _failures.tryEmit("📴 인터넷에 연결되지 않아 휴대폰에만 저장했어요. 연결되면 저절로 보내요.")
            Unsent.track(target.updateChildren(changes)).addOnFailureListener {
                Log.w(TAG, "서버 저장 실패: ${path.substringBefore('/')}", it)
                _failures.tryEmit("⚠️ 서버에 저장하지 못했어요. 권한을 확인해 주세요.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "서버 저장 실패: ${path.substringBefore('/')}", e)
            _failures.tryEmit("⚠️ 저장할 수 없는 글자(. # $ [ ] /)가 들어 있어요.")
        }
    }

    private fun put(path: String, schoolId: String, id: Any, value: Any?) = send("$path/$schoolId", mapOf(id.toString() to value))
    private fun remove(path: String, schoolId: String, ids: List<Any>) = send("$path/$schoolId", ids.associate { it.toString() to null })

    // 회원
    fun getAllUsersFlow(): Flow<List<UserEntity>> = appDao.getAllUsersFlow()
    /** 예전 버전이 폰에 평문으로 남긴 비밀번호를 지웁니다. */
    suspend fun erasePasswords() = appDao.erasePasswords()

    // 대여
    fun getRentalsFlow(schoolId: String): Flow<List<RentalEntity>> = appDao.getRentalsFlow(schoolId)
    /** 대여 기록과 빌려준 개수(rented)를 한 번에 바꿉니다. 재고를 넘으면 서버가 둘 다 거절하므로 결과를 기다립니다. */
    suspend fun rent(rental: RentalEntity) = moveStock(rental, 1, mapOf("rentals/${rental.schoolId}/${rental.id}" to rental))
    suspend fun returnRental(rental: RentalEntity, stockExists: Boolean) =
        moveStock(rental, if (stockExists) -1 else 0, mapOf("rentals/${rental.schoolId}/${rental.id}/status" to "반납완료"))
    private suspend fun moveStock(r: RentalEntity, by: Long, changes: Map<String, Any?>) {
        val stock = if (by == 0L) emptyMap() else mapOf("item_stocks/${r.schoolId}/${r.schoolId}-${r.item}/rented" to ServerValue.increment(by))
        Fb.root.updateChildren(changes + stock).awaitSaved()
    }
    suspend fun clearRentals(schoolId: String, ids: List<Long>, stocks: List<ItemStockEntity>) {
        Fb.root.updateChildren(ids.associate { "rentals/$schoolId/$it" to null } + stocks.associate { "item_stocks/$schoolId/${it.id}/rented" to 0 }).awaitSaved()
    }

    fun getItemStocksFlow(schoolId: String): Flow<List<ItemStockEntity>> = appDao.getItemStocksFlow(schoolId)
    suspend fun insertItemStock(stock: ItemStockEntity) { appDao.insertItemStock(stock)
        // 빌려준 개수(rented)는 그대로 두고 나머지만 저장합니다.
        send("item_stocks/${stock.schoolId}/${stock.id}", mapOf("id" to stock.id, "schoolId" to stock.schoolId, "itemName" to stock.itemName, "totalQty" to stock.totalQty))
    }
    /** 새 물품만 넣습니다. 두 사람이 동시에 넣어도 하나만 되도록 서버가 확인합니다. */
    suspend fun addItemStock(stock: ItemStockEntity): Unit = suspendCancellableCoroutine { waiting ->
        Fb.root.child("item_stocks").child(stock.schoolId).child(stock.id).runTransaction(object : Transaction.Handler {
            override fun doTransaction(now: MutableData): Transaction.Result {
                if (now.value != null) return Transaction.abort()
                now.value = mapOf("id" to stock.id, "schoolId" to stock.schoolId, "itemName" to stock.itemName, "totalQty" to stock.totalQty)
                return Transaction.success(now)
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, result: DataSnapshot?) {
                if (!waiting.isActive) return
                if (committed) return waiting.resume(Unit)
                // 보낸 뒤에 끊기면 저장됐는지 알 수 없습니다. 거절된 것과 다르게 알립니다.
                val lost = error?.code == DatabaseError.DISCONNECTED || error?.code == DatabaseError.NETWORK_ERROR
                waiting.resumeWithException(if (lost) UserMessageException("연결이 끊겼어요. 물품이 저장됐는지 확인해 주세요.") else error?.toException() ?: DatabaseException("이미 있는 물품"))
            }
        }, false)
    }
    suspend fun deleteItemStock(stock: ItemStockEntity) { appDao.deleteItemStock(stock); remove("item_stocks", stock.schoolId, listOf(stock.id)) }

    // 건의: 작성자는 본인만 읽을 수 있는 suggestion_authors 에만 남깁니다.
    fun getSuggestionsFlow(schoolId: String): Flow<List<SuggestionEntity>> = appDao.getSuggestionsFlow(schoolId)
    suspend fun addSuggestion(s: SuggestionEntity, uid: String) {
        appDao.insertSuggestion(s)
        send("", mapOf("suggestion_authors/${s.schoolId}/$uid/${s.id}" to true, "suggestions/${s.schoolId}/${s.id}" to s))
    }
    suspend fun answerSuggestion(s: SuggestionEntity) {
        appDao.insertSuggestion(s)
        send("suggestions/${s.schoolId}/${s.id}", mapOf("status" to s.status, "comment" to s.comment))
    }
    suspend fun deleteSuggestion(s: SuggestionEntity) { appDao.deleteSuggestion(s); remove("suggestions", s.schoolId, listOf(s.id)) }
    suspend fun clearSuggestions(schoolId: String, ids: List<Long>) { appDao.clearSuggestions(schoolId); remove("suggestions", schoolId, ids) }

    // 명단·교복·출결
    /** 서버에 지금 있는 한 반의 하루 점검 기록(번호 → 기록 id). [path] 는 "uniform_checks" 나 "attendances", [classKey] 는 "1학년-1반". */
    suspend fun checksNow(path: String, schoolId: String, classKey: String, date: String): Map<String, Long> =
        Fb.root.child(path).child(schoolId).orderByChild("classKey").equalTo(classKey).get().awaitTask()!!.children
            // 예전 버전에서 같은 학생의 기록이 둘 생겼으면, 화면에 보이는 앞의 것을 고칩니다.
            .filter { it.str("date") == date }.reversed().mapNotNull { s -> s.key?.toLongOrNull()?.let { s.str("num") to it } }.toMap()
    fun getRosterNamesFlow(schoolId: String): Flow<List<RosterNameEntity>> = appDao.getRosterNamesFlow(schoolId)
    suspend fun insertRosterNames(names: List<RosterNameEntity>) {
        appDao.insertRosterNames(names)
        names.groupBy { it.schoolId }.forEach { (school, list) -> send("roster_names/$school", list.associateBy { it.id }) }
    }

    suspend fun removeRosterName(name: RosterNameEntity) = remove("roster_names", name.schoolId, listOf(name.id))

    /** 한 반의 명단을 통째로 바꾸고, 바꾸기 전 명단을 roster_backups 에 남깁니다. */
    suspend fun replaceRoster(schoolId: String, grade: String, classNum: String, oldIds: List<String>, before: List<String>, next: List<String>) {
        val key = "$grade-$classNum"
        val changes = mutableMapOf<String, Any?>()
        oldIds.forEach { changes["roster_names/$schoolId/$it"] = null }
        next.forEachIndexed { i, name ->
            val id = "$schoolId-$key-${i + 1}"
            if (name.isNotEmpty()) changes["roster_names/$schoolId/$id"] = RosterNameEntity(id, schoolId, grade, classNum, i + 1, name)
        }
        if (before.isNotEmpty()) changes["roster_backups/$schoolId/$key"] = mapOf(
            "schoolId" to schoolId, "grade" to grade, "classNum" to classNum, "names" to before.joinToString("\n"), "savedAt" to System.currentTimeMillis())
        Fb.root.updateChildren(changes).awaitSaved()
    }

    fun getUniformChecksFlow(schoolId: String): Flow<List<UniformCheckEntity>> = appDao.getUniformChecksFlow(schoolId)
    suspend fun insertUniformChecks(checks: List<UniformCheckEntity>) {
        appDao.insertUniformChecks(checks)
        checks.groupBy { it.schoolId }.forEach { (school, list) -> send("uniform_checks/$school", list.associateBy { it.id.toString() }) }
    }
    suspend fun clearUniformChecks(schoolId: String, ids: List<Long>) { appDao.clearUniformChecks(schoolId); remove("uniform_checks", schoolId, ids) }
    suspend fun deleteUniformCheck(schoolId: String, id: Long) { appDao.deleteUniformCheck(id); remove("uniform_checks", schoolId, listOf(id)) }

    fun getAttendancesFlow(schoolId: String): Flow<List<AttendanceEntity>> = appDao.getAttendancesFlow(schoolId)
    suspend fun insertAttendances(list: List<AttendanceEntity>) {
        appDao.insertAttendances(list)
        list.groupBy { it.schoolId }.forEach { (school, rows) -> send("attendances/$school", rows.associateBy { it.id.toString() }) }
    }
    suspend fun clearAttendances(schoolId: String, ids: List<Long>) { appDao.clearAttendances(schoolId); remove("attendances", schoolId, ids) }
    suspend fun deleteAttendance(schoolId: String, id: Long) { appDao.deleteAttendance(id); remove("attendances", schoolId, listOf(id)) }

    // 상벌점
    fun getMeritLogsFlow(schoolId: String): Flow<List<MeritLogEntity>> = appDao.getMeritLogsFlow(schoolId)
    suspend fun insertMeritLog(log: MeritLogEntity) { appDao.insertMeritLog(log); put("merit_logs", log.schoolId, log.id, log) }
    /** 고친 사람과 때. 서버가 본인과 지금이 맞는지 확인합니다. */
    private fun editedBy(uid: String, name: String?) = mapOf("editedUid" to uid, "editedBy" to name, "editedAt" to ServerValue.TIMESTAMP)
    /** 칸만 바꿔 보냅니다. 그 사이 지워진 기록이면 서버가 거절해서 되살아나지 않습니다. */
    suspend fun editMeritLog(log: MeritLogEntity, uid: String) { appDao.insertMeritLog(log); send("merit_logs/${log.schoolId}/${log.id}", mapOf(
        "grade" to log.grade, "classNum" to log.classNum, "num" to log.num, "name" to log.name, "studentKey" to log.studentKey, "score" to log.score, "reason" to log.reason, "date" to log.date) + editedBy(uid, log.editedBy)) }
    suspend fun deleteMeritLog(log: MeritLogEntity) { appDao.deleteMeritLog(log); remove("merit_logs", log.schoolId, listOf(log.id)) }
    suspend fun clearMeritLogs(schoolId: String, ids: List<Long>) { appDao.clearMeritLogs(schoolId); remove("merit_logs", schoolId, ids) }

    // 청소
    fun getCleanZonesFlow(schoolId: String): Flow<List<CleanZoneEntity>> = appDao.getCleanZonesFlow(schoolId)
    suspend fun insertCleanZone(zone: CleanZoneEntity) { appDao.insertCleanZone(zone); put("clean_zones", zone.schoolId, zone.id, zone) }
    /** 담당만 보냅니다. 그 사이 다른 사람이 누른 완료 표시를 되돌리지 않습니다. */
    suspend fun setCleanAssignee(zone: CleanZoneEntity, assignee: String) { appDao.insertCleanZone(zone.copy(assignee = assignee)); send("clean_zones/${zone.schoolId}/${zone.id}", mapOf("assignee" to assignee)) }
    suspend fun setCleanZonesDone(zones: List<CleanZoneEntity>, doneDate: String) {
        zones.forEach { appDao.insertCleanZone(it.copy(doneDate = doneDate)) }
        zones.groupBy { it.schoolId }.forEach { (school, list) -> send("clean_zones/$school", list.associate { "${it.id}/doneDate" to doneDate }) }
    }
    suspend fun deleteCleanZone(zone: CleanZoneEntity) { appDao.deleteCleanZone(zone); remove("clean_zones", zone.schoolId, listOf(zone.id)) }

    // 학급비
    fun getFundsFlow(schoolId: String): Flow<List<FundEntity>> = appDao.getFundsFlow(schoolId)
    suspend fun insertFund(fund: FundEntity) { appDao.insertFund(fund); put("funds", fund.schoolId, fund.id, fund) }
    suspend fun editFund(fund: FundEntity, uid: String) { appDao.insertFund(fund); send("funds/${fund.schoolId}/${fund.id}", mapOf(
        "type" to fund.type, "title" to fund.title, "amount" to fund.amount, "memo" to fund.memo, "date" to fund.date) + editedBy(uid, fund.editedBy)) }
    suspend fun deleteFund(fund: FundEntity) { appDao.deleteFund(fund); remove("funds", fund.schoolId, listOf(fund.id)) }
    suspend fun clearFunds(schoolId: String, ids: List<Long>) { appDao.clearFunds(schoolId); remove("funds", schoolId, ids) }

    // 투표: 서버가 한 사람 한 표를 확인하므로 표 수를 직접 계산해 보내지 않고 1씩 더합니다.
    fun getVotesFlow(schoolId: String): Flow<List<VoteEntity>> = appDao.getVotesFlow(schoolId)
    suspend fun addVote(vote: VoteEntity) {
        appDao.insertVote(vote)
        put("votes", vote.schoolId, vote.id, mapOf(
            "id" to vote.id, "schoolId" to vote.schoolId, "question" to vote.question, "grade" to vote.grade, "classNum" to vote.classNum,
            "scope" to if (vote.grade.isEmpty()) "school" else "class",
            "status" to vote.status, "date" to vote.date, "optionsData" to vote.optionsData, "votersData" to "",
            "total" to 0, "tally" to (0..5).associate { "o$it" to 0 }
        ))
    }
    fun castVote(vote: VoteEntity, option: Int, uid: String) = send("votes/${vote.schoolId}/${vote.id}", mapOf(
        "tally/o$option" to ServerValue.increment(1), "total" to ServerValue.increment(1), "voters/$uid" to true
    ))
    suspend fun closeVote(vote: VoteEntity) {
        appDao.insertVote(vote.copy(status = "closed"))
        send("votes/${vote.schoolId}/${vote.id}", mapOf("status" to "closed"))
    }
    suspend fun deleteVote(vote: VoteEntity) { appDao.deleteVote(vote); remove("votes", vote.schoolId, listOf(vote.id)) }

    // 분실물
    fun getLostItemsFlow(schoolId: String): Flow<List<LostItemEntity>> = appDao.getLostItemsFlow(schoolId)
    /** 목록에는 작은 사진만 두고, 큰 사진은 lost_photos 에 따로 두어 누를 때만 받습니다. */
    suspend fun addLostItem(item: LostItemEntity, fullPhoto: String) {
        appDao.insertLostItem(item)
        send("", mapOf<String, Any?>("lost_items/${item.schoolId}/${item.id}" to item) + if (item.hasPhoto) mapOf("lost_photos/${item.schoolId}/${item.id}" to fullPhoto) else emptyMap())
    }
    suspend fun lostPhoto(item: LostItemEntity): String? = Fb.root.child("lost_photos").child(item.schoolId).child(item.id.toString()).get().awaitTask()?.value as? String
    suspend fun claimLostItem(item: LostItemEntity) {
        appDao.insertLostItem(item)
        send("lost_items/${item.schoolId}/${item.id}", mapOf("status" to item.status, "claimant" to item.claimant))
    }
    suspend fun deleteLostItem(item: LostItemEntity) { appDao.deleteLostItem(item); removeLost(item.schoolId, listOf(item.id)) }
    suspend fun clearLostItems(schoolId: String, ids: List<Long>) { appDao.clearLostItems(schoolId); removeLost(schoolId, ids) }
    private fun removeLost(schoolId: String, ids: List<Long>) = send("", ids.flatMap { listOf("lost_items/$schoolId/$it" to null, "lost_photos/$schoolId/$it" to null) }.toMap())

    // 오답노트: 본인만 읽습니다.
    fun getWrongAnswersFlow(schoolId: String): Flow<List<WrongAnswerEntity>> = appDao.getWrongAnswersFlow(schoolId)
    suspend fun insertWrongAnswer(item: WrongAnswerEntity) { appDao.insertWrongAnswer(item); put("wrong_answers", item.schoolId, item.id, item) }
    suspend fun deleteWrongAnswer(item: WrongAnswerEntity) { appDao.deleteWrongAnswer(item); remove("wrong_answers", item.schoolId, listOf(item.id)) }

    // 질문: 비공개 질문은 서버로 보내지 않고 이 폰에만 둡니다.
    fun getQuestionsFlow(schoolId: String): Flow<List<QuestionEntity>> = appDao.getQuestionsFlow(schoolId)
    suspend fun insertQuestion(q: QuestionEntity) {
        appDao.insertQuestion(q)
        if (q.isPublic) put("questions", q.schoolId, q.id, mapOf(
            "id" to q.id, "schoolId" to q.schoolId, "authorUid" to q.authorUid, "authorName" to q.authorName, "subject" to q.subject,
            "level" to q.level, "title" to q.title, "content" to q.content, "status" to q.status, "date" to q.date, "answersData" to "", "isPublic" to true
        ))
    }
    fun addAnswer(q: QuestionEntity, by: UserEntity, text: String, date: String) {
        val id = Fb.root.push().key ?: return
        send("questions/${q.schoolId}/${q.id}/answers", mapOf(id to mapOf("uid" to by.uid, "name" to by.displayName, "role" to by.role, "text" to text.take(8000), "date" to date)))
    }
    suspend fun deleteQuestion(q: QuestionEntity) { appDao.deleteQuestion(q); if (q.isPublic) remove("questions", q.schoolId, listOf(q.id)) }

    // 모둠 프로젝트
    fun getProjectGroupsFlow(schoolId: String): Flow<List<ProjectGroupEntity>> = appDao.getProjectGroupsFlow(schoolId)
    suspend fun addProjectGroup(g: ProjectGroupEntity, ownerUid: String) {
        appDao.insertProjectGroup(g)
        put("project_groups", g.schoolId, g.id, mapOf(
            "id" to g.id, "schoolId" to g.schoolId, "title" to g.title, "subject" to g.subject, "dueDate" to g.dueDate,
            "membersData" to g.membersData, "status" to g.status, "createdAt" to g.createdAt, "ownerUid" to ownerUid
        ))
    }
    /** 할 일·자료·평가도 함께 지워 주인 없는 기록이 남지 않게 합니다. */
    suspend fun deleteProjectGroup(g: ProjectGroupEntity, children: Map<String, List<Any>>) {
        appDao.deleteProjectGroup(g)
        send("", mapOf<String, Any?>("project_groups/${g.schoolId}/${g.id}" to null) +
            children.flatMap { (name, ids) -> ids.map { "$name/${g.schoolId}/$it" to null } })
    }
    fun requestJoin(g: ProjectGroupEntity, uid: String, name: String?) = send("project_groups/${g.schoolId}/${g.id}/joinRequests", mapOf(uid to name))
    fun answerJoin(g: ProjectGroupEntity, uid: String, name: String?) {
        val names = g.membersData.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val accepted = if (name == null) emptyMap() else mapOf("memberUids/$uid" to name, "membersData" to (names + name).distinct().joinToString(", "))
        send("project_groups/${g.schoolId}/${g.id}", mapOf<String, Any?>("joinRequests/$uid" to null) + accepted)
    }
    fun removeProjectMember(g: ProjectGroupEntity, uid: String) = send("project_groups/${g.schoolId}/${g.id}/memberUids", mapOf(uid to null))

    fun getProjectTasksFlow(schoolId: String): Flow<List<ProjectTaskEntity>> = appDao.getProjectTasksFlow(schoolId)
    suspend fun insertProjectTask(task: ProjectTaskEntity) { appDao.insertProjectTask(task); put("project_tasks", task.schoolId, task.id, mapOf(
        "id" to task.id, "gid" to "${task.projectId}", "projectId" to task.projectId, "schoolId" to task.schoolId, "taskName" to task.taskName, "assigneeName" to task.assigneeName,
        "roleCategory" to task.roleCategory, "dueDate" to task.dueDate, "status" to task.status, "contributionWeight" to task.contributionWeight, "createdBy" to task.createdBy.ifEmpty { null })) }
    suspend fun setTaskStatus(task: ProjectTaskEntity) { appDao.insertProjectTask(task); send("project_tasks/${task.schoolId}/${task.id}", mapOf("status" to task.status)) }
    suspend fun deleteProjectTask(task: ProjectTaskEntity) { appDao.deleteProjectTask(task); remove("project_tasks", task.schoolId, listOf(task.id)) }

    fun getProjectResourcesFlow(schoolId: String): Flow<List<ProjectResourceEntity>> = appDao.getProjectResourcesFlow(schoolId)
    suspend fun insertProjectResource(r: ProjectResourceEntity) { appDao.insertProjectResource(r); put("project_resources", r.schoolId, r.id, mapOf(
        "id" to r.id, "gid" to "${r.projectId}", "projectId" to r.projectId, "schoolId" to r.schoolId, "uploaderName" to r.uploaderName, "title" to r.title,
        "linkOrContent" to r.linkOrContent, "resourceType" to r.resourceType, "date" to r.date)) }
    suspend fun deleteProjectResource(r: ProjectResourceEntity) { appDao.deleteProjectResource(r); remove("project_resources", r.schoolId, listOf(r.id)) }

    fun getProjectEvaluationsFlow(schoolId: String): Flow<List<ProjectEvaluationEntity>> = appDao.getProjectEvaluationsFlow(schoolId)
    /** 한 사람이 팀원마다 하나만 남기도록 번호를 정합니다. 서버도 같은 번호인지 확인합니다. */
    suspend fun saveProjectEvaluation(e: ProjectEvaluationEntity) { Fb.root.child("project_evaluations").child(e.schoolId).child(e.id).setValue(mapOf(
        "gid" to "${e.projectId}", "projectId" to e.projectId, "schoolId" to e.schoolId, "evaluatorUid" to e.evaluatorUid, "evaluatorName" to e.evaluatorName, "targetMemberName" to e.targetMemberName,
        "responsibilityScore" to e.responsibilityScore, "qualityScore" to e.qualityScore, "collaborationScore" to e.collaborationScore, "comment" to e.comment, "date" to e.date)).awaitSaved() }

    // 자리 배치: 반마다 한 벌만 저장합니다. 지울 때는 null 을 보냅니다.
    suspend fun saveSeats(schoolId: String, classKey: String, seats: SeatPlan?) {
        Fb.root.child("seats").child(schoolId).child(classKey).setValue(seats?.let {
            mapOf("schoolId" to schoolId, "names" to it.names.joinToString("\n"), "cols" to it.cols, "savedAt" to System.currentTimeMillis())
        }).awaitSaved()
    }
    fun seatsFlow(schoolId: String, classKey: String): Flow<SeatPlan?> = values(Fb.root.child("seats").child(schoolId).child(classKey)).map { s ->
        if (s.exists()) SeatPlan(s.str("names").split("\n"), s.int("cols", 5).coerceIn(1, 10)) else null
    }

    // 공지사항: 고정한 것을 먼저, 그다음 새것부터 보여 줍니다. 웹의 byNotice(pages.js)와 같습니다.
    suspend fun saveNotice(schoolId: String, n: Notice) {
        Fb.root.child("notices").child(schoolId).child(n.id.toString()).setValue(
            mapOf("id" to n.id, "schoolId" to schoolId, "title" to n.title, "content" to n.content, "pinned" to n.pinned, "authorName" to n.authorName, "date" to n.date)
        ).awaitSaved()
    }
    suspend fun deleteNotice(schoolId: String, id: Long) { Fb.root.child("notices").child(schoolId).child(id.toString()).removeValue().awaitSaved() }
    fun noticesFlow(schoolId: String): Flow<List<Notice>> = values(Fb.root.child("notices").child(schoolId)).map { s ->
        s.children.mapNotNull { c -> c.key?.toLongOrNull()?.let { Notice(it, c.str("title"), c.str("content"), c.child("pinned").value == true, c.str("authorName"), c.str("date")) } }
            .sortedWith(compareByDescending<Notice> { it.pinned }.thenByDescending { it.id })
    }

    // 내 기록: 번호와 이름은 학생이 고칠 수 있으므로, 교사가 확인해 준 기록만 서버가 보여 줍니다.
    private fun recordAccess(schoolId: String) = Fb.root.child("record_access").child(schoolId)
    /** 회원 번호(uid) → 열어 준 기록. null 이면 닫습니다. */
    suspend fun setRecordAccess(schoolId: String, changes: Map<String, String?>) { recordAccess(schoolId).updateChildren(changes).awaitSaved() }
    fun recordAccessFlow(schoolId: String): Flow<Map<String, String>> = values(recordAccess(schoolId)).map { s -> s.children.associate { it.key!! to it.value.toString() } }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun myRecordsFlow(schoolId: String, uid: String): Flow<MyRecords> = values(recordAccess(schoolId).child(uid)).flatMapLatest { access ->
        val owner = access.value as? String ?: return@flatMapLatest flowOf(MyRecords("", emptyList(), emptyList()))
        fun mine(path: String) = values(Fb.root.child(path).child(schoolId).orderByChild("studentKey").equalTo(owner))
        combine(mine("merit_logs"), mine("attendances")) { merits, days ->
            MyRecords(owner,
                merits.children.mapNotNull { s -> s.key?.toLongOrNull()?.let { MeritLogEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.int("score"), s.str("reason"), s.str("date")) } }.sortedByDescending { it.id },
                days.children.mapNotNull { s -> s.key?.toLongOrNull()?.let { AttendanceEntity(it, schoolId, s.str("grade"), s.str("classNum"), s.str("num"), s.str("name"), s.str("status"), s.str("date")) } }.sortedByDescending { it.date })
        }.catch { Log.w(TAG, "앞서 열린 기록이 닫힘", it) } // 교사가 기록을 바꾸면 앞의 조회만 끊기므로, 새 값을 계속 기다립니다.
    }

    // 숙제·시험 일정: 한 반과 학교 전체의 일정을 날짜 순서로 함께 읽습니다.
    private fun schedules(schoolId: String, key: String) = Fb.root.child("schedules").child(schoolId).child(key)
    suspend fun saveSchedule(schoolId: String, s: Schedule) {
        schedules(schoolId, s.key).child(s.id.toString()).setValue(
            mapOf("id" to s.id, "schoolId" to schoolId, "kind" to s.kind, "title" to s.title, "memo" to s.memo, "date" to s.date, "authorName" to s.authorName)
        ).awaitSaved()
    }
    suspend fun deleteSchedule(schoolId: String, s: Schedule) { schedules(schoolId, s.key).child(s.id.toString()).removeValue().awaitSaved() }
    fun schedulesFlow(schoolId: String, classKey: String): Flow<List<Schedule>> {
        fun one(key: String) = values(schedules(schoolId, key)).map { all ->
            all.children.mapNotNull { c -> c.key?.toLongOrNull()?.let { Schedule(it, key, c.str("kind"), c.str("title"), c.str("memo"), c.str("date"), c.str("authorName")) } }
        }
        return combine(one(Schedule.WHOLE_SCHOOL), one(classKey)) { a, b -> (a + b).sortedWith(compareBy({ it.date }, { it.id })) }
    }

    // 시간표
    fun getTimetableFlow(schoolId: String, grade: String, classNum: String): Flow<List<TimetableEntity>> = appDao.getTimetableFlow(schoolId, grade, classNum)
    suspend fun insertTimetables(list: List<TimetableEntity>) {
        appDao.insertTimetables(list)
        list.groupBy { it.schoolId }.forEach { (school, rows) -> send("timetables/$school", rows.associateBy { it.id }) }
    }

    /** 서버에 지금 저장된 한 반의 과목("월-1" → 과목). 휴대폰에 아직 덜 받았을 수 있어 서버에서 바로 읽습니다. */
    suspend fun subjectsNow(schoolId: String, grade: String, classNum: String): Map<String, String> =
        Fb.root.child("timetables").child(schoolId).get().awaitTask()!!.children.filter { it.str("grade") == grade && it.str("classNum") == classNum }
            .associate { "${it.str("dayOfWeek")}-${it.child("period").value}" to it.str("subject") }

    suspend fun deleteTimetable(entry: TimetableEntity) { appDao.deleteTimetable(entry); remove("timetables", entry.schoolId, listOf(entry.id)) }

    private companion object { const val TAG = "RealtimeDBSync" }
}
