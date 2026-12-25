package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val uid: String,
    val username: String,
    val displayName: String,
    val role: String, // student, leader, staff, teacher
    val schoolId: String,
    val createdAt: Long,
    val phoneNumber: String = "",
    val password: String = "",
    val grade: String = "1",
    val classNum: String = "1",
    val num: String = "1"
)

@Entity(tableName = "schools")
data class SchoolEntity(
    @PrimaryKey val schoolId: String,
    val name: String,
    val inviteCode: String,
    val createdAt: Long
)

@Entity(tableName = "rentals")
data class RentalEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val num: String,
    val name: String,
    val item: String,
    val rentDate: String,
    val returnDate: String,
    val status: String // 대여중, 반납완료
)

@Entity(tableName = "suggestions")
data class SuggestionEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val type: String, // 온라인, 오프라인
    val studentId: String,
    val content: String,
    val status: String, // 접수대기, 처리중, 완료
    val comment: String
)

@Entity(tableName = "roster_names")
data class RosterNameEntity(
    @PrimaryKey val id: String, // grade-class-num (e.g., "1학년-1반-5")
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val num: Int,
    val name: String
) {
    /** 반장이 자기 반만 찾아 읽을 때 쓰는 값. 서버에 함께 저장됩니다. */
    val classKey: String get() = "$grade-$classNum"
}

@Entity(tableName = "uniform_checks")
data class UniformCheckEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val num: String,
    val name: String,
    val status: String, // 착용, 미착용
    val date: String
) {
    /** 반장이 자기 반만 찾아 읽을 때 쓰는 값. 서버에 함께 저장됩니다. */
    val classKey: String get() = "$grade-$classNum"
}

@Entity(tableName = "attendances")
data class AttendanceEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val num: String,
    val name: String,
    val status: String, // 출석, 지각, 결석
    val date: String
) {
    /** 반장이 자기 반만 찾아 읽을 때 쓰는 값. 서버에 함께 저장됩니다. */
    val classKey: String get() = "$grade-$classNum"
    /** 학생이 자기 기록만 찾아 읽을 때 쓰는 값. 웹의 studentKey(pages.js)와 같습니다. */
    val studentKey: String get() = "$grade-$classNum-$num-$name"
}

@Entity(tableName = "merit_logs")
data class MeritLogEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val num: String,
    val name: String,
    val score: Int,
    val reason: String,
    val date: String,
    val editedBy: String? = null, // 마지막으로 고친 사람. 고친 적이 없으면 비어 있습니다.
    val editedAt: Long? = null
) {
    /** 학생이 자기 기록만 찾아 읽을 때 쓰는 값. 웹의 studentKey(pages.js)와 같습니다. */
    val studentKey: String get() = "$grade-$classNum-$num-$name"
}

@Entity(tableName = "clean_zones")
data class CleanZoneEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val zone: String,
    val assignee: String,
    val doneDate: String
)

@Entity(tableName = "funds")
data class FundEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val type: String, // 수입, 지출
    val title: String,
    val amount: Int,
    val memo: String,
    val date: String,
    val editedBy: String? = null,
    val editedAt: Long? = null
)

@Entity(tableName = "votes")
data class VoteEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val question: String,
    val grade: String,
    val classNum: String,
    val status: String, // open, closed
    val date: String,
    val optionsData: String, // Comma-separated OptionName::VoteCount
    val votersData: String // Comma-separated student ids
)

@Entity(tableName = "lost_items")
data class LostItemEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val name: String,
    val location: String,
    val date: String,
    val status: String, // 보관중, 찾아감
    val claimant: String,
    val photoBase64: String,
    val fileName: String,
    val fileDataBase64: String,
    val hasPhoto: Boolean = false // true 면 photoBase64 는 작은 사진이고 큰 사진은 lost_photos 에 있습니다.
)

@Entity(tableName = "item_stocks")
data class ItemStockEntity(
    @PrimaryKey val id: String, // schoolId-itemName
    val schoolId: String,
    val itemName: String,
    val totalQty: Int,
    val rented: Int = 0 // 서버가 세어 둔 빌려준 개수. 학생은 대여 기록 대신 이것만 봅니다.
)

@Entity(tableName = "invite_codes")
data class InviteCodeEntity(
    @PrimaryKey val inviteCode: String,
    val schoolId: String
)

/** 예전 버전이 AI 대신 저장한 고정 문구인지 봅니다. 진짜 분석이 아니므로 화면에 보여 주지 않습니다. 웹의 FAKE_AI(pages.js)와 같습니다. */
fun isFakeAi(text: String) = listOf("[Gemini AI 맞춤형 취약점 분석 리포트]", "[AI 생성 맞춤형 유사 연습 문제]", "[Gemini AI 튜터 멘토링 답변]").any { it in text }
fun realAi(text: String) = if (isFakeAi(text)) "" else text

@Entity(tableName = "wrong_answers")
data class WrongAnswerEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val studentUid: String,
    val studentName: String,
    val subject: String,
    val problemTitle: String,
    val problemDescription: String,
    val studentAnswer: String,
    val correctAnswer: String,
    val errorReason: String,
    val date: String,
    val aiAnalysis: String = "",
    val aiSimilarQuestion: String = ""
)

@Entity(tableName = "questions")
data class QuestionEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val authorUid: String,
    val authorName: String,
    val subject: String,
    val level: String, // 기초, 기본, 심화
    val title: String,
    val content: String,
    val status: String, // 답변대기, 답변완료
    val date: String,
    val answersData: String = "", // Serialized pipe/newline separated answers
    val isPublic: Boolean = true // 전체공개 여부 (true: 전체공개, false: 비공개 AI 전용)
)

@Entity(tableName = "project_groups")
data class ProjectGroupEntity(
    @PrimaryKey val id: Long,
    val schoolId: String,
    val title: String,
    val subject: String,
    val dueDate: String,
    val membersData: String, // Comma-separated member names
    val status: String = "진행중", // 진행중, 완료
    val createdAt: String
)

@Entity(tableName = "project_tasks")
data class ProjectTaskEntity(
    @PrimaryKey val id: Long,
    val projectId: Long,
    val schoolId: String,
    val taskName: String,
    val assigneeName: String,
    val roleCategory: String, // 총괄/리더, 자료조사, PPT제작, 발표, 보고서작성, 기타
    val dueDate: String,
    val status: String = "대기", // 대기, 진행중, 완료
    val contributionWeight: Int = 3, // 1~5
    val createdBy: String = "" // 만든 사람의 uid
)

@Entity(tableName = "project_resources")
data class ProjectResourceEntity(
    @PrimaryKey val id: Long,
    val projectId: Long,
    val schoolId: String,
    val uploaderName: String,
    val title: String,
    val linkOrContent: String,
    val resourceType: String, // 참고자료/링크, 보고서초안, 발표자료, 회의록
    val date: String
)

@Entity(tableName = "project_evaluations")
data class ProjectEvaluationEntity(
    @PrimaryKey val id: String, // "모둠_평가한 사람 uid_팀원 이름". 예전 기록은 숫자입니다.
    val projectId: Long,
    val schoolId: String,
    val evaluatorName: String,
    val targetMemberName: String,
    val responsibilityScore: Int, // 1~5
    val qualityScore: Int, // 1~5
    val collaborationScore: Int, // 1~5
    val comment: String,
    val date: String,
    val evaluatorUid: String = ""
)

@Entity(tableName = "timetables")
data class TimetableEntity(
    @PrimaryKey val id: String, // e.g. "schoolId-grade-classNum-day-period"
    val schoolId: String,
    val grade: String,
    val classNum: String,
    val dayOfWeek: String, // 월, 화, 수, 목, 금
    val period: Int, // 1~7교시
    val subject: String,
    val teacherName: String = "",
    val classroom: String = ""
)

/** 분실물 사진. [full] 은 누를 때만 받는 큰 사진, [small] 은 목록에 보이는 작은 사진입니다. */
class LostPhotoData(val full: String, val small: String)

/** 자기 평가는 빼고, 같은 사람이 같은 팀원을 여러 번 평가했으면 마지막 것만 셉니다. 웹의 fairEvals(pages.js)와 같습니다. */
fun fairEvals(all: List<ProjectEvaluationEntity>): List<ProjectEvaluationEntity> {
    fun at(e: ProjectEvaluationEntity) = if (e.evaluatorUid.isNotEmpty()) Long.MAX_VALUE else e.id.toLongOrNull() ?: 0L
    return all.filter { x ->
        x.evaluatorName != x.targetMemberName && (x.evaluatorUid.isNotEmpty() ||
            all.none { it.evaluatorName == x.evaluatorName && it.targetMemberName == x.targetMemberName && at(it) > at(x) })
    }
}
