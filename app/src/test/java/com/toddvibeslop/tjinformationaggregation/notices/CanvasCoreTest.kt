package com.toddvibeslop.tjinformationaggregation.notices

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasCoreTest {
    @Test fun htmlIsConvertedToSafePlainText() {
        val plain = CanvasHtml.toPlainText(
            "<p>Hello &amp; 你好</p><script>alert(1)</script><ul><li>第一项</li></ul>",
        )
        assertEquals("Hello & 你好\n\n• 第一项", plain)
        assertFalse(plain.contains("alert"))
        assertEquals("A & B", CanvasHtml.toPlainText("<p>A &#38; B</p>"))
        assertEquals("短 摘要", CanvasHtml.summary("短\n摘要"))
        assertEquals(64, CanvasHtml.sha256("abc").length)
    }

    @Test fun onlyCanvasHttpsUrlsAreAllowed() {
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://canvas.tongji.edu.cn/api/v1/%2e%2e/login"))
        assertFalse(CanvasUrlPolicy.isAllowedWebUrl("https://canvas.tongji.edu.cn/courses/1%2f2"))
        assertTrue(CanvasUrlPolicy.isAllowedApiUrl("https://canvas.tongji.edu.cn/api/v1/courses?x=1"))
        assertTrue(CanvasUrlPolicy.isAllowedWebUrl("https://canvas.tongji.edu.cn/courses/1/discussion_topics/2"))
        assertEquals(
            "https://canvas.tongji.edu.cn/courses/1/discussion_topics/2",
            CanvasUrlPolicy.normalizedWebUrl("https://canvas.tongji.edu.cn:443/courses/1/discussion_topics/2?x=1#frag"),
        )
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("http://canvas.tongji.edu.cn/api/v1/courses"))
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://evil.example/api/v1/courses"))
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://canvas.tongji.edu.cn.evil.example/api/v1/courses"))
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://canvas.tongji.edu.cn:8443/api/v1/courses"))
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://user@canvas.tongji.edu.cn/api/v1/courses"))
        assertFalse(CanvasUrlPolicy.isAllowedApiUrl("https://canvas.tongji.edu.cn/api/v1/../login"))
        assertFalse(CanvasUrlPolicy.isAllowedWebUrl("https://canvas.tongji.edu.cn/login"))
        assertNull(CanvasUrlPolicy.normalizedWebUrl("javascript:alert(1)"))
    }

    @Test fun linkHeaderFindsNextRelation() {
        val header = """<https://canvas.tongji.edu.cn/api/v1/courses?page=1>; rel="current", """ +
            """<https://canvas.tongji.edu.cn/api/v1/courses?page=2>; REL="next", """ +
            """<https://canvas.tongji.edu.cn/api/v1/courses?page=9>; rel="last""""
        assertEquals(
            "https://canvas.tongji.edu.cn/api/v1/courses?page=2",
            CanvasLinkHeader.next(header),
        )
        assertEquals("current", CanvasLinkHeader.parse(header).keys.first())
        assertNull(CanvasLinkHeader.next(null))
    }

    @Test fun retryHeadersAndBackoffAreBounded() {
        val now = Instant.parse("2026-10-21T07:27:00Z").toEpochMilli()
        assertEquals(120_000L, CanvasRetryPolicy.retryAfterMillis("120", now))
        assertEquals(60_000L, CanvasRetryPolicy.retryAfterMillis("Wed, 21 Oct 2026 07:28:00 GMT", now))
        assertEquals(60_000L, CanvasRetryPolicy.retryAfterMillis(null, now))
        assertEquals(30_000L, CanvasRetryPolicy.backoffMillis(1))
        assertEquals(120_000L, CanvasRetryPolicy.backoffMillis(3))
        assertEquals(31_000L, CanvasRetryPolicy.backoffMillis(1, 1_000L))
        assertEquals(30L * 60L * 1000L, CanvasRetryPolicy.backoffMillis(1, 60L * 60L * 1000L))
    }

    @Test fun syncWindowUsesConfiguredOverlap() {
        val now = 2_000_000_000_000L
        assertEquals(now - 120L * 24 * 60 * 60 * 1000, CanvasSyncPolicy.initialStartEpochMs(now))
        assertEquals(now - 48L * 60 * 60 * 1000, CanvasSyncPolicy.incrementalStartEpochMs(now))
        assertTrue(CanvasSyncPolicy.shouldRefreshCourses(null, now))
        assertFalse(CanvasSyncPolicy.shouldRefreshCourses(now - 1000L, now))
        assertTrue(CanvasSyncPolicy.shouldRefreshCourses(now - 25L * 60 * 60 * 1000, now))
    }
}
