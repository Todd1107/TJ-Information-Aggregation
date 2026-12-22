package com.toddvibeslop.tjinformationaggregation

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ScheduleTest {
    @Test fun datesCrossYearBoundary() {
        val today = LocalDate.of(2026, 12, 22)
        assertEquals(LocalDate.of(2026, 12, 21), mondayOf(today, DEMO_WEEK))
        assertEquals(LocalDate.of(2027, 1, 1), mondayOf(today, DEMO_WEEK + 1).plusDays(4))
    }

    @Test fun alternatingWeeksChangeLabAndRespectGrid() {
        assertEquals(6, lessonsFor(8).single { it.subject == Subject.Lab }.day)
        assertEquals(3, lessonsFor(9).single { it.subject == Subject.Lab }.day)
        for (week in 1..WEEK_COUNT) {
            val occupied = mutableSetOf<Pair<Int, Int>>()
            for (lesson in lessonsFor(week)) {
                assertTrue(lesson.day in 1..7 && lesson.first in 1..lesson.last && lesson.last <= periods.size)
                for (period in lesson.first..lesson.last) assertTrue(occupied.add(lesson.day to period))
            }
        }
    }
}
