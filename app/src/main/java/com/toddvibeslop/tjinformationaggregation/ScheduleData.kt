package com.toddvibeslop.tjinformationaggregation

import java.time.DayOfWeek
import java.time.LocalDate

internal const val DEMO_WEEK = 8
internal const val WEEK_COUNT = 16

internal fun mondayOf(today: LocalDate, week: Int): LocalDate =
    today.with(DayOfWeek.MONDAY).plusWeeks((week - DEMO_WEEK).toLong())

internal val periods = listOf(
    "08:00" to "08:45", "08:50" to "09:35", "10:00" to "10:45", "10:50" to "11:35",
    "13:30" to "14:15", "14:20" to "15:05", "15:30" to "16:15", "16:20" to "17:05",
    "18:30" to "19:15", "19:20" to "20:05", "20:10" to "20:55", "21:00" to "21:45"
)

internal enum class Subject(val title: String, val teacher: String, val room: String) {
    Math("高等数学", "陈明", "北楼 302"),
    English("大学英语", "林晓", "南楼 206"),
    Physics("大学物理", "叶青", "北楼 105"),
    Code("程序设计", "周辰", "机房 402"),
    Sport("羽毛球", "沈宁", "体育馆"),
    Art("艺术鉴赏", "宋言", "艺楼 101"),
    Lab("物理实验", "叶青", "实验楼 305"),
    Data("数据结构", "赵远", "南楼 401"),
    City("城市设计", "许安", "西楼 208")
}

// Day, first period and last period are all one-based.
internal data class Lesson(
    val subject: Subject, val day: Int, val first: Int, val last: Int,
    val weeks: IntProgression = 1..WEEK_COUNT
) {
    val time get() = periods[first - 1].first + " – " + periods[last - 1].second
    val recurrence get() = when {
        weeks.step == 1 -> "第 1–16 周"
        weeks.first == 1 -> "第 1–15 周 · 单周"
        else -> "第 2–16 周 · 双周"
    }
}

private val odd = 1..WEEK_COUNT step 2
private val even = 2..WEEK_COUNT step 2
private val sample = listOf(
    Lesson(Subject.Math, 1, 1, 2), Lesson(Subject.Code, 1, 3, 4), Lesson(Subject.Sport, 1, 7, 8),
    Lesson(Subject.English, 2, 3, 4), Lesson(Subject.Physics, 2, 5, 6), Lesson(Subject.Art, 2, 9, 10, even),
    Lesson(Subject.Data, 3, 1, 2), Lesson(Subject.Math, 3, 5, 6), Lesson(Subject.Lab, 3, 7, 9, odd),
    Lesson(Subject.Physics, 4, 1, 2), Lesson(Subject.Code, 4, 5, 7), Lesson(Subject.Art, 4, 9, 10, odd),
    Lesson(Subject.Math, 5, 3, 4), Lesson(Subject.English, 5, 5, 6), Lesson(Subject.Data, 5, 7, 8),
    Lesson(Subject.Lab, 6, 2, 4, even), Lesson(Subject.City, 6, 6, 8, odd),
    Lesson(Subject.City, 7, 7, 8, even)
)

internal fun lessonsFor(week: Int) = sample.filter { week in it.weeks }
internal data class Occurrence(val lesson: Lesson, val week: Int, val date: LocalDate)
