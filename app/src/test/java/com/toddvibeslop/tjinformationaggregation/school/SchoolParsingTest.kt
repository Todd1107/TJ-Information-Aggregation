package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.importer.SchoolPayloadParser
import com.toddvibeslop.tjinformationaggregation.school.importer.TimetableCsvParser
import com.toddvibeslop.tjinformationaggregation.school.importer.WeeksParser
import com.toddvibeslop.tjinformationaggregation.school.model.IssueSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolParsingTest {
    @Test fun weeksParserHandlesRangesListsAndParity() {
        assertEquals(listOf(1, 3, 5), WeeksParser.parse("1-5单", 16))
        assertEquals(listOf(2, 4, 6), WeeksParser.parse("2-6双", 16))
        assertEquals(listOf(1, 2, 3, 5, 8), WeeksParser.parse("1-3, 5，8", 16))
        assertEquals("第 1–3、5、8 周", WeeksParser.format(listOf(1, 2, 3, 5, 8)))
    }

    @Test fun csvHandoffSampleParsesOddEvenAndDeduplicates() {
        val csv = """
            课程号,课程名,教师,星期,起节,止节,周次,地点
            DEMO01,示例数学,教师甲,1,1,2,1-5单,教室A
            DEMO01,示例数学,教师甲,1,1,2,1-5单,教室A
            DEMO01,示例数学,教师甲,3,5,6,2-6双,教室B
        """.trimIndent()
        val result = TimetableCsvParser.parse(csv)
        assertFalse(result.hasErrors)
        val draft = result.value
        assertNotNull(draft)
        assertEquals(1, draft!!.courses.size)
        assertEquals(2, draft.meetings.size)
        assertEquals(listOf(1, 3, 5), draft.meetings[0].weeks)
        assertEquals(listOf(2, 4, 6), draft.meetings[1].weeks)
    }

    @Test fun csvHonoursQuotesAndCommasInsideFields() {
        val csv = """
            课程号,课程名,教师,星期,起节,止节,周次,地点
            DEMO02,"示例,课程",教师乙,2,3,4,"1-2,5",教室C
        """.trimIndent()
        val result = TimetableCsvParser.parse(csv)
        assertFalse(result.hasErrors)
        assertEquals("示例,课程", result.value!!.courses.single().name)
        assertEquals(listOf(1, 2, 5), result.value!!.meetings.single().weeks)
    }

    @Test fun csvRejectsBadRowsHtmlAndMissingColumns() {
        val badRows = """
            课程号,课程名,教师,星期,起节,止节,周次,地点
            BAD1,越界星期,教师甲,8,1,2,1-16,教室A
            BAD2,倒置节次,教师甲,2,5,3,1-16,教室A
            BAD3,未知周次,教师甲,3,1,2,1-20,教室A
        """.trimIndent()
        val result = TimetableCsvParser.parse(badRows)
        assertTrue(result.hasErrors)
        assertTrue(result.issues.any { it.code == "INVALID_DAY" })
        assertTrue(result.issues.any { it.code == "INVALID_PERIOD_RANGE" })
        assertTrue(result.issues.any { it.code == "INVALID_WEEKS" })
        assertEquals("NOT_CSV", TimetableCsvParser.parse("<html>统一身份认证</html>").issues.first().code)
        assertEquals(
            "MISSING_COLUMNS",
            TimetableCsvParser.parse("课程号,课程名\nA,测试").issues.first().code,
        )
        assertEquals("EMPTY_FILE", TimetableCsvParser.parse("  ").issues.first().code)
    }

    @Test fun csvKeepsBothSidesOfConflictAndFlagsIt() {
        val csv = """
            课程号,课程名,教师,星期,起节,止节,周次,地点
            DEMO01,示例数学,教师甲,1,1,2,1-4,教室A
            DEMO02,示例物理,教师乙,1,2,3,3-6,教室B
        """.trimIndent()
        val result = TimetableCsvParser.parse(csv)
        assertFalse(result.hasErrors)
        assertEquals(2, result.value!!.courses.size)
        assertEquals(2, result.value!!.meetings.size)
        val warning = result.issues.single { it.code == "TIME_CONFLICT" }
        assertEquals(IssueSeverity.WARNING, warning.severity)
        assertTrue(warning.message.contains("第 3–4 周"))
    }

    @Test fun timetablePayloadAcceptsCompleteSyntheticData() {
        val result = SchoolPayloadParser.parseTimetable(SchoolTestFixtures.timetableJson())
        assertFalse(result.errors.toString(), result.hasErrors)
        val draft = result.value!!
        assertEquals(2, draft.courses.size)
        assertEquals(3, draft.meetings.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), draft.meetings.last().weeks)
    }

    @Test fun timetablePayloadRejectsIncompleteTermAndInvalidWeek() {
        val incomplete = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(complete = false),
        )
        assertTrue(incomplete.hasErrors)
        assertTrue(incomplete.issues.any { it.code == "INCOMPLETE_DATA" })

        val wrongTerm = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(termName = "2025-2026学年第1学期"),
        )
        assertTrue(wrongTerm.issues.any { it.code == "TERM_MISMATCH" })

        val invalidWeek = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(invalidWeek = true),
        )
        assertTrue(invalidWeek.issues.any { it.code == "INVALID_WEEKS" })
    }

    @Test fun timetablePayloadKeepsConflictingMeetingsAsWarning() {
        val result = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(conflicting = true),
        )
        assertFalse(result.hasErrors)
        assertEquals(3, result.value!!.meetings.size)
        assertTrue(result.issues.any { it.code == "TIME_CONFLICT" })
    }

    @Test fun examPayloadKeepsOnlyStructuredDatedRows() {
        val result = SchoolPayloadParser.parseExams(SchoolTestFixtures.examJson())
        assertFalse(result.errors.toString(), result.hasErrors)
        val draft = result.value!!
        assertEquals(2, draft.exams.size)
        assertEquals(1, draft.skippedUndated)
        assertEquals("期末考试", draft.examType)
        assertEquals("2027-01-04T08:00", draft.exams.first().startAt)
        assertEquals("2027-01-04T10:00", draft.exams.first().endAt)
    }

    @Test fun examPayloadRejectsMismatchedWeekdayOrTerm() {
        val badWeekday = SchoolPayloadParser.parseExams(
            SchoolTestFixtures.examJson(invalidWeekday = true),
        )
        assertTrue(badWeekday.issues.any { it.code == "EXAM_WEEKDAY_MISMATCH" })
        val wrongTerm = SchoolPayloadParser.parseExams(
            SchoolTestFixtures.examJson(termName = "2025-2026学年第1学期"),
        )
        assertTrue(wrongTerm.issues.any { it.code == "TERM_MISMATCH" })
    }
}
