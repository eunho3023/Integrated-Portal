package com.example.data

import com.example.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 한 반의 요즘 학교 시간표. week 는 요일마다 1~7교시 과목이고, 과목이 정해지지 않은 교시는 비어 있습니다. */
data class SchoolWeek(val grade: String, val classNum: String, val from: String, val to: String, val week: Map<String, List<String>>)

/** 학사일정 하나. 방학처럼 이어지면 date 부터 end 까지입니다. rest 는 쉬는 날입니다. */
data class TermPlan(val title: String, val date: String, val end: String, val rest: Boolean, val grades: Set<Int>)

/** 학교 시간표와 학사일정. 나이스 인증키는 서버에만 있고, 정리하는 일도 서버(functions/api/neis.js)가 합니다. */
object Neis {
    private val url = if (BuildConfig.FIREBASE_EMULATOR) "http://10.0.2.2:8797/api/neis" else "https://school-note.pages.dev/api/neis"

    private suspend fun get(query: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL("$url?$query").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    /** 교육청에 올라온 시간표가 없으면 null 입니다. */
    suspend fun week(office: String, school: String, grade: String, classNum: String): SchoolWeek? {
        val j = get("kind=timetable&office=$office&school=$school&grade=$grade&class=$classNum")
        val week = j.optJSONObject("week") ?: return null
        return SchoolWeek(grade, classNum, j.getString("from"), j.getString("to"), week.keys().asSequence().associateWith { week.getJSONArray(it).strings() })
    }

    suspend fun plans(office: String, school: String): List<TermPlan> {
        val a = get("kind=schedule&office=$office&school=$school").getJSONArray("plans")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { p ->
            val grades = p.getJSONArray("grades")
            TermPlan(p.getString("title"), p.getString("date"), p.getString("end"), p.getBoolean("rest"), (0 until grades.length()).map { grades.getInt(it) }.toSet())
        }
    }
}
