package com.example.data

/** 급식 한 끼. 웹의 neis.js 와 같은 규칙으로 읽습니다. */
data class Meal(val type: String, val dishes: List<Dish>)

/** 음식 하나와 교육청 자료에 적힌 알레르기 식품 */
data class Dish(val name: String, val allergies: List<String>)

/** 학교 급식의 알레르기 번호(1~19). 교육부 NEIS 급식식단정보의 번호와 같습니다. */
private val ALLERGIES = listOf(
    "난류(달걀)", "우유", "메밀", "땅콩", "대두(콩)", "밀", "고등어", "게", "새우", "돼지고기", "복숭아", "토마토",
    "아황산류", "호두", "닭고기", "쇠고기", "오징어", "조개류(굴·전복·홍합 포함)", "잣"
)
private val NUMBERS = Regex("""\s*\(([\d.,\s]+)\)""")
private val LINE = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)

/** "제육볶음 (5.6.10)"을 이름과 알레르기로 나눕니다. 모르는 번호가 섞인 괄호는 지우지 않고 그대로 보여줍니다. */
fun readDishes(text: String): List<Dish> = text.split(LINE).map { line ->
    val found = sortedSetOf<Int>()
    val name = NUMBERS.replace(line) { m ->
        val codes = Regex("\\d+").findAll(m.groupValues[1]).map { it.value.toIntOrNull() ?: 0 }.toList()
        if (codes.isNotEmpty() && codes.all { it in 1..ALLERGIES.size }) { found += codes; "" } else m.value
    }.trim().ifEmpty { line.trim() }
    Dish(name, found.map { ALLERGIES[it - 1] })
}.filter { it.name.isNotEmpty() }
