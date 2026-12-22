package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.model.PeriodSlot
import com.toddvibeslop.tjinformationaggregation.school.model.Term

/**
 * Public, verified facts about the Tongji undergraduate teaching system.
 *
 * Sources: the user's 2026-12-22 handoff and a read-only inspection of the
 * desktop pages. These facts have not yet been verified inside Android WebView.
 */
object TongjiSchoolConfig {
    const val SOURCE_ID = "tongji"
    const val SCHOOL_NAME = "同济大学"
    const val ORIGIN = "https://1.tongji.edu.cn"
    const val LOGIN_ORIGIN = "https://iam.tongji.edu.cn"
    const val TIMETABLE_URL = "$ORIGIN/GraduateStudentTimeTable"
    const val EXAM_URL = "$ORIGIN/StuExamEnquiries"
    const val LOGIN_URL = "$LOGIN_ORIGIN/"

    val allowedNavigationHosts: Set<String> = setOf("1.tongji.edu.cn", "iam.tongji.edu.cn")
    val allowedExtractionUrls: Set<String> = setOf(TIMETABLE_URL, EXAM_URL)

    const val TERM_ID = "2026-2027-1"
    const val TERM_NAME = "2026-2027学年第1学期"
    const val TIME_ZONE_ID = "Asia/Shanghai"
    const val FIRST_MONDAY = "2026-09-14"
    const val TOTAL_WEEKS = 18
    const val TEACHING_FIRST_WEEK = 1
    const val TEACHING_LAST_WEEK = 16
    const val EXAM_FIRST_WEEK = 17
    const val EXAM_LAST_WEEK = 18

    val periods: List<PeriodSlot> = listOf(
        PeriodSlot(1, "08:00", "08:45"),
        PeriodSlot(2, "08:50", "09:35"),
        PeriodSlot(3, "10:00", "10:45"),
        PeriodSlot(4, "10:50", "11:35"),
        PeriodSlot(5, "13:30", "14:15"),
        PeriodSlot(6, "14:20", "15:05"),
        PeriodSlot(7, "15:30", "16:15"),
        PeriodSlot(8, "16:20", "17:05"),
        PeriodSlot(9, "18:30", "19:15"),
        PeriodSlot(10, "19:20", "20:05"),
        PeriodSlot(11, "20:10", "20:55"),
    )

    fun term(accountKey: String): Term = Term(
        id = TERM_ID,
        name = TERM_NAME,
        sourceId = SOURCE_ID,
        accountKey = accountKey,
        firstMonday = FIRST_MONDAY,
        totalWeeks = TOTAL_WEEKS,
        teachingFirstWeek = TEACHING_FIRST_WEEK,
        teachingLastWeek = TEACHING_LAST_WEEK,
        examFirstWeek = EXAM_FIRST_WEEK,
        examLastWeek = EXAM_LAST_WEEK,
        timeZoneId = TIME_ZONE_ID,
        periods = periods,
    )
}
