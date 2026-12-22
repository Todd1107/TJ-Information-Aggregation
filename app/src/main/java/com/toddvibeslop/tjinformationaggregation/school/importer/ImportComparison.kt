package com.toddvibeslop.tjinformationaggregation.school.importer

import com.toddvibeslop.tjinformationaggregation.school.model.Exam
import com.toddvibeslop.tjinformationaggregation.school.model.ExamComparison
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.Meeting
import com.toddvibeslop.tjinformationaggregation.school.model.MeetingConflict
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableComparison
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot

object ImportComparison {
    fun findConflicts(meetings: List<Meeting>): List<MeetingConflict> {
        val conflicts = mutableListOf<MeetingConflict>()
        for (i in meetings.indices) {
            val a = meetings[i]
            for (j in i + 1 until meetings.size) {
                val b = meetings[j]
                if (a.signature == b.signature) continue
                if (a.day != b.day) continue
                if (a.first > b.last || b.first > a.last) continue
                val overlap = a.weeks.intersect(b.weeks.toSet()).sorted()
                if (overlap.isNotEmpty()) conflicts += MeetingConflict(a, b, overlap)
            }
        }
        return conflicts
    }

    fun compareTimetable(
        previous: TimetableSnapshot?,
        current: TimetableSnapshot,
        conflicts: List<MeetingConflict> = findConflicts(current.meetings),
    ): TimetableComparison {
        val oldCourses = previous?.courses.orEmpty().associateBy { it.code }
        val newCourses = current.courses.associateBy { it.code }
        val addedCourses = (newCourses.keys - oldCourses.keys).sorted()
        val removedCourses = (oldCourses.keys - newCourses.keys).sorted()
        val changedCourses = (oldCourses.keys intersect newCourses.keys).filter { code ->
            oldCourses.getValue(code) != newCourses.getValue(code)
        }.sorted()

        val oldMeetings = previous?.meetings.orEmpty().groupingBy { it.signature }.eachCount()
        val newMeetings = current.meetings.groupingBy { it.signature }.eachCount()
        var addedMeetings = 0
        var removedMeetings = 0
        (newMeetings.keys + oldMeetings.keys).forEach { signature ->
            val delta = (newMeetings[signature] ?: 0) - (oldMeetings[signature] ?: 0)
            if (delta > 0) addedMeetings += delta else removedMeetings -= delta
        }

        return TimetableComparison(
            previousPresent = previous != null,
            addedCourses = addedCourses,
            removedCourses = removedCourses,
            changedCourses = changedCourses,
            addedMeetings = addedMeetings,
            removedMeetings = removedMeetings,
            conflicts = conflicts,
        )
    }

    fun compareExams(previous: ExamSnapshot?, current: ExamSnapshot): ExamComparison {
        val oldExams: Map<String, Exam> = previous?.exams.orEmpty().associateBy { it.id }
        val newExams: Map<String, Exam> = current.exams.associateBy { it.id }
        val added = (newExams.keys - oldExams.keys).size
        val removed = (oldExams.keys - newExams.keys).size
        val changed = (oldExams.keys intersect newExams.keys).count { key ->
            oldExams.getValue(key) != newExams.getValue(key)
        }
        return ExamComparison(
            previousPresent = previous != null,
            added = added,
            removed = removed,
            changed = changed,
        )
    }
}
