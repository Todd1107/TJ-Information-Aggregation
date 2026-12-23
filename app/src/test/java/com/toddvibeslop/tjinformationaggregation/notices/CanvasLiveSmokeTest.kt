package com.toddvibeslop.tjinformationaggregation.notices

import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Optional local checks. They run only when the corresponding environment variable is provided. */
class CanvasLiveSmokeTest {
    private class OnePageTransport(private val body: String) : CanvasHttpTransport {
        override suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse =
            CanvasHttpResponse(
                statusCode = 200,
                body = body,
                contentType = "application/json; charset=utf-8",
            )
    }

    @Test fun liveAnnouncementPayloadParsesWithProductionMapper() = runTest {
        val path = System.getenv("TJ_LIVE_CANVAS_ANNOUNCEMENTS") ?: return@runTest
        val body = File(path).readText()
        val contextCodes = Regex(""""context_code"\s*:\s*"([^"]+)"""")
            .findAll(body)
            .map { it.groupValues[1] }
            .distinct()
            .toList()
        val courses = contextCodes.map { context ->
            CanvasCourse(context.removePrefix("course_"), "测试课程", "", "available", false)
        }
        val now = Instant.parse("2026-12-22T15:00:00Z").toEpochMilli()
        val result = CanvasApiClient(OnePageTransport(body)).fetchAnnouncements(
            token = "test-token",
            courses = courses,
            startAtEpochMs = now - CanvasSyncPolicy.INITIAL_LOOKBACK_DAYS * 24 * 60 * 60 * 1000,
            endAtEpochMs = now,
        )
        assertTrue(result is CanvasApiResult.Success)
        val notices = (result as CanvasApiResult.Success).value
        assertEquals(20, notices.size)
        assertTrue(notices.all { CanvasUrlPolicy.isAllowedWebUrl(it.originalUrl) })
        assertTrue(notices.all { !it.body.contains("<p>") && !it.body.contains("<script") })
        assertTrue(notices.any { it.author == null })
        assertTrue(notices.all { it.postedAtEpochMs > 0L && it.createdAtEpochMs > 0L })
        assertFalse(notices.first().summary.isBlank())
    }

    @Test fun liveCanvasNetworkWithUserTokenIfProvided() = runBlocking {
        val path = System.getenv("TJ_CANVAS_TOKEN_FILE") ?: return@runBlocking
        val token = File(path).readText().trim()
        val client = CanvasApiClient()
        val coursesResult = client.fetchCourses(token)
        assertTrue(coursesResult is CanvasApiResult.Success)
        val courses = (coursesResult as CanvasApiResult.Success).value
        assertTrue(courses.isNotEmpty())
        val now = System.currentTimeMillis()
        val noticesResult = client.fetchAnnouncements(
            token = token,
            courses = courses,
            startAtEpochMs = now - CanvasSyncPolicy.INITIAL_LOOKBACK_DAYS * 24 * 60 * 60 * 1000,
            endAtEpochMs = now,
        )
        assertTrue(noticesResult is CanvasApiResult.Success)
        assertTrue((noticesResult as CanvasApiResult.Success).value.isNotEmpty())

        val assignmentsResult = client.fetchAssignments(token, courses)
        assertTrue(assignmentsResult is CanvasApiResult.Success)
        val assignments = (assignmentsResult as CanvasApiResult.Success).value
        assertTrue(assignments.isNotEmpty())
        assertTrue(assignments.any { it.dueAtEpochMs != null })
        assertTrue(assignments.any { it.dueAtEpochMs == null })
        assertTrue(assignments.all { CanvasUrlPolicy.isAllowedWebUrl(it.originalUrl) })
        assertTrue(assignments.all { it.submissionTypes.isNotEmpty() })
    }
}
