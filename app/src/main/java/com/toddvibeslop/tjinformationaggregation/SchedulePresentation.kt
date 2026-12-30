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
    val adjustment: Change? = null,
    val originalId: String? = null,
    val originalDate: String? = null,
    val courseCode: String = "",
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
    val firstMonday: LocalDate,
    val totalWeeks: Int,
    val homeWeek: Int,
    val badge: String,
    val periods: List<Pair<String, String>>,
    val entries: List<ScheduleEntry>,
    val changes: List<Change> = emptyList(),
    val examWeeks: IntRange = IntRange.EMPTY,
    val examsByWeek: Map<Int, List<Exam>> = emptyMap(),
) {
    val entriesByWeek = buildMap<Int, MutableList<ScheduleEntry>> {
        for (entry in this@ScheduleDisplay.entries) for (week in entry.weeks) {
            getOrPut(week) { mutableListOf() }.add(entry)
        }
    }.mapValues { (_, entries) -> entries.groupBy { it.day } }
}

internal fun realScheduleDisplay(snapshot: TimetableSnapshot, today: LocalDate, exams: ExamSnapshot? = null): ScheduleDisplay {
    val term = snapshot.term
    val courseColors = snapshot.courses.map { it.code }.distinct().sorted().withIndex().associate { it.value to it.index }
    val notes = snapshot.courses.associate { it.code to it.note }
    val periodText = term.periods.sortedBy { it.index }.map { it.start to it.end }
    val homeWeek = term.weekOf(today).coerceIn(1, term.totalWeeks)
    return ScheduleDisplay(
        key = "real-${term.id}-${snapshot.importedAtEpochMs}",
        termName = term.name,
        firstMonday = term.firstMondayDate(),
        totalWeeks = term.totalWeeks,
        homeWeek = homeWeek,
        badge = "",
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
                courseCode = meeting.courseCode,
            )
        },
    )
}

internal fun calendarScheduleDisplay(today: LocalDate, exams: ExamSnapshot? = null, active: Term? = null): ScheduleDisplay {
    val term = exams?.term ?: active ?: com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig.term("")
    return ScheduleDisplay(
        key = "tongji-calendar-${term.id}",
        termName = term.name,
        firstMonday = term.firstMondayDate(),
        totalWeeks = term.totalWeeks,
        homeWeek = term.weekOf(today).coerceIn(1, term.totalWeeks),
        badge = "",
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
