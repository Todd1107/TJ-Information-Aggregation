package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity

object NoticeMerge {
    data class Result(
        val notices: List<NoticeEntity>,
        val newCount: Int,
        val updatedCount: Int,
    )

    fun merge(
        accountKey: String,
        incoming: List<CanvasIncomingNotice>,
        existing: List<NoticeEntity>,
        nowEpochMs: Long,
    ): Result {
        val oldByRemoteId = existing.associateBy { it.remoteId }
        var newCount = 0
        var updatedCount = 0
        val merged = incoming.map { notice ->
            val old = oldByRemoteId[notice.remoteId]
            if (old == null) {
                newCount += 1
            } else if (old.contentHash != notice.contentHash) {
                updatedCount += 1
            }
            NoticeEntity(
                sourceId = CANVAS_SOURCE_ID,
                accountKey = accountKey,
                remoteId = notice.remoteId,
                courseId = notice.courseId,
                courseName = notice.courseName,
                title = notice.title,
                summary = notice.summary,
                body = notice.body,
                author = notice.author,
                originalUrl = notice.originalUrl,
                postedAtEpochMs = notice.postedAtEpochMs,
                createdAtEpochMs = notice.createdAtEpochMs,
                fetchedAtEpochMs = nowEpochMs,
                firstSeenAtEpochMs = old?.firstSeenAtEpochMs ?: nowEpochMs,
                contentHash = notice.contentHash,
                isRead = old?.isRead ?: false,
                readAtEpochMs = old?.readAtEpochMs,
            )
        }
        return Result(merged, newCount, updatedCount)
    }
}
