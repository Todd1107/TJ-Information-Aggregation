package com.toddvibeslop.tjinformationaggregation.notices

import java.time.Instant
import com.toddvibeslop.tjinformationaggregation.notices.data.CanvasCredential
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanvasApiClientTest {
    private class FakeTransport(
        private val responder: (String, Map<String, String>) -> CanvasHttpResponse,
    ) : CanvasHttpTransport {
        val requests = mutableListOf<Pair<String, Map<String, String>>>()
        override suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse {
            requests += url to headers
            return responder(url, headers)
        }
    }

    private fun jsonResponse(body: String, link: String? = null) = CanvasHttpResponse(
        statusCode = 200,
        body = body,
        linkHeader = link,
        contentType = "application/json; charset=utf-8",
    )

    @Test fun coursesFollowLinkPaginationAndSendBearerHeader() = runTest {
        val next = "https://canvas.tongji.edu.cn/api/v1/courses?page=2&per_page=50"
        val transport = FakeTransport { url, _ ->
            if ("page=2" in url) {
                jsonResponse("""[{"id":"102","name":"课程二","course_code":"C2","workflow_state":"available"}]""")
            } else {
                jsonResponse(
                    """[{"id":"101","name":"课程一","course_code":"C1","workflow_state":"available"}]""",
                    """<$next>; rel="next"""",
                )
            }
        }
        val result = CanvasApiClient(transport).fetchCourses("test-token")
        assertTrue(result is CanvasApiResult.Success)
        val courses = (result as CanvasApiResult.Success).value
        assertEquals(listOf("101", "102"), courses.map { it.id })
        assertEquals(2, transport.requests.size)
        assertEquals("Bearer test-token", transport.requests.first().second["Authorization"])
        assertEquals("application/json+canvas-string-ids", transport.requests.first().second["Accept"])
        assertTrue(transport.requests.first().first.contains("enrollment_type=student"))
    }

    @Test fun announcementsMapHtmlAuthorDateFallbackAndPagination() = runTest {
        val courses = listOf(CanvasCourse("101", "课程一", "C1", "available", false))
        val next = "https://canvas.tongji.edu.cn/api/v1/announcements?page=2"
        val pageOne = """
            [
              {"id":"11","title":"公告一","message":"<p>正文 &amp; 内容</p>","published":true,
               "context_code":"course_101","posted_at":"2026-12-04T07:19:28Z","created_at":"2026-12-04T07:19:28Z",
               "html_url":"https://canvas.tongji.edu.cn/courses/101/discussion_topics/11","author":{"display_name":"教师甲"}},
              {"id":"12","title":"无posted","message":"<p>备用时间</p>","published":true,
               "context_code":"course_101","posted_at":null,"created_at":"2026-09-11T09:36:00Z",
               "html_url":"https://canvas.tongji.edu.cn/courses/101/discussion_topics/12","author":{},"user_name":"教师乙"},
              {"id":"13","title":"未发布","message":"x","published":false,"context_code":"course_101",
               "posted_at":"2026-09-01T00:00:00Z","created_at":"2026-09-01T00:00:00Z",
               "html_url":"https://canvas.tongji.edu.cn/courses/101/discussion_topics/13"}
            ]
        """.trimIndent()
        val pageTwo = """
            [{"id":"14","title":"第二页","message":"<p>下一页</p>","published":true,
              "context_code":"course_101","posted_at":"2026-11-01T00:00:00Z","created_at":"2026-11-01T00:00:00Z",
              "html_url":"https://canvas.tongji.edu.cn/courses/101/discussion_topics/14","author":{"display_name":"教师丙"}}]
        """.trimIndent()
        val transport = FakeTransport { url, _ ->
            if ("page=2" in url) jsonResponse(pageTwo) else jsonResponse(pageOne, """<$next>; rel="next"""")
        }
        val now = Instant.parse("2026-12-22T14:00:00Z").toEpochMilli()
        val result = CanvasApiClient(transport, now = { now }).fetchAnnouncements(
            token = "test-token",
            courses = courses,
            startAtEpochMs = now - 120L * 24 * 60 * 60 * 1000,
            endAtEpochMs = now,
        )
        assertTrue(result is CanvasApiResult.Success)
        val notices = (result as CanvasApiResult.Success).value
        assertEquals(listOf("course_101:11", "course_101:12", "course_101:14"), notices.map { it.remoteId })
        val first = notices[0]
        assertEquals("正文 & 内容", first.body)
        assertEquals("课程一", first.courseName)
        assertEquals("教师甲", first.author)
        assertEquals("https://canvas.tongji.edu.cn/courses/101/discussion_topics/11", first.originalUrl)
        assertEquals(Instant.parse("2026-09-11T09:36:00Z").toEpochMilli(), notices[1].postedAtEpochMs)
        assertEquals("教师乙", notices[1].author)
        assertEquals(2, transport.requests.size)
        val firstUrl = transport.requests.first().first
        assertTrue(firstUrl.contains("context_codes%5B%5D=course_101"))
        assertTrue(firstUrl.contains("active_only=true"))
        assertTrue(firstUrl.contains("per_page=50"))
        assertTrue(firstUrl.contains("start_date="))
        assertTrue(firstUrl.contains("end_date="))
        assertNull(notices.first().author?.takeIf { it == "未提供" })
    }

    @Test fun authAndRateLimitResponsesBecomeTypedFailures() = runTest {
        val auth = CanvasApiClient(FakeTransport { _, _ -> CanvasHttpResponse(401, "", authenticateHeader = "Bearer") }).fetchCourses("bad")
        assertEquals(CanvasErrorCategory.AUTH, (auth as CanvasApiResult.Failure).category)

        val fixedNow = 1_000_000L
        val limited = CanvasApiClient(
            FakeTransport { _, _ -> CanvasHttpResponse(429, "", retryAfterHeader = "120") },
            now = { fixedNow },
        ).fetchCourses("token")
        val failure = limited as CanvasApiResult.Failure
        assertEquals(CanvasErrorCategory.RATE_LIMIT, failure.category)
        assertEquals(120L, failure.retryAfterSeconds)
    }

    @Test fun tokenRotationKeepsOnlyTheVerifiedAccountPartition() {
        val saved = CanvasCredential("old", "partition", userId = "12")
        assertEquals(true, saved.matchesAccount("12", "new", null))
        assertEquals(false, saved.matchesAccount("13", "new", true))
        val legacy = saved.copy(userId = null)
        assertNull(legacy.matchesAccount("12", "new", null))
        assertEquals(true, legacy.matchesAccount("12", "new", true))
        assertEquals(false, legacy.matchesAccount("12", "new", false))
        assertEquals(true, legacy.matchesAccount("12", "old", null))
    }

    @Test fun permissionFailureDoesNotInvalidateAnAuthenticatedAccount() = runTest {
        val client = CanvasApiClient(FakeTransport { url, _ ->
            if (url.endsWith("/users/self")) jsonResponse("""{"id":"12"}""")
            else CanvasHttpResponse(401, "", authenticateHeader = "Bearer")
        })
        assertEquals(CanvasErrorCategory.FORBIDDEN, (client.fetchCourses("valid") as CanvasApiResult.Failure).category)
        val denied = CanvasApiClient(FakeTransport { _, _ -> CanvasHttpResponse(401, "") })
        assertEquals(CanvasErrorCategory.FORBIDDEN, (denied.fetchCourses("valid") as CanvasApiResult.Failure).category)
    }

    @Test fun untrustedNextLinkIsRejectedWithoutSendingToken() = runTest {
        val transport = FakeTransport { _, _ ->
            jsonResponse(
                """[{"id":"101","name":"课程一","workflow_state":"available"}]""",
                """<https://evil.example/api/v1/courses?page=2>; rel="next"""",
            )
        }
        val result = CanvasApiClient(transport).fetchCourses("secret-token")
        assertEquals(CanvasErrorCategory.FORMAT, (result as CanvasApiResult.Failure).category)
        assertEquals(1, transport.requests.size)
    }

    @Test fun malformedJsonAndRepeatedCursorAreFormatFailures() = runTest {
        val malformed = CanvasApiClient(
            FakeTransport { _, _ -> jsonResponse("not json") },
        ).fetchCourses("token")
        assertEquals(CanvasErrorCategory.FORMAT, (malformed as CanvasApiResult.Failure).category)

        val first = "https://canvas.tongji.edu.cn/api/v1/courses?page=1"
        val loop = CanvasApiClient(
            FakeTransport { _, _ -> jsonResponse("[]", """<$first>; rel="next"""") },
        ).fetchCourses("token")
        assertEquals(CanvasErrorCategory.FORMAT, (loop as CanvasApiResult.Failure).category)
    }
}
