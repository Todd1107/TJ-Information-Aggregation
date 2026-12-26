package com.toddvibeslop.tjinformationaggregation

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.UUID

class LocalCompletionTest {
    @Test fun manualCompletionSurvivesCloseAndReopen() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-" + UUID.randomUUID() + ".db"
        suspend fun withDatabase(block: suspend (NoticesDatabase) -> Unit) {
            val db = Room.databaseBuilder(ctx, NoticesDatabase::class.java, name).build()
            try {
                block(db)
            } finally {
                db.close()
            }
        }
        val item = AssignmentEntity(
            sourceId = "canvas", accountKey = "test", remoteId = "one",
            courseId = "course", courseName = "课程", title = "测试", description = "",
            dueAtEpochMs = null, lockAtEpochMs = null, unlockAtEpochMs = null,
            pointsPossible = null, submissionTypes = "", originalUrl = "",
            omitFromFinalGrade = false, submittedAtEpochMs = null, submissionState = null,
            excused = null, contentHash = "", firstSeenAtEpochMs = 123L, fetchedAtEpochMs = 123L,
        )
        try {
            withDatabase { db ->
                val dao = db.noticeDao()
                dao.upsertAssignments(listOf(item, item.copy(remoteId = "two", dueAtEpochMs = 900L)))
                assertEquals(1, dao.setAssignmentCompletion("canvas", "test", "one", true))
                assertEquals(0, dao.setAssignmentCompletion("canvas", "test", "two", true))
                assertEquals(0, dao.setAssignmentCompletion("canvas", "other", "one", false))
            }
            withDatabase { db ->
                val dao = db.noticeDao()
                assertTrue(dao.listAssignments("canvas", "test").single { it.remoteId == "one" }.locallyCompleted)
                assertEquals(1, dao.setAssignmentCompletion("canvas", "test", "one", false))
            }
            withDatabase { db -> assertTrue(db.noticeDao().listAssignments("canvas", "test").none { it.locallyCompleted }) }
        } finally {
            ctx.deleteDatabase(name)
            Unit
        }
    }
}
