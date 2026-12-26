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

    private fun entry(
        id: String,
        title: String,
        day: Int,
        first: Int,
        last: Int,
        weeks: Set<Int>,
        room: String = "北楼 101",
    ) = ScheduleEntry(
        id = id,
        title = title,
        teacher = "教师",
        room = room,
        day = day,
        first = first,
        last = last,
        weeks = weeks,
        time = "08:00 – 09:35",
        colorSeed = title,
    )

    @Test fun overviewUsesExactPeriodsAndMergesDisjointWeekRanges() {
        val merged = overviewBlocks(
            listOf(
                entry("a1", "高等数学", 1, 1, 2, (1..8).toSet()),
                entry("a2", "高等数学", 1, 1, 2, (10..16).toSet()),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals(1, merged.single().entry.first)
        assertEquals(2, merged.single().entry.last)
        assertEquals((1..8).toSet() + (10..16).toSet(), merged.single().entry.weeks)
        assertEquals(1, merged.single().lanes)
    }

    @Test fun overviewKeepsExactPeriodsAndUsesLanesForOverlaps() {
        val blocks = overviewBlocks(
            listOf(
                entry("a", "课程A", 1, 1, 2, setOf(1)),
                entry("b", "课程B", 1, 3, 4, setOf(1)),
                entry("c", "课程C", 1, 1, 4, setOf(1)),
            ),
        )
        assertEquals(3, blocks.size)
        assertTrue(blocks.all { it.lanes == 2 })
        val a = blocks.single { it.entry.id == "a" }
        val b = blocks.single { it.entry.id == "b" }
        val c = blocks.single { it.entry.id == "c" }
        assertEquals(0, a.lane)
        assertEquals(0, b.lane)
        assertEquals(1, c.lane)
        assertEquals(listOf(1 to 2, 1 to 4, 3 to 4), blocks.map { it.entry.first to it.entry.last })
    }

    @Test fun overviewMergesSameCourseAcrossRoomsAndTeachers() {
        val blocks = overviewBlocks(
            listOf(
                entry("m1", "高等数学", 2, 5, 6, (1..8).toSet(), "北楼 302").copy(teacher = "陈明"),
                entry("m2", "高等数学", 2, 5, 6, (7..16).toSet(), "南楼 206").copy(teacher = "林晓"),
            ),
        )
        assertEquals(1, blocks.size)
        val block = blocks.single()
        assertEquals(2, block.entry.day)
        assertEquals(5, block.entry.first)
        assertEquals(6, block.entry.last)
        assertEquals((1..16).toSet(), block.entry.weeks)
        assertEquals("北楼 302 / 南楼 206", block.entry.room)
        assertEquals("陈明 / 林晓", block.entry.teacher)
        assertEquals(0, block.lane)
        assertEquals(1, block.lanes)
    }

    @Test fun overviewKeepsSameCourseOnDifferentDaysSeparate() {
        val blocks = overviewBlocks(
            listOf(
                entry("d1", "高等数学", 1, 1, 2, setOf(1)),
                entry("d2", "高等数学", 2, 1, 2, setOf(1)),
            ),
        )
        assertEquals(2, blocks.size)
        assertEquals(listOf(1, 2), blocks.map { it.entry.day })
        assertTrue(blocks.all { it.lanes == 1 })
    }

    @Test fun overviewUsesFullWidthOutsideOverlappingPeriods() {
        val blocks = overviewBlocks(
            listOf(
                entry("a", "课程A", 1, 1, 2, setOf(1)),
                entry("b", "课程B", 1, 1, 2, setOf(2)),
                entry("c", "课程C", 1, 3, 4, setOf(1)),
            ),
        )
        assertEquals(listOf(2, 2, 1), blocks.map { it.lanes })
    }

    @Test fun overviewLanesOnlyCompeteWithinSameDay() {
        val blocks = overviewBlocks(
            listOf(
                entry("x", "课程A", 1, 1, 4, setOf(1)),
                entry("y", "课程B", 1, 1, 2, setOf(1)),
                entry("z", "课程C", 2, 1, 4, setOf(1)),
            ),
        )
        val dayOne = blocks.filter { it.entry.day == 1 }
        val dayTwo = blocks.filter { it.entry.day == 2 }
        assertEquals(2, dayOne.size)
        assertTrue(dayOne.all { it.lanes == 2 })
        assertEquals(1, dayTwo.size)
        assertEquals(1, dayTwo.single().lanes)
    }
}
