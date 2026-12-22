package com.toddvibeslop.tjinformationaggregation.school.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class ImportKind(val storageKey: String) {
    TIMETABLE("timetable"),
    EXAM("exam"),
}

@Serializable
data class PeriodSlot(val index: Int, val start: String, val end: String) {
    fun startTime(): LocalTime = LocalTime.parse(start)
    fun endTime(): LocalTime = LocalTime.parse(end)
}

@Serializable
data class Term(
    val id: String,
    val name: String,
    val sourceId: String,
    val accountKey: String,
    val firstMonday: String,
    val totalWeeks: Int,
    val teachingFirstWeek: Int,
    val teachingLastWeek: Int,
    val examFirstWeek: Int?,
    val examLastWeek: Int?,
    val timeZoneId: String,
    val periods: List<PeriodSlot>,
) {
    fun firstMondayDate(): LocalDate = LocalDate.parse(firstMonday)

    fun mondayOfWeek(week: Int): LocalDate = firstMondayDate().plusWeeks((week - 1).toLong())

    /** Returns the school-week number containing [date], or a value outside 1..totalWeeks. */
    fun weekOf(date: LocalDate): Int {
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return ChronoUnit.WEEKS.between(firstMondayDate(), monday).toInt() + 1
    }

    fun isTeachingWeek(week: Int): Boolean = week in teachingFirstWeek..teachingLastWeek
}

@Serializable
data class Course(
    val code: String,
    val name: String,
    val teachers: String = "",
    val requirement: String? = null,
    val studyType: String? = null,
    val assessment: String? = null,
    val credits: Double? = null,
    val note: String? = null,
    val campus: String? = null,
)

@Serializable
data class Meeting(
    val courseCode: String,
    val courseName: String,
    val teacher: String,
    val room: String,
    val day: Int,
    val first: Int,
    val last: Int,
    val weeks: List<Int>,
) {
    val signature: String
        get() = "$courseCode|$day|$first|$last|${weeks.distinct().sorted().joinToString(",")}|$teacher|$room"
}

@Serializable
data class Exam(
    val courseCode: String,
    val courseName: String,
    val startAt: String,
    val endAt: String,
    val location: String = "",
    val status: String = "",
    val note: String? = null,
) {
    val id: String
        get() = "$courseCode|$startAt|$location"

    fun startsAt(): LocalDateTime = LocalDateTime.parse(startAt)
    fun endsAt(): LocalDateTime = LocalDateTime.parse(endAt)
}

@Serializable
data class TimetableSnapshot(
    val term: Term,
    val courses: List<Course>,
    val meetings: List<Meeting>,
    val importedAtEpochMs: Long,
)

@Serializable
data class ExamSnapshot(
    val term: Term,
    val exams: List<Exam>,
    val importedAtEpochMs: Long,
    val examType: String = "",
)

@Serializable
enum class IssueSeverity {
    ERROR,
    WARNING,
}

@Serializable
data class ParseIssue(
    val severity: IssueSeverity,
    val code: String,
    val message: String,
    val row: Int? = null,
)

data class TimetableDraft(
    val courses: List<Course>,
    val meetings: List<Meeting>,
    val skippedNonWeekly: Int = 0,
    val examType: String = "",
)

data class ExamDraft(
    val exams: List<Exam>,
    val skippedUndated: Int = 0,
    val examType: String = "",
)

data class ParseResult<T>(
    val value: T?,
    val issues: List<ParseIssue> = emptyList(),
) {
    val hasErrors: Boolean get() = issues.any { it.severity == IssueSeverity.ERROR }
    val errors: List<ParseIssue> get() = issues.filter { it.severity == IssueSeverity.ERROR }
    val warnings: List<ParseIssue> get() = issues.filter { it.severity == IssueSeverity.WARNING }
}

data class MeetingConflict(
    val first: Meeting,
    val second: Meeting,
    val weeks: List<Int>,
)

data class TimetableComparison(
    val previousPresent: Boolean,
    val addedCourses: List<String>,
    val removedCourses: List<String>,
    val changedCourses: List<String>,
    val addedMeetings: Int,
    val removedMeetings: Int,
    val conflicts: List<MeetingConflict>,
) {
    val unchanged: Boolean
        get() = previousPresent && addedCourses.isEmpty() && removedCourses.isEmpty() && changedCourses.isEmpty() &&
            addedMeetings == 0 && removedMeetings == 0

    val requiresConfirmation: Boolean
        get() = removedCourses.isNotEmpty() || changedCourses.isNotEmpty() ||
            removedMeetings > 0 || conflicts.isNotEmpty()
}

data class ExamComparison(
    val previousPresent: Boolean,
    val added: Int,
    val removed: Int,
    val changed: Int,
) {
    val unchanged: Boolean get() = previousPresent && added == 0 && removed == 0 && changed == 0
    val requiresConfirmation: Boolean get() = removed > 0 || changed > 0
}
