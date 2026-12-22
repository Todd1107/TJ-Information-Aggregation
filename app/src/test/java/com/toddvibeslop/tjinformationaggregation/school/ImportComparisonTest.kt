package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.importer.ImportComparison
import com.toddvibeslop.tjinformationaggregation.school.importer.SchoolPayloadParser
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportComparisonTest {
    private fun timetable(codes: List<String> = listOf(SchoolTestFixtures.FIRST, SchoolTestFixtures.SECOND), conflicting: Boolean = false): TimetableSnapshot {
        val draft = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(courseCodes = codes, conflicting = conflicting),
        ).value!!
        return TimetableSnapshot(SchoolTestFixtures.term, draft.courses, draft.meetings, 1L)
    }

    private fun exams(includeSecond: Boolean = true): ExamSnapshot {
        val draft = SchoolPayloadParser.parseExams(
            SchoolTestFixtures.examJson(includeUndated = false, includeSecondDated = includeSecond),
        ).value!!
        return ExamSnapshot(SchoolTestFixtures.term, draft.exams, 1L, draft.examType)
    }

    @Test fun firstImportIsOnlyAdditionsAndNeedsNoPreview() {
        val diff = ImportComparison.compareTimetable(null, timetable())
        assertFalse(diff.unchanged)
        assertFalse(diff.requiresConfirmation)
        assertEquals(2, diff.addedCourses.size)
        assertEquals(3, diff.addedMeetings)
        assertEquals(0, diff.removedMeetings)
    }

    @Test fun identicalTimetableIsUnchanged() {
        val current = timetable()
        val diff = ImportComparison.compareTimetable(current, current)
        assertTrue(diff.unchanged)
        assertFalse(diff.requiresConfirmation)
    }

    @Test fun addingOnlyNewCourseAutoCommitsButRemovalNeedsPreview() {
        val old = timetable(listOf(SchoolTestFixtures.FIRST))
        val added = timetable(listOf(SchoolTestFixtures.FIRST, SchoolTestFixtures.SECOND))
        val addDiff = ImportComparison.compareTimetable(old, added)
        assertEquals(listOf(SchoolTestFixtures.SECOND), addDiff.addedCourses)
        assertFalse(addDiff.requiresConfirmation)

        val removeDiff = ImportComparison.compareTimetable(added, old)
        assertEquals(listOf(SchoolTestFixtures.SECOND), removeDiff.removedCourses)
        assertTrue(removeDiff.removedMeetings > 0)
        assertTrue(removeDiff.requiresConfirmation)
    }

    @Test fun changedMetadataNeedsPreview() {
        val old = timetable()
        val changed = old.copy(courses = old.courses.map {
            if (it.code == SchoolTestFixtures.FIRST) it.copy(name = "改名后的课程") else it
        })
        val diff = ImportComparison.compareTimetable(old, changed)
        assertEquals(listOf(SchoolTestFixtures.FIRST), diff.changedCourses)
        assertTrue(diff.requiresConfirmation)
    }

    @Test fun conflictsAreDetectedAndForcePreview() {
        val conflict = timetable(conflicting = true)
        val diff = ImportComparison.compareTimetable(null, conflict)
        assertEquals(1, diff.conflicts.size)
        assertEquals((1..16).toList(), diff.conflicts.single().weeks)
        assertTrue(diff.requiresConfirmation)
    }

    @Test fun examComparisonDistinguishesAddRemoveAndUnchanged() {
        val both = exams(includeSecond = true)
        val one = exams(includeSecond = false)
        val first = ImportComparison.compareExams(null, both)
        assertEquals(2, first.added)
        assertFalse(first.requiresConfirmation)
        assertTrue(ImportComparison.compareExams(both, both).unchanged)
        val removed = ImportComparison.compareExams(both, one)
        assertEquals(1, removed.removed)
        assertTrue(removed.requiresConfirmation)
    }
}
