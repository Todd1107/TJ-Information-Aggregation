package com.toddvibeslop.tjinformationaggregation

import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeSyncEntity
import com.toddvibeslop.tjinformationaggregation.school.data.*
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PhaseTwoTest {
    private val monday = LocalDate.of(2027, 2, 22)
    private val hit = SearchHit("Canvas", "工程数学", "Quiz 2", "补交", Instant.parse("2027-02-21T16:00:00Z").toEpochMilli())

    @Test fun searchCombinesAllWordsAndFilters() {
        assertTrue(hit.matches(" 数学  QUIZ 补交 ", "Canvas", "工程数学", monday, monday))
        assertFalse(hit.matches("quiz 考试", null, null, null, null))
        assertFalse(hit.matches("", "教务公告", null, null, null))
        assertFalse(hit.matches("", null, "物理", null, null))
    }

    @Test fun datesUseShanghaiMidnightAndExcludeUnknownDeadlinesOnlyWhenFiltering() {
        assertFalse(hit.matches("", null, null, null, monday.minusDays(1)))
        assertFalse(hit.matches("", null, null, monday.plusDays(1), null))
        val undated = hit.copy(date = null)
        assertTrue(undated.matches("", null, null, null, null))
        assertFalse(undated.matches("", null, null, monday, null))
    }

    @Test fun rulesNormalizeSeparatorsAndMatchAnyField() {
        assertEquals(listOf("Quiz", "补选", "考试"), parseRules(" Quiz,quiz，补选\n考试；、"))
        val row = NoticeEntity("a","b","c","d","数学","测验","补交","Quiz","李老师","",0,0,0,0,"",true,null)
        for (word in listOf("测验","补交","quiz","数学")) assertTrue(row.matchesAny(listOf("其他", word)))
        assertFalse(row.matchesAny(parseRules("， ；")))
        assertFalse(row.matchesAny(listOf("李老师")))
    }

    @Test fun healthSeparatesPartialSyncFromLoginFailure() {
        val sync = NoticeSyncEntity("a", "b", lastErrorCategory = "FEEDS_PARTIAL", lastErrorMessage = "日历暂未更新")
        val state = NoticesUiState(loading = false, connected = true, syncState = sync)
        assertTrue(canvasHealth(state).contains("部分更新"))
        assertTrue(canvasHealth(state).contains("日历暂未更新"))
        assertTrue(canvasHealth(state.copy(syncState = sync.copy(requiresReauth = true))).contains("重新验证"))
        assertTrue(canvasHealth(state.copy(connected = false)).startsWith("尚未连接"))
    }

    @Test fun semesterBoundsIncludeLastSundayOnly() {
        val term = manualTerm("test", 2026, 2, monday, 17, 2)
        assertEquals("2026-2027-2", term.id)
        assertEquals(18, term.examFirstWeek)
        assertEquals(19, term.examLastWeek)
        assertTrue(term.containsDate(monday))
        assertTrue(term.containsDate(monday.plusWeeks(19).minusDays(1)))
        assertFalse(term.containsDate(monday.minusDays(1)))
        assertFalse(term.containsDate(monday.plusWeeks(19)))
        assertNull(manualTerm("test", 2026, 2, monday, 17, 0).examFirstWeek)
    }

    @Test fun invalidSemesterCannotBeSaved() {
        for (date in listOf(monday.plusDays(1), monday.plusWeeks(53))) {
            assertTrue(runCatching { manualTerm("test", 2026, 2, date, 16, 2) }.isFailure)
        }
        assertTrue(runCatching { manualTerm("test", 2026, 2, monday, 0, 2) }.isFailure)
    }

    @Test fun repeatedArchivesKeepOlderMissingRecordsAndUpdateStatus() {
        val a = ArchiveRow("a","old","未完成","",1,true)
        val b = ArchiveRow("b","notice","","",2,false)
        val latest = a.copy(detail = "已完成")
        val merged = mergeArchive(listOf(a,b), listOf(latest))
        assertEquals(listOf(b, latest), merged)
        assertEquals(merged, mergeArchive(merged, listOf(latest)))
    }

    @Test fun largeArchiveKeepsUnicodeAcrossSQLiteRowBoundaries() {
        val text = "文".repeat(128 * 1024 - 1) + "📅".repeat(150000)
        val parts = archiveParts(text).toList()
        assertTrue(parts.size > 2)
        assertEquals(text, parts.joinToString("") { String(it.toByteArray()) })
    }

    @Test fun calendarUnderstandsVerticalTextAndIgnoresNextOpening() {
        val text = "2026~2027学年第一学期校历 本学期2026年9月14日开学2027年1月15日结束。" +
            "下学期2027年2月22日开学。第116周为理论教学周第1718周为考试周~~"
        assertEquals(CalendarDraft(2026, 1, LocalDate.of(2026,9,14),16,2), parseCalendar(text.toList().joinToString("\n")))
    }

    @Test fun calendarAcceptsNewSemestersAndDoesNotAssumeStandardWeekCounts() {
        val text = "2026—2027 学年第 2 学期校历 本学期2027年2月22日开学 第1～17周为教学周 第18至20周为考试周"
        assertEquals(CalendarDraft(2026, 2, monday,17,3), parseCalendar(text))
        assertNull(parseCalendar(text + "2025—2026学年第一学期校历"))
        assertNull(parseCalendar("课程表 2026年9月14日开学"))
    }

    @Test fun uncertainDatesAndWeekCountsRequireManualReview() {
        val title = "2026-2027学年第二学期校历"
        assertEquals(CalendarDraft(2026, 2, null, null, null), parseCalendar(title + "下学期2027年9月6日开学"))
        assertNull(parseCalendar(title + "2027年2月23日开学")?.monday)
        assertNull(parseCalendar(title + "2027年2月22日开学2027年3月5日结束第1-16周教学周第17-18周考试周")?.exams)
    }
}
