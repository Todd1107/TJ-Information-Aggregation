package com.toddvibeslop.tjinformationaggregation.school

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object SchoolTestFixtures {
    const val FIRST = "TST101001"
    const val SECOND = "TST101002"
    val term = TongjiSchoolConfig.term("test-account")

    private data class FixtureCourse(val code: String, val name: String)
    private data class FixtureMeeting(
        val code: String,
        val name: String,
        val teacher: String,
        val room: String,
        val day: Int,
        val first: Int,
        val last: Int,
        val weeks: List<Int>,
    )

    private fun courseName(code: String): String = when (code) {
        FIRST -> "测试课程甲"
        SECOND -> "测试课程乙"
        else -> "测试课程$code"
    }

    fun timetableJson(
        courseCodes: List<String> = listOf(FIRST, SECOND),
        complete: Boolean = true,
        invalidWeek: Boolean = false,
        conflicting: Boolean = false,
        termName: String = term.name,
    ): String {
        val courses = courseCodes.map { FixtureCourse(it, courseName(it)) }
        val meetings = mutableListOf<FixtureMeeting>()
        if (FIRST in courseCodes) {
            meetings += FixtureMeeting(
                FIRST, courseName(FIRST), "教师甲", "教室A", 1, 1, 2,
                if (invalidWeek) listOf(17) else (1..16).toList(),
            )
            meetings += FixtureMeeting(
                FIRST, courseName(FIRST), "教师甲", "教室B", 3, 5, 6, listOf(2, 4, 6),
            )
        }
        if (SECOND in courseCodes) {
            meetings += if (conflicting) {
                FixtureMeeting(SECOND, courseName(SECOND), "教师乙", "教室C", 1, 2, 3, (1..16).toList())
            } else {
                FixtureMeeting(SECOND, courseName(SECOND), "教师乙", "教室C", 2, 3, 4, (1..8).toList())
            }
        }
        return buildJsonObject {
            put("schema", 1)
            put("kind", "timetable")
            put("complete", complete)
            put("term", termName)
            put("courses", buildJsonArray {
                courses.forEach { course ->
                    addJsonObject {
                        put("code", course.code)
                        put("name", course.name)
                        put("teachers", if (course.code == FIRST) "教师甲" else "教师乙")
                        put("requirement", "必修")
                        put("studyType", "正常修读")
                        put("assessment", "考试")
                        put("credits", JsonPrimitive(2.0))
                        put("note", "")
                        put("campus", "四平路校区")
                    }
                }
            })
            put("meetings", buildJsonArray {
                meetings.forEach { meeting ->
                    addJsonObject {
                        put("courseCode", meeting.code)
                        put("courseName", meeting.name)
                        put("teacher", meeting.teacher)
                        put("room", meeting.room)
                        put("day", meeting.day)
                        put("first", meeting.first)
                        put("last", meeting.last)
                        put("weeks", buildJsonArray { meeting.weeks.forEach { add(it) } })
                    }
                }
            })
            put("issues", buildJsonArray {})
            put("evidence", buildJsonObject {
                put("gridRows", 11)
                put("gridDays", 7)
                put("gridEntries", meetings.size)
                put("detailRows", courses.size + 1)
                put("weeklyDetailRows", courses.size)
                put("skippedNonWeekly", 1)
            })
        }.toString()
    }

    fun examJson(
        includeUndated: Boolean = true,
        includeSecondDated: Boolean = true,
        invalidWeekday: Boolean = false,
        termName: String = term.name,
    ): String {
        val rows = buildJsonArray {
            addJsonObject {
                put("index", 1)
                put("code", FIRST)
                put("name", courseName(FIRST))
                put("time", "2027-01-04 第17周 " + (if (invalidWeekday) "星期二" else "星期一") + " 08:00-10:00")
                put("location", "北101")
                put("status", "正常")
                put("note", "")
            }
            if (includeSecondDated) {
                addJsonObject {
                    put("index", 2)
                    put("code", SECOND)
                    put("name", courseName(SECOND))
                    put("time", "2027-01-07 第17周 星期四 10:30-12:30")
                    put("location", "南202")
                    put("status", "正常")
                    put("note", "")
                }
            }
            if (includeUndated) {
                addJsonObject {
                    put("index", 3)
                    put("code", "TST101003")
                    put("name", "仅备注提到日期的课程")
                    put("time", "")
                    put("location", "")
                    put("status", "")
                    put("note", "备注提到 2027-01-05，但结构化考试时间为空")
                }
            }
        }
        return buildJsonObject {
            put("schema", 1)
            put("kind", "exam")
            put("complete", true)
            put("term", termName)
            put("examType", "期末考试")
            put("total", if (includeSecondDated) (if (includeUndated) 3 else 2) else (if (includeUndated) 2 else 1))
            put("rows", rows)
            put("issues", buildJsonArray {})
        }.toString()
    }
}
