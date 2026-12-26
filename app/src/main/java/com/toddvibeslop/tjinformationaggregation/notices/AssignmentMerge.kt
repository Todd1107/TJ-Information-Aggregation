package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID

object AssignmentMerge {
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
