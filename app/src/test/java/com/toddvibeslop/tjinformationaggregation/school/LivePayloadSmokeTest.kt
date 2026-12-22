package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.importer.SchoolPayloadParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Optional local smoke check. Runs only when the two temporary payload paths are provided. */
class LivePayloadSmokeTest {
    @Test fun liveTimetablePassesKotlinValidation() {
        val path = System.getenv("TJ_LIVE_TIMETABLE") ?: return
        val parsed = SchoolPayloadParser.parseTimetable(
            File(path).readText(),
            SchoolTestFixtures.term,
        )
        assertFalse(parsed.errors.joinToString { it.message }, parsed.hasErrors)
        assertEquals(16, parsed.value!!.courses.size)
        assertEquals(23, parsed.value!!.meetings.size)
        assertEquals(emptyList<Any>(), parsed.issues)
    }

    @Test fun liveExamPassesKotlinValidationAndFiltersUndatedRows() {
        val path = System.getenv("TJ_LIVE_EXAM") ?: return
        val parsed = SchoolPayloadParser.parseExams(
            File(path).readText(),
            SchoolTestFixtures.term,
        )
        assertFalse(parsed.errors.joinToString { it.message }, parsed.hasErrors)
        assertEquals(4, parsed.value!!.exams.size)
        assertEquals(12, parsed.value!!.skippedUndated)
        assertEquals("期末考试", parsed.value!!.examType)
        assertEquals(emptyList<Any>(), parsed.issues)
    }
}
