package com.toddvibeslop.tjinformationaggregation.notices

enum class CanvasErrorCategory {
    AUTH,
    FORBIDDEN,
    RATE_LIMIT,
    NETWORK,
    SERVER,
    FORMAT,
    NO_COURSES,
    UNKNOWN,
}

sealed interface CanvasApiResult<out T> {
    data class Success<T>(val value: T) : CanvasApiResult<T>
    data class Failure(
        val category: CanvasErrorCategory,
        val retryAfterSeconds: Long? = null,
    ) : CanvasApiResult<Nothing>
}

data class CanvasCourse(
    val id: String,
    val name: String,
    val courseCode: String,
    val workflowState: String,
    val accessRestrictedByDate: Boolean,
)

data class CanvasIncomingNotice(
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
    val contentHash: String,
)

data class CanvasIncomingAssignment(
    val remoteId: String,
    val courseId: String,
    val courseName: String,
    val title: String,
    val description: String,
    val dueAtEpochMs: Long?,
    val lockAtEpochMs: Long?,
    val unlockAtEpochMs: Long?,
    val pointsPossible: Double?,
    val submissionTypes: List<String>,
    val originalUrl: String,
    val omitFromFinalGrade: Boolean,
    val submittedAtEpochMs: Long?,
    val submissionState: String?,
    val excused: Boolean?,
    val contentHash: String,
    val dateOnly: Boolean = false,
)

data class CanvasSyncOutcome(
    val success: Boolean,
    val message: String,
    val fetchedCount: Int = 0,
    val newCount: Int = 0,
    val updatedCount: Int = 0,
    val assignmentCount: Int = 0,
    val newAssignmentCount: Int = 0,
    val updatedAssignmentCount: Int = 0,
    val needsLegacyChoice: Boolean = false,
)

object CanvasSyncPolicy {
    const val PER_PAGE = 50
    const val INITIAL_LOOKBACK_DAYS = 120L
    const val OVERLAP_HOURS = 48L
    const val COURSE_CACHE_HOURS = 24L
    const val MAX_PAGES = 20
    const val MAX_ANNOUNCEMENTS = 1_000
    const val MAX_RESPONSE_CHARS = 2_000_000
    const val MAX_BODY_CHARS = 100_000

    fun initialStartEpochMs(nowEpochMs: Long): Long =
        nowEpochMs - INITIAL_LOOKBACK_DAYS * 24L * 60L * 60L * 1000L

    fun incrementalStartEpochMs(lastSuccessEpochMs: Long): Long =
        lastSuccessEpochMs - OVERLAP_HOURS * 60L * 60L * 1000L

    fun shouldRefreshCourses(cachedAtEpochMs: Long?, nowEpochMs: Long): Boolean =
        cachedAtEpochMs == null || nowEpochMs - cachedAtEpochMs >= COURSE_CACHE_HOURS * 60L * 60L * 1000L
}
