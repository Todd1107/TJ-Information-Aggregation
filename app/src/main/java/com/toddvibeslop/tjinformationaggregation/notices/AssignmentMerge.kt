package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID

object AssignmentMerge {
    private val schoolZone = java.time.ZoneId.of("Asia/Shanghai")

    private fun day(time: Long) = java.time.Instant.ofEpochMilli(time).atZone(schoolZone).toLocalDate()

    fun mergeFeeds(
        accountKey: String,
        calendar: List<CanvasIncomingAssignment>,
        details: List<CanvasIncomingAssignment>,
        existing: List<AssignmentEntity>,
        nowEpochMs: Long,
    ): List<AssignmentEntity> {
        val rows = existing.associateByTo(linkedMapOf()) { it.remoteId }
        val events = mergeCalendar(accountKey, calendar, existing, nowEpochMs)
        events.associateByTo(rows) { it.remoteId }
        // iCal may identify an assignment only by UID. Replace its placeholder when a course is known.
        val exact = merge(accountKey, details, existing, nowEpochMs).assignments
        for (item in events + exact) {
            if (item.courseId != "calendar") rows.remove("calendar:" + item.remoteId.substringAfter(':'))
        }
        exact.associateByTo(rows) { it.remoteId }
        return rows.values.toList()
    }

    fun mergeCalendar(
        accountKey: String,
        incoming: List<CanvasIncomingAssignment>,
        existing: List<AssignmentEntity>,
        nowEpochMs: Long,
    ): List<AssignmentEntity> {
        val byId = existing.groupBy { it.remoteId.substringAfter(':') }
        val resolved = incoming.map { item ->
            val original = byId[item.remoteId.substringAfter(':')]?.singleOrNull()
            if (item.courseId == "calendar" && original != null) {
                item.copy(remoteId = original.remoteId, courseId = original.courseId,
                    courseName = original.courseName, originalUrl = original.originalUrl)
            } else item
        }
        val old = existing.associateBy { it.remoteId }
        return merge(accountKey, resolved, existing, nowEpochMs).assignments.map { item ->
            val original = old[item.remoteId] ?: return@map item
            val oldDue = original.dueAtEpochMs
            val newDue = item.dueAtEpochMs
            val dateOnly = item.submissionTypes == "date_only"
            val keepExact = dateOnly && oldDue != null && newDue != null &&
                original.submissionTypes != "date_only" && day(oldDue) == day(newDue) &&
                (oldDue != newDue || original.submissionState != null || original.submissionTypes.isNotBlank())
            // Calendar events carry no submission status. Only a date-only event may inherit a time.
            original.copy(
                title = item.title,
                dueAtEpochMs = if (keepExact) oldDue else newDue,
                submissionTypes = when {
                    keepExact -> original.submissionTypes
                    dateOnly -> "date_only"
                    original.submissionTypes == "date_only" -> ""
                    else -> original.submissionTypes
                },
                description = item.description.ifBlank { original.description },
                contentHash = item.contentHash,
                fetchedAtEpochMs = nowEpochMs,
                locallyCompleted = original.locallyCompleted && newDue == null,
            )
        }
    }

    data class Result(
        val assignments: List<AssignmentEntity>,
        val newCount: Int,
        val updatedCount: Int,
    )

    fun merge(
        accountKey: String,
        incoming: List<CanvasIncomingAssignment>,
        existing: List<AssignmentEntity>,
        nowEpochMs: Long,
    ): Result {
        val oldByRemoteId = existing.associateBy { it.remoteId }
        var newCount = 0
        var updatedCount = 0
        val merged = incoming.map { assignment ->
            val old = oldByRemoteId[assignment.remoteId]
            if (old == null) {
                newCount += 1
            } else if (old.contentHash != assignment.contentHash) {
                updatedCount += 1
            }
            val entity = AssignmentEntity(
                sourceId = CANVAS_SOURCE_ID,
                accountKey = accountKey,
                remoteId = assignment.remoteId,
                courseId = assignment.courseId,
                courseName = assignment.courseName,
                title = assignment.title,
                description = assignment.description,
                dueAtEpochMs = assignment.dueAtEpochMs,
                lockAtEpochMs = assignment.lockAtEpochMs,
                unlockAtEpochMs = assignment.unlockAtEpochMs,
                pointsPossible = assignment.pointsPossible,
                submissionTypes = if (assignment.dateOnly) "date_only" else assignment.submissionTypes.joinToString(","),
                originalUrl = assignment.originalUrl,
                omitFromFinalGrade = assignment.omitFromFinalGrade,
                submittedAtEpochMs = assignment.submittedAtEpochMs,
                submissionState = assignment.submissionState,
                excused = assignment.excused,
                contentHash = assignment.contentHash,
                firstSeenAtEpochMs = old?.firstSeenAtEpochMs ?: nowEpochMs,
                fetchedAtEpochMs = nowEpochMs,
            )
            if (old?.locallyCompleted == true && old.accountKey == accountKey &&
                old.sourceId == CANVAS_SOURCE_ID && entity.canMarkComplete()
            ) entity.copy(locallyCompleted = true) else entity
        }
        return Result(merged, newCount, updatedCount)
    }
}