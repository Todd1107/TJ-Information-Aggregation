package com.toddvibeslop.tjinformationaggregation

import com.toddvibeslop.tjinformationaggregation.school.importer.WeeksParser
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.Exam
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.Term
import java.time.LocalDate

internal data class ScheduleEntry(
    val id: String,
    val title: String,
    val teacher: String,
    val room: String,
    val day: Int,
    val first: Int,
    val last: Int,
    val weeks: Set<Int>,
    val time: String,
    val colorSeed: String,
    val note: String? = null,
) {
    val recurrence: String get() = WeeksParser.format(weeks)
}

internal data class ScheduleOccurrence(
    val entry: ScheduleEntry,
    val week: Int,
    val date: LocalDate,
)

internal data class ScheduleDisplay(
    val key: String,
    val termName: String,
    val isDemo: Boolean,
    val firstMonday: LocalDate,
    val totalWeeks: Int,
    val homeWeek: Int,
    val badge: String,
    val periods: List<Pair<String, String>>,
    val entries: List<ScheduleEntry>,
    val examWeeks: IntRange = IntRange.EMPTY,
    val examsByWeek: Map<Int, List<Exam>> = emptyMap(),
)

internal fun demoScheduleDisplay(today: LocalDate): ScheduleDisplay {
    val lessons = (1..WEEK_COUNT).flatMap { lessonsFor(it) }.distinctBy {
        listOf(it.subject.name, it.day, it.first, it.last, it.weeks.first, it.weeks.last, it.weeks.step)
    }
    return ScheduleDisplay(
        key = "demo",
        termName = "模拟课表",
        isDemo = true,
        firstMonday = mondayOf(today, 1),
        totalWeeks = WEEK_COUNT,
        homeWeek = DEMO_WEEK,
        badge = "模拟课表",
        periods = periods,
        entries = lessons.map { lesson ->
            ScheduleEntry(
                id = "demo-${lesson.subject.name}-${lesson.day}-${lesson.first}-${lesson.last}",
                title = lesson.subject.title,
                teacher = lesson.subject.teacher,
                room = lesson.subject.room,
                day = lesson.day,
                first = lesson.first,
                last = lesson.last,
                weeks = lesson.weeks.toSet(),
                time = lesson.time,
                colorSeed = lesson.subject.name,
            )
        },
    )
}

internal fun realScheduleDisplay(snapshot: TimetableSnapshot, today: LocalDate, exams: ExamSnapshot? = null): ScheduleDisplay {
    val term = snapshot.term
    val courseColors = snapshot.courses.map { it.code }.distinct().sorted().withIndex().associate { it.value to it.index }
    val notes = snapshot.courses.associate { it.code to it.note }
    val periodText = term.periods.sortedBy { it.index }.map { it.start to it.end }
    val homeWeek = term.weekOf(today).coerceIn(1, term.totalWeeks)
    return ScheduleDisplay(
        key = "real-${snapshot.importedAtEpochMs}",
        termName = term.name,
        isDemo = false,
        firstMonday = term.firstMondayDate(),
        totalWeeks = term.totalWeeks,
        homeWeek = homeWeek,
        badge = "已导入",
        examWeeks = term.examWeeks(),
        examsByWeek = exams.forTerm(term),
        periods = periodText,
        entries = snapshot.meetings.map { meeting ->
            val start = term.periods.firstOrNull { it.index == meeting.first }?.start.orEmpty()
            val end = term.periods.firstOrNull { it.index == meeting.last }?.end.orEmpty()
            ScheduleEntry(
                id = meeting.signature,
                title = meeting.courseName,
                teacher = meeting.teacher,
                room = meeting.room,
                day = meeting.day,
                first = meeting.first,
                last = meeting.last,
                weeks = meeting.weeks.toSet(),
                time = "$start – $end",
                colorSeed = courseColors[meeting.courseCode]?.toString() ?: meeting.courseCode,
                note = notes[meeting.courseCode],
            )
        },
    )
}

internal fun calendarScheduleDisplay(today: LocalDate, exams: ExamSnapshot? = null): ScheduleDisplay {
    val term = exams?.term ?: com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig.term("")
    return ScheduleDisplay(
        key = "tongji-calendar-${term.id}",
        termName = term.name,
        isDemo = false,
        firstMonday = term.firstMondayDate(),
        totalWeeks = term.totalWeeks,
        homeWeek = term.weekOf(today).coerceIn(1, term.totalWeeks),
        badge = if (exams != null) "已导入考试" else "已导入校历",
        examWeeks = term.examWeeks(),
        examsByWeek = exams.forTerm(term),
        periods = term.periods.map { it.start to it.end },
        entries = emptyList(),
    )
}

private fun Term.examWeeks(): IntRange {
    val first = examFirstWeek ?: return IntRange.EMPTY
    val last = examLastWeek ?: return IntRange.EMPTY
    return first..last
}

private fun ExamSnapshot?.forTerm(term: Term): Map<Int, List<Exam>> =
    this?.takeIf { it.term.id == term.id && it.term.sourceId == term.sourceId && it.term.accountKey == term.accountKey }
        ?.exams.orEmpty().sortedBy { it.startsAt() }
        .groupBy { term.weekOf(it.startsAt().toLocalDate()) }
