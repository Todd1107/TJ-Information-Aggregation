package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeMergeTest {
    private fun incoming(id: String, title: String, hash: String) = CanvasIncomingNotice(
        remoteId = id,
        courseId = "101",
        courseName = "课程一",
        title = title,
        summary = "摘要",
        body = "正文",
        author = "教师甲",
        originalUrl = "https://canvas.tongji.edu.cn/courses/101/discussion_topics/1",
        postedAtEpochMs = 1_000L,
        createdAtEpochMs = 900L,
        contentHash = hash,
    )

    @Test fun mergePreservesLocalReadStateAndFirstSeenWhileUpdatingContent() {
        val old = NoticeEntity(
            sourceId = CANVAS_SOURCE_ID,
            accountKey = "account",
            remoteId = "course_101:1",
            courseId = "101",
            courseName = "课程一",
            title = "旧标题",
            summary = "旧摘要",
            body = "旧正文",
            author = "教师甲",
            originalUrl = "https://canvas.tongji.edu.cn/courses/101/discussion_topics/1",
            postedAtEpochMs = 1_000L,
            createdAtEpochMs = 900L,
            fetchedAtEpochMs = 100L,
            firstSeenAtEpochMs = 111L,
            contentHash = "old-hash",
            isRead = true,
            readAtEpochMs = 222L,
        )
        val result = NoticeMerge.merge(
            accountKey = "account",
            incoming = listOf(
                incoming("course_101:1", "新标题", "new-hash"),
                incoming("course_101:2", "全新公告", "brand-new"),
            ),
            existing = listOf(old),
            nowEpochMs = 500L,
        )
        assertEquals(1, result.updatedCount)
        assertEquals(1, result.newCount)
        val updated = result.notices.first { it.remoteId == "course_101:1" }
        assertEquals("新标题", updated.title)
        assertEquals("new-hash", updated.contentHash)
        assertTrue(updated.isRead)
        assertEquals(222L, updated.readAtEpochMs)
        assertEquals(111L, updated.firstSeenAtEpochMs)
        assertEquals(500L, updated.fetchedAtEpochMs)
        val added = result.notices.first { it.remoteId == "course_101:2" }
        assertFalse(added.isRead)
        assertEquals(500L, added.firstSeenAtEpochMs)
    }
}
