package com.toddvibeslop.tjinformationaggregation.notices.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

const val ONE_SOURCE_ID = "tongji_one"
const val CANVAS_SOURCE_ID = "canvas"

@Entity(
    tableName = "notices",
    primaryKeys = ["sourceId", "accountKey", "remoteId"],
)
data class NoticeEntity(
    val sourceId: String,
    val accountKey: String,
    val remoteId: String,
    val courseId: String,
    val courseName: String,
    val title: String,
    val summary: String,
    val body: String,
    val author: String?,
    val originalUrl: String,
    val postedAtEpochMs: Long,
    val createdAtEpochMs: Long,
    val fetchedAtEpochMs: Long,
    val firstSeenAtEpochMs: Long,
    val contentHash: String,
    val isRead: Boolean,
    val readAtEpochMs: Long?,
)

@Entity(
    tableName = "assignments",
    primaryKeys = ["sourceId", "accountKey", "remoteId"],
)
data class AssignmentEntity(
    val sourceId: String,
    val accountKey: String,
    val remoteId: String,
    val courseId: String,
    val courseName: String,
    val title: String,
    val description: String,
    val dueAtEpochMs: Long?,
    val lockAtEpochMs: Long?,
    val unlockAtEpochMs: Long?,
    val pointsPossible: Double?,
    val submissionTypes: String,
    val originalUrl: String,
    val omitFromFinalGrade: Boolean,
    val submittedAtEpochMs: Long?,
    val submissionState: String?,
    val excused: Boolean?,
    val contentHash: String,
    val firstSeenAtEpochMs: Long,
    val fetchedAtEpochMs: Long,
    @ColumnInfo(defaultValue = "0") val locallyCompleted: Boolean = false,
) {
    private fun hasTerminalState() = submissionState in setOf("submitted", "graded", "pending_review")

    fun completedByCanvas(nowEpochMs: Long): Boolean {
        if (excused == true || submittedAtEpochMs != null) return true
        // Future quizzes can report a terminal state before a submission actually exists.
        return hasTerminalState() && (dueAtEpochMs == null || dueAtEpochMs < nowEpochMs)
    }

    fun canMarkComplete(): Boolean =
        dueAtEpochMs == null && submittedAtEpochMs == null && excused != true && !hasTerminalState()
}

@Entity(
    tableName = "canvas_courses",
    primaryKeys = ["sourceId", "accountKey", "courseId"],
)
data class CanvasCourseEntity(
    val sourceId: String,
    val accountKey: String,
    val courseId: String,
    val name: String,
    val courseCode: String,
    val workflowState: String,
    val accessRestrictedByDate: Boolean,
    val cachedAtEpochMs: Long,
)

@Entity(
    tableName = "notice_sync",
    primaryKeys = ["sourceId", "accountKey"],
)
data class NoticeSyncEntity(
    val sourceId: String,
    val accountKey: String,
    val lastAttemptAtEpochMs: Long? = null,
    val lastSuccessAtEpochMs: Long? = null,
    val lastErrorCategory: String? = null,
    val lastErrorMessage: String? = null,
    val consecutiveFailures: Int = 0,
    val cooldownUntilEpochMs: Long? = null,
    val requiresReauth: Boolean = false,
    val coursesCachedAtEpochMs: Long? = null,
)

@Entity(tableName = "notice_flags", primaryKeys = ["sourceId", "accountKey", "remoteId"])
data class NoticeFlags(
    val sourceId: String,
    val accountKey: String,
    val remoteId: String,
    val pinnedAt: Long? = null,
    val savedAt: Long? = null,
)

@Dao
interface NoticeDao {
    @Query("SELECT * FROM notice_flags")
    fun flags(): Flow<List<NoticeFlags>>

    @Query("SELECT * FROM notice_flags")
    suspend fun currentFlags(): List<NoticeFlags>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFlags(item: NoticeFlags)

    @Query("DELETE FROM notice_flags WHERE sourceId = :source AND accountKey = :account")
    suspend fun deleteFlags(source: String, account: String)

    @Query("SELECT DISTINCT accountKey FROM notice_sync WHERE sourceId = :source")
    suspend fun accounts(source: String): List<String>

    @Query(
        """SELECT * FROM notices
           WHERE sourceId = :sourceId AND accountKey = :accountKey
           ORDER BY postedAtEpochMs DESC, remoteId ASC""",
    )
    fun observeNotices(sourceId: String, accountKey: String): Flow<List<NoticeEntity>>

    @Query(
        """SELECT * FROM notices
           WHERE sourceId = :sourceId AND accountKey = :accountKey
           ORDER BY postedAtEpochMs DESC, remoteId ASC""",
    )
    suspend fun listNotices(sourceId: String, accountKey: String): List<NoticeEntity>

    @Query("""SELECT * FROM notices WHERE sourceId = :source AND accountKey = :account
        AND postedAtEpochMs >= :since ORDER BY postedAtEpochMs DESC, createdAtEpochMs DESC LIMIT 128""")
    suspend fun recentDevice(source: String, account: String, since: Long): List<NoticeEntity>

    @Query(
        """SELECT * FROM notices
           WHERE sourceId = :sourceId AND accountKey = :accountKey AND remoteId = :remoteId LIMIT 1""",
    )
    suspend fun findNotice(sourceId: String, accountKey: String, remoteId: String): NoticeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotices(notices: List<NoticeEntity>)

    @Query(
        """UPDATE notices SET isRead = :read, readAtEpochMs = :readAt
           WHERE sourceId = :sourceId AND accountKey = :accountKey AND remoteId = :remoteId""",
    )
    suspend fun setRead(
        sourceId: String,
        accountKey: String,
        remoteId: String,
        read: Boolean,
        readAt: Long?,
    ): Int

    @Query(
        """UPDATE notices SET isRead = 1, readAtEpochMs = :readAt
           WHERE sourceId = :sourceId AND accountKey = :accountKey""",
    )
    suspend fun markAllRead(sourceId: String, accountKey: String, readAt: Long): Int

    @Query("DELETE FROM notices WHERE sourceId = :sourceId AND accountKey = :accountKey")
    suspend fun deleteNotices(sourceId: String, accountKey: String): Int

    @Query(
        """SELECT * FROM assignments
           WHERE sourceId = :sourceId AND accountKey = :accountKey
           ORDER BY CASE WHEN dueAtEpochMs IS NULL THEN 1 ELSE 0 END, dueAtEpochMs ASC, remoteId ASC""",
    )
    fun observeAssignments(sourceId: String, accountKey: String): Flow<List<AssignmentEntity>>

    @Query(
        """SELECT * FROM assignments
           WHERE sourceId = :sourceId AND accountKey = :accountKey
           ORDER BY CASE WHEN dueAtEpochMs IS NULL THEN 1 ELSE 0 END, dueAtEpochMs ASC, remoteId ASC""",
    )
    suspend fun listAssignments(sourceId: String, accountKey: String): List<AssignmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssignments(assignments: List<AssignmentEntity>)

    @Query(
        """UPDATE assignments SET locallyCompleted = :completed
           WHERE sourceId = :sourceId AND accountKey = :accountKey AND remoteId = :remoteId
             AND dueAtEpochMs IS NULL AND submittedAtEpochMs IS NULL AND COALESCE(excused, 0) = 0
             AND COALESCE(submissionState, '') NOT IN ('submitted', 'graded', 'pending_review')""",
    )
    suspend fun setAssignmentCompletion(
        sourceId: String, accountKey: String, remoteId: String, completed: Boolean,
    ): Int

    @Query("DELETE FROM assignments WHERE sourceId = :sourceId AND accountKey = :accountKey AND remoteId = :id")
    suspend fun deleteAssignment(sourceId: String, accountKey: String, id: String)

    @Query("DELETE FROM assignments WHERE sourceId = :sourceId AND accountKey = :accountKey")
    suspend fun deleteAssignments(sourceId: String, accountKey: String): Int

    @Query(
        """SELECT * FROM canvas_courses
           WHERE sourceId = :sourceId AND accountKey = :accountKey
           ORDER BY name COLLATE NOCASE""",
    )
    suspend fun courses(sourceId: String, accountKey: String): List<CanvasCourseEntity>

    @Query(
        """SELECT COUNT(*) FROM canvas_courses
           WHERE sourceId = :sourceId AND accountKey = :accountKey""",
    )
    fun observeCourseCount(sourceId: String, accountKey: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourses(courses: List<CanvasCourseEntity>)

    @Query("DELETE FROM canvas_courses WHERE sourceId = :sourceId AND accountKey = :accountKey")
    suspend fun deleteCourses(sourceId: String, accountKey: String): Int

    @Query(
        """SELECT * FROM notice_sync
           WHERE sourceId = :sourceId AND accountKey = :accountKey LIMIT 1""",
    )
    fun observeSyncState(sourceId: String, accountKey: String): Flow<NoticeSyncEntity?>

    @Query(
        """SELECT * FROM notice_sync
           WHERE sourceId = :sourceId AND accountKey = :accountKey LIMIT 1""",
    )
    suspend fun syncState(sourceId: String, accountKey: String): NoticeSyncEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: NoticeSyncEntity)

    @Query("DELETE FROM notice_sync WHERE sourceId = :sourceId AND accountKey = :accountKey")
    suspend fun deleteSyncState(sourceId: String, accountKey: String): Int
}

@Database(
    entities = [NoticeEntity::class, AssignmentEntity::class, CanvasCourseEntity::class, NoticeSyncEntity::class, NoticeFlags::class],
    version = 4,
    exportSchema = false,
)
abstract class NoticesDatabase : RoomDatabase() {
    abstract fun noticeDao(): NoticeDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `assignments` (
                        `sourceId` TEXT NOT NULL,
                        `accountKey` TEXT NOT NULL,
                        `remoteId` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `courseName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `dueAtEpochMs` INTEGER,
                        `lockAtEpochMs` INTEGER,
                        `unlockAtEpochMs` INTEGER,
                        `pointsPossible` REAL,
                        `submissionTypes` TEXT NOT NULL,
                        `originalUrl` TEXT NOT NULL,
                        `omitFromFinalGrade` INTEGER NOT NULL,
                        `submittedAtEpochMs` INTEGER,
                        `submissionState` TEXT,
                        `excused` INTEGER,
                        `contentHash` TEXT NOT NULL,
                        `firstSeenAtEpochMs` INTEGER NOT NULL,
                        `fetchedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceId`, `accountKey`, `remoteId`)
                    )""".trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assignments ADD COLUMN locallyCompleted INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE notice_flags (
                    sourceId TEXT NOT NULL, accountKey TEXT NOT NULL, remoteId TEXT NOT NULL,
                    pinnedAt INTEGER, savedAt INTEGER, PRIMARY KEY(sourceId, accountKey, remoteId))""")
            }
        }

        @Volatile
        private var instance: NoticesDatabase? = null

        fun get(context: Context): NoticesDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NoticesDatabase::class.java,
                    "notices.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also { instance = it }
            }
    }
}
