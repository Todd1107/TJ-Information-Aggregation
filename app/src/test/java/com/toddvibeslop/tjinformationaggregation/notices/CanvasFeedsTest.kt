package com.toddvibeslop.tjinformationaggregation.notices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasFeedsTest {
    private val course = CanvasRss("12", "测试课程", "https://canvas.tongji.edu.cn/feeds/announcements/test.rss")

    @Test fun rssUsesSameNoticeKeyAsApi() {
        val rss = """<rss><channel><item><title>课程通知</title>
            <link>https://canvas.tongji.edu.cn/courses/12/discussion_topics/99</link>
            <pubDate>Wed, 14 Oct 2026 09:00:00 GMT</pubDate>
            <description><![CDATA[<p>通知内容</p>]]></description></item></channel></rss>"""
        val result = CanvasFeedParser.announcements(rss, course).single()
        assertEquals("course_12:99", result.remoteId)
        assertEquals("通知内容", result.body)
    }

    @Test fun calendarUnfoldsLinesAndSkipsNonAssignments() {
        val ics = """BEGIN:VCALENDAR
BEGIN:VEVENT
SUMMARY:作业
URL:https://canvas.tongji.edu.cn/courses/12/assign
 ments/8
DTSTART:20261014T090000Z
END:VEVENT
BEGIN:VEVENT
SUMMARY:活动
DTSTART:20261014T090000Z
END:VEVENT
END:VCALENDAR"""
        val assignment = CanvasFeedParser.calendar(ics, listOf(course)).single()
        assertEquals("12:8", assignment.remoteId)
        assertEquals(java.time.Instant.parse("2026-10-14T09:00:00Z").toEpochMilli(), assignment.dueAtEpochMs)
    }

    @Test fun tongjiCalendarUsesAssignmentUidAndDateOnly() {
        val body = """BEGIN:VCALENDAR
BEGIN:VEVENT
UID:event-assignment-77
SUMMARY:测试作业
URL:https://canvas.tongji.edu.cn/calendar
DTSTART;VALUE=DATE:20261231
END:VEVENT
END:VCALENDAR"""
        val assignment = CanvasFeedParser.calendar(body, listOf(course)).single()
        assertEquals("calendar:77", assignment.remoteId)
        assertEquals("https://canvas.tongji.edu.cn/calendar", assignment.originalUrl)
        assertEquals(java.time.Instant.parse("2026-12-31T15:59:00Z").toEpochMilli(), assignment.dueAtEpochMs)
    }

    @Test fun verifiesSubscriptionOrigin() {
        val feeds = CanvasFeeds("https://canvas.tongji.edu.cn/feeds/calendars/test.ics", listOf(course), 1)
        feeds.validate()
        assertTrue(runCatching { feeds.copy(calendar = "https://example.org/test.ics").validate() }.isFailure)
    }
}
