package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssignmentTest {
    private class FakeTransport(
        private val responder: (String, Map<String, String>) -> CanvasHttpResponse,
    ) : CanvasHttpTransport {
        val requests = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse {
            requests += url
            return responder(url, headers)
        }
    }

    private fun response(body: String, link: String? = null) = CanvasHttpResponse(
        statusCode = 200,
        body = body,
        linkHeader = link,
        contentType = "application/json; charset=utf-8",
    )

    @Test fun onlyTrustedSchoolIdentityPageCanTriggerAutomaticLogin() {
        assertTrue(isSchoolIdentityPage("https://iam.tongji.edu.cn/login?service=one"))
        assertFalse(isSchoolIdentityPage("https://iam.tongji.edu.cn.example.org/login"))
        assertFalse(isSchoolIdentityPage("https://iam.tongji.edu.cn:8443/login"))
        assertFalse(isSchoolIdentityPage("http://iam.tongji.edu.cn/login"))
        assertFalse(isSchoolIdentityPage("https://1.tongji.edu.cn/workbench"))
    }

    @Test fun retryIdentityOnceOnlyOnTransientFailure() = runTest {
        for (status in listOf(503, 401, 429)) {
            val transport = FakeTransport { _, _ -> CanvasHttpResponse(status, "") }
            val result = assignmentDetails("5") { CanvasApiClient(transport) }
            assertTrue(result.items.isEmpty())
            assertEquals(if (status == 503) 2 else 1, transport.requests.size)
        }
    }

    @Test fun sessionChecksAccountBeforeReadingAndDoesNotSendBearer() = runTest {
        val transport = FakeTransport { url, headers ->
            assertTrue(url.endsWith("/users/self"))
            assertFalse("Authorization" in headers)
            assertEquals("example", headers["Cookie"])
            response("""while(1);{"id":"7"}""")
        }
        val web = CanvasApiClient(CanvasSessionTransport("example", transport))
        val result = assignmentDetails("8") { web }
        assertTrue(result.items.isEmpty())
        assertTrue(result.warning.orEmpty().contains("不一致"))
        assertEquals(1, transport.requests.size)
    }

    @Test fun sessionSupplementsCalendarWithoutDuplicatingUid() = runTest {
        val transport = FakeTransport { url, _ ->
            when {
                url.endsWith("/users/self") -> response("""{"id":"7"}""")
                url.contains("/courses?") -> response("""[{"id":"101","name":"课程"}]""")
                else -> response("""[{"id":"9","name":"作业","due_at":"2026-12-31T10:00:00Z",
                    "html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/9",
                    "submission":{"workflow_state":"submitted","submitted_at":"2026-12-30T10:00:00Z"}}]""")
            }
        }
        val web = CanvasApiClient(CanvasSessionTransport("example", transport))
        val detail = assignmentDetails("7") { web }.items.single()
        val calendar = detail.copy(remoteId = "calendar:9", courseId = "calendar", dateOnly = true,
            submissionState = null, submittedAtEpochMs = null, dueAtEpochMs = detail.dueAtEpochMs!! + 1000)
        val old = AssignmentMerge.mergeCalendar("a", listOf(calendar), emptyList(), 1)
        val row = AssignmentMerge.mergeFeeds("a", listOf(calendar), listOf(detail), old, 2).single()
        assertEquals("101:9", row.remoteId)
        assertEquals("已提交", assignmentSubmissionLabel(row))
        assertEquals(detail.dueAtEpochMs, row.dueAtEpochMs)
        val retry = AssignmentMerge.mergeFeeds("a", listOf(calendar), emptyList(), listOf(row), 3).single()
        assertEquals(detail.dueAtEpochMs, retry.dueAtEpochMs)
        assertEquals("已提交", assignmentSubmissionLabel(retry))
    }

    @Test fun assignmentsMapDueDatesSubmissionAndPagination() = runTest {
        val next = "https://canvas.tongji.edu.cn/api/v1/courses/101/assignments?page=2"
        val pageOne = """
            [
              {"id":"11","name":"作业一","description":"<p>提交 <b>PDF</b></p>","published":true,
               "due_at":"2026-12-31T15:59:00Z","lock_at":"2027-01-01T15:59:00Z","unlock_at":"2026-12-20T16:00:00Z",
               "html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/11","points_possible":50,
               "submission_types":["online_upload"],"omit_from_final_grade":false,
               "submission":{"workflow_state":"unsubmitted","submitted_at":null,"excused":false,"score":99,"grade":"99"}},
              {"id":"12","name":"未设截止时间","description":"","published":true,
               "due_at":null,"lock_at":"2026-11-10T15:59:59Z","unlock_at":null,
               "html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/12","points_possible":0,
               "submission_types":["online_text_entry"],"omit_from_final_grade":true,
               "submission":{"workflow_state":"submitted","submitted_at":"2026-11-09T12:00:00Z","excused":false}},
              {"id":"13","name":"未发布","description":"x","published":false,"due_at":"2026-12-01T00:00:00Z",
               "html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/13"}
            ]
        """.trimIndent()
        val pageTwo = """
            [{"id":"14","name":"第二页作业","description":"<p>下一页</p>","published":true,
              "due_at":"2027-01-03T15:59:00Z","html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/14",
              "points_possible":100,"submission_types":["online_quiz"],
              "submission":{"workflow_state":"pending_review","submitted_at":"2026-12-19T12:24:50Z","excused":null}}]
        """.trimIndent()
        val transport = FakeTransport { url, _ ->
            if ("page=2" in url) response(pageTwo) else response(pageOne, """<$next>; rel="next"""")
        }
        val courses = listOf(CanvasCourse("101", "课程一", "C1", "available", false))
        val result = CanvasApiClient(transport).fetchAssignments("test-token", courses)
        assertTrue(result is CanvasApiResult.Success)
        val assignments = (result as CanvasApiResult.Success).value
        assertEquals(listOf("101:11", "101:12", "101:14"), assignments.map { it.remoteId })
        val first = assignments[0]
        assertEquals("作业一", first.title)
        assertEquals("提交 PDF", first.description)
        assertEquals(Instant.parse("2026-12-31T15:59:00Z").toEpochMilli(), first.dueAtEpochMs)
        assertEquals(Instant.parse("2027-01-01T15:59:00Z").toEpochMilli(), first.lockAtEpochMs)
        assertEquals(listOf("online_upload"), first.submissionTypes)
        assertEquals(50.0, first.pointsPossible!!, 0.0)
        assertEquals("unsubmitted", first.submissionState)
        assertNull(first.submittedAtEpochMs)
        assertEquals("https://canvas.tongji.edu.cn/courses/101/assignments/11", first.originalUrl)
        assertNull(assignments[1].dueAtEpochMs)
        assertTrue(assignments[1].omitFromFinalGrade)
        assertEquals("submitted", assignments[1].submissionState)
        assertEquals(Instant.parse("2026-11-09T12:00:00Z").toEpochMilli(), assignments[1].submittedAtEpochMs)
        assertEquals(2, transport.requests.size)
        assertTrue(transport.requests.first().contains("/courses/101/assignments?"))
        assertTrue(transport.requests.first().contains("include%5B%5D=submission"))
        assertTrue(transport.requests.first().contains("order_by=due_at"))
        assertTrue(transport.requests.first().contains("published=true"))
    }

    @Test fun assignmentNextLinkOutsideCanvasIsRejected() = runTest {
        val transport = FakeTransport { _, _ ->
            response(
                """[{"id":"1","name":"作业","published":true,"html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/1"}]""",
                """<https://evil.example/api/v1/courses/101/assignments?page=2>; rel="next"""",
            )
        }
        val result = CanvasApiClient(transport).fetchAssignments(
            "token",
            listOf(CanvasCourse("101", "课程一", "", "available", false)),
        )
        assertEquals(CanvasErrorCategory.FORMAT, (result as CanvasApiResult.Failure).category)
        assertEquals(1, transport.requests.size)
    }

    @Test fun invalidAssignmentFieldsAreFormatFailures() = runTest {
        val badTime = CanvasApiClient(
            FakeTransport { _, _ ->
                response(
                    """[{"id":"1","name":"作业","published":true,"due_at":"not-a-date",
                       "html_url":"https://canvas.tongji.edu.cn/courses/101/assignments/1"}]""",
                )
            },
        ).fetchAssignments("token", listOf(CanvasCourse("101", "课程一", "", "available", false)))
        assertEquals(CanvasErrorCategory.FORMAT, (badTime as CanvasApiResult.Failure).category)

        val badUrl = CanvasApiClient(
            FakeTransport { _, _ ->
                response(
                    """[{"id":"1","name":"作业","published":true,"html_url":"https://evil.example/x"}]""",
                )
            },
        ).fetchAssignments("token", listOf(CanvasCourse("101", "课程一", "", "available", false)))
        assertEquals(CanvasErrorCategory.FORMAT, (badUrl as CanvasApiResult.Failure).category)
    }

    @Test fun assignmentMergeUpdatesContentAndKeepsFirstSeen() {
        val old = AssignmentEntity(
            sourceId = CANVAS_SOURCE_ID,
            accountKey = "account",
            remoteId = "101:1",
            courseId = "101",
            courseName = "课程一",
            title = "旧作业",
            description = "旧说明",
            dueAtEpochMs = 1_000L,
            lockAtEpochMs = null,
            unlockAtEpochMs = null,
            pointsPossible = 10.0,
            submissionTypes = "online_upload",
            originalUrl = "https://canvas.tongji.edu.cn/courses/101/assignments/1",
            omitFromFinalGrade = false,
            submittedAtEpochMs = null,
            submissionState = "unsubmitted",
            excused = false,
            contentHash = "old",
            firstSeenAtEpochMs = 111L,
            fetchedAtEpochMs = 100L,
        )
        val updated = CanvasIncomingAssignment(
            remoteId = "101:1",
            courseId = "101",
            courseName = "课程一",
            title = "新作业",
            description = "新说明",
            dueAtEpochMs = 2_000L,
            lockAtEpochMs = 3_000L,
            unlockAtEpochMs = null,
            pointsPossible = 20.0,
            submissionTypes = listOf("online_upload", "online_text_entry"),
            originalUrl = "https://canvas.tongji.edu.cn/courses/101/assignments/1",
            omitFromFinalGrade = false,
            submittedAtEpochMs = 1_500L,
            submissionState = "submitted",
            excused = false,
            contentHash = "new",
        )
        val added = updated.copy(remoteId = "101:2", title = "新作业二", contentHash = "new2")
        val result = AssignmentMerge.merge("account", listOf(updated, added), listOf(old), 500L)
        assertEquals(1, result.newCount)
        assertEquals(1, result.updatedCount)
        val merged = result.assignments.first()
        assertEquals("新作业", merged.title)
        assertEquals("新说明", merged.description)
        assertEquals(2_000L, merged.dueAtEpochMs)
        assertEquals("online_upload,online_text_entry", merged.submissionTypes)
        assertEquals(111L, merged.firstSeenAtEpochMs)
        assertEquals(500L, merged.fetchedAtEpochMs)
        assertEquals(500L, result.assignments[1].firstSeenAtEpochMs)
    }

    @Test fun deadlineAndSubmissionLabelsAreHumanReadable() {
        val now = 1_000_000_000L
        assertEquals("未设截止时间", assignmentDeadlineLabel(null, now))
        assertEquals("已截止", assignmentDeadlineLabel(now - 1L, now))
        assertEquals("剩余不足 1 分钟", assignmentDeadlineLabel(now + 1L, now))
        assertEquals("剩余 1 小时 30 分钟", assignmentDeadlineLabel(now + 90L * 60L * 1000L, now))
        assertEquals("剩余 1 天 1 小时", assignmentDeadlineLabel(now + 25L * 60L * 60L * 1000L, now))
        assertEquals("剩余 2 天 1 小时", assignmentDeadlineLabel(now + 49L * 60L * 60L * 1000L, now))

        val base = AssignmentEntity(
            sourceId = CANVAS_SOURCE_ID, accountKey = "a", remoteId = "1", courseId = "c",
            courseName = "课程", title = "作业", description = "", dueAtEpochMs = null,
            lockAtEpochMs = null, unlockAtEpochMs = null, pointsPossible = null,
            submissionTypes = "", originalUrl = "https://canvas.tongji.edu.cn/courses/1/assignments/1",
            omitFromFinalGrade = false, submittedAtEpochMs = null, submissionState = "unsubmitted",
            excused = false, contentHash = "h", firstSeenAtEpochMs = 1L, fetchedAtEpochMs = 1L,
        )
        assertEquals("未提交", assignmentSubmissionLabel(base))
        assertEquals("已提交", assignmentSubmissionLabel(base.copy(submittedAtEpochMs = 5L)))
        assertEquals("已免交", assignmentSubmissionLabel(base.copy(excused = true)))
        assertFalse(assignmentCompleted(base))
        assertTrue(assignmentCompleted(base.copy(submittedAtEpochMs = 5L)))
        assertTrue(assignmentCompleted(base.copy(submissionState = "graded")))
        assertTrue(assignmentCompleted(base.copy(excused = true)))
        assertFalse(assignmentDeadlineLabel(now + 3_600_000L, now).isBlank())
    }

    @Test fun assignmentCompletedCoversEveryTerminalStateAndRejectsActiveOnes() {
        val base = AssignmentEntity(
            sourceId = CANVAS_SOURCE_ID, accountKey = "a", remoteId = "1", courseId = "c",
            courseName = "课程", title = "作业", description = "", dueAtEpochMs = null,
            lockAtEpochMs = null, unlockAtEpochMs = null, pointsPossible = null,
            submissionTypes = "", originalUrl = "https://canvas.tongji.edu.cn/courses/1/assignments/1",
            omitFromFinalGrade = false, submittedAtEpochMs = null, submissionState = "unsubmitted",
            excused = false, contentHash = "h", firstSeenAtEpochMs = 1L, fetchedAtEpochMs = 1L,
        )
        assertTrue(assignmentCompleted(base.copy(submissionState = "submitted")))
        assertTrue(assignmentCompleted(base.copy(submissionState = "pending_review")))
        assertTrue(assignmentCompleted(base.copy(submissionState = "graded")))
        assertFalse(assignmentCompleted(base.copy(submissionState = "in_progress")))
        assertFalse(assignmentCompleted(base.copy(submissionState = null)))
        assertFalse(assignmentCompleted(base.copy(excused = null)))
        assertTrue(assignmentCompleted(base.copy(submittedAtEpochMs = 7L, submissionState = "in_progress")))
        assertTrue(assignmentCompleted(base.copy(excused = true, submissionState = "unsubmitted")))
        assertNull(assignmentSubmissionLabel(base.copy(submissionState = "in_progress")))
    }

    @Test fun assignmentMergeCountsUnchangedContentAsNoUpdate() {
        val old = AssignmentEntity(
            sourceId = CANVAS_SOURCE_ID,
            accountKey = "account",
            remoteId = "101:1",
            courseId = "101",
            courseName = "课程一",
            title = "旧作业",
            description = "旧说明",
            dueAtEpochMs = 1_000L,
            lockAtEpochMs = null,
            unlockAtEpochMs = null,
            pointsPossible = 10.0,
            submissionTypes = "online_upload",
            originalUrl = "https://canvas.tongji.edu.cn/courses/101/assignments/1",
            omitFromFinalGrade = false,
            submittedAtEpochMs = null,
            submissionState = "unsubmitted",
            excused = false,
            contentHash = "same",
            firstSeenAtEpochMs = 111L,
            fetchedAtEpochMs = 100L,
        )
        val incoming = CanvasIncomingAssignment(
            remoteId = "101:1",
            courseId = "101",
            courseName = "课程一",
            title = "旧作业",
            description = "旧说明",
            dueAtEpochMs = 1_000L,
            lockAtEpochMs = null,
            unlockAtEpochMs = null,
            pointsPossible = 10.0,
            submissionTypes = listOf("online_upload"),
            originalUrl = "https://canvas.tongji.edu.cn/courses/101/assignments/1",
            omitFromFinalGrade = false,
            submittedAtEpochMs = null,
            submissionState = "unsubmitted",
            excused = false,
            contentHash = "same",
        )
        val result = AssignmentMerge.merge("account", listOf(incoming), listOf(old), 500L)
        assertEquals(0, result.newCount)
        assertEquals(0, result.updatedCount)
        val merged = result.assignments.single()
        assertEquals("same", merged.contentHash)
        assertEquals(111L, merged.firstSeenAtEpochMs)
        assertEquals(500L, merged.fetchedAtEpochMs)

        val marked = old.copy(dueAtEpochMs = null, locallyCompleted = true)
        val undated = incoming.copy(dueAtEpochMs = null)
        val refreshed = AssignmentMerge.merge("account", listOf(undated), listOf(marked), 600L).assignments.single()
        assertTrue(refreshed.locallyCompleted)
        assertTrue(assignmentCompleted(refreshed))
        assertTrue(refreshed.canMarkComplete())
        assertFalse(assignmentCompleted(refreshed.copy(locallyCompleted = false)))
        val dated = AssignmentMerge.merge("account", listOf(incoming), listOf(marked), 600L).assignments.single()
        assertFalse(dated.locallyCompleted)
        assertFalse(dated.canMarkComplete())
        val submitted = undated.copy(submissionState = "submitted")
        val confirmed = AssignmentMerge.merge("account", listOf(submitted), listOf(marked), 600L).assignments.single()
        assertFalse(confirmed.locallyCompleted)
        assertFalse(confirmed.canMarkComplete())
        assertTrue(assignmentCompleted(confirmed))
    }

    @Test fun deadlineLabelRoundsAtExactHourAndDayBoundaries() {
        val now = 1_000_000_000L
        val hour = 60L * 60L * 1000L
        val day = 24L * hour
        assertEquals("剩余 1 小时", assignmentDeadlineLabel(now + hour, now))
        assertEquals("剩余 1 天", assignmentDeadlineLabel(now + day, now))
        assertEquals("剩余 2 天", assignmentDeadlineLabel(now + 2 * day, now))
        assertEquals("剩余 2 天", assignmentDeadlineLabel(now + 2 * day + 1, now))
        assertEquals("剩余 7 天", assignmentDeadlineLabel(now + 7 * day, now))
        assertEquals("剩余 7 天", assignmentDeadlineLabel(now + 7 * day + 1, now))
    }

    @Test fun futureTerminalStateWithoutSubmissionStaysActiveForReminders() {
        val now = 1_000_000_000L
        val base = AssignmentEntity(
            sourceId = CANVAS_SOURCE_ID, accountKey = "a", remoteId = "1", courseId = "c",
            courseName = "课程", title = "作业", description = "", dueAtEpochMs = now + 60_000L,
            lockAtEpochMs = null, unlockAtEpochMs = null, pointsPossible = null,
            submissionTypes = "", originalUrl = "https://canvas.tongji.edu.cn/courses/1/assignments/1",
            omitFromFinalGrade = false, submittedAtEpochMs = null, submissionState = "graded",
            excused = false, contentHash = "h", firstSeenAtEpochMs = 1L, fetchedAtEpochMs = 1L,
        )
        val row = TaskRow(Todo(title = "确认中"), assignment = base)
        val board = Inbox(listOf(row))
        assertEquals(row, board.completionTarget(row.task.id, now))
        assertEquals(null, board.completionTarget(row.task.id, now + 60_001))
        assertFalse(assignmentCompleted(base, now))
        for (state in listOf("graded", "submitted", "pending_review")) {
            val pending = base.copy(submissionState = state)
            assertEquals("未提交", assignmentSubmissionLabel(pending, now))
            assertEquals("已提交", assignmentSubmissionLabel(pending.copy(submittedAtEpochMs = now), now))
        }
        assertFalse(assignmentCompleted(base.copy(submissionState = "pending_review"), now))
        assertTrue(assignmentCompleted(base.copy(submittedAtEpochMs = 5L), now))
        assertTrue(assignmentCompleted(base.copy(dueAtEpochMs = now - 1L), now))
        assertTrue(assignmentCompleted(base.copy(dueAtEpochMs = null), now))
        assertTrue(assignmentCompleted(base.copy(excused = true), now))
    }
}
