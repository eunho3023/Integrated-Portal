package com.example.data

// 엑셀에 붙여 넣으면 칸이 나뉘는 표입니다. 웹의 excel(ui.js)과 *Rows(pages.js)와 같습니다.

/** 칸은 탭으로 나눕니다. 글이 수식 기호로 시작하면 엑셀이 계산하지 않도록 앞에 한 칸을 띄웁니다. */
fun excelText(rows: List<List<Any?>>): String = rows.joinToString("\n") { row ->
    row.joinToString("\t") { c ->
        if (c is Number) return@joinToString c.toString()
        val t = c?.toString().orEmpty().replace(Regex("\\s+"), " ").trim()
        val safe = if (t.isNotEmpty() && t[0] in "=+-@") " $t" else t
        if ('"' in safe) "\"${safe.replace("\"", "\"\"")}\"" else safe
    }
}

private fun number(text: String): Any = text.filter { it.isDigit() }.toIntOrNull() ?: text

/** 한 반의 한 달 출석. 학생마다 한 줄, 점검한 날마다 한 칸입니다. [month] 는 "2026-12" 입니다. */
fun attendanceRows(roster: List<Pair<Int, String>>, all: List<AttendanceEntity>, grade: String, classNum: String, month: String): List<List<Any?>> {
    val checks = all.filter { it.grade == grade && it.classNum == classNum && it.date.startsWith("$month-") }
    if (checks.isEmpty()) return emptyList()
    val days = checks.map { it.date }.distinct().sorted()
    val kinds = listOf("출석", "지각", "결석")
    val byStudent = checks.groupBy { it.num to it.name }
    // 명단에서 빠졌거나 이름이 바뀐 학생의 기록도 따로 한 줄로 남깁니다.
    val students = (roster.filter { it.second.isNotBlank() }.map { "${it.first}" to it.second } + byStudent.keys).distinct().sortedBy { it.first.toIntOrNull() ?: 0 }
    return listOf(listOf("학년", "반", "번호", "이름") + days + kinds) + students.map { s ->
        val mine = byStudent[s].orEmpty().associate { it.date to it.status }
        listOf(number(grade), number(classNum), number(s.first), s.second) + days.map { d -> mine[d].orEmpty() } + kinds.map { k -> mine.values.count { it == k } }
    }
}

fun meritRows(logs: List<MeritLogEntity>): List<List<Any?>> = if (logs.isEmpty()) emptyList() else
    listOf(listOf<Any?>("날짜", "학년", "반", "번호", "이름", "점수", "사유")) +
        logs.sortedWith(compareBy({ it.date }, { it.id })).map { listOf(it.date, number(it.grade), number(it.classNum), number(it.num), it.name, it.score, it.reason) }

fun fundRows(funds: List<FundEntity>): List<List<Any?>> {
    if (funds.isEmpty()) return emptyList()
    var left = 0L
    return listOf(listOf<Any?>("날짜", "항목", "수입", "지출", "잔액", "메모")) + funds.sortedWith(compareBy({ it.date }, { it.id })).map {
        val out = it.type == "지출"
        left += if (out) -it.amount.toLong() else it.amount.toLong()
        listOf(it.date, it.title, if (out) "" else it.amount, if (out) it.amount else "", left, it.memo)
    }
}
