package com.toddvibeslop.tjinformationaggregation.notices

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

data class CanvasHttpResponse(
    val statusCode: Int,
    val body: String,
    val linkHeader: String? = null,
    val retryAfterHeader: String? = null,
    val contentType: String? = null,
    val authenticateHeader: String? = null,
)

interface CanvasHttpTransport {
    suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse
}

class CanvasResponseTooLargeException : IOException("Canvas response exceeded the limit")

class UrlConnectionCanvasHttpTransport : CanvasHttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse = withContext(Dispatchers.IO) {
        require(CanvasUrlPolicy.isAllowedApiUrl(url)) { "Canvas API URL is outside the allowlist" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let { readLimited(it) }.orEmpty()
            CanvasHttpResponse(
                statusCode = status,
                body = body,
                linkHeader = headerValues(connection, "Link"),
                retryAfterHeader = headerValues(connection, "Retry-After"),
                contentType = headerValues(connection, "Content-Type"),
            )
        } finally {
            connection.disconnect()
        }
    }

    internal data class FeedResponse(val text: String?, val modified: Long)

    internal fun readFeed(url: String, since: Long = 0L): FeedResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            if (since > 0L) connection.ifModifiedSince = since
            val code = connection.responseCode
            if (code == 304 && since > 0L) return FeedResponse(null, since)
            check(code == 200)
            return FeedResponse(connection.inputStream.use { readLimited(it) }, connection.lastModified)
        } finally {
            connection.disconnect()
        }
    }

    private fun headerValues(connection: HttpURLConnection, name: String): String? =
        connection.headerFields.entries
            .firstOrNull { it.key?.equals(name, ignoreCase = true) == true }
            ?.value
            ?.filterNotNull()
            ?.joinToString(", ")
            ?.takeIf { it.isNotBlank() }

    internal fun readLimited(stream: InputStream): String {
        val result = StringBuilder()
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            val buffer = CharArray(8_192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                result.append(buffer, 0, count)
                if (result.length > CanvasSyncPolicy.MAX_RESPONSE_CHARS) {
                    throw CanvasResponseTooLargeException()
                }
            }
        }
        return result.toString()
    }
}

class CanvasApiClient(
    private val transport: CanvasHttpTransport = UrlConnectionCanvasHttpTransport(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val identityUrl = "${CanvasUrlPolicy.ORIGIN}/api/v1/users/self"

    suspend fun fetchIdentity(token: String): CanvasApiResult<String> {
        val response = when (val result = request(token, identityUrl)) {
            is CanvasApiResult.Failure -> return result
            is CanvasApiResult.Success -> result.value
        }
        val id = if (isJson(response.contentType)) {
            runCatching { json.decodeFromString<UserDto>(response.body).id?.content }.getOrNull()
        } else null
        return if (id.isNullOrBlank() || !id.all { it in '0'..'9' }) CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
        else CanvasApiResult.Success(id)
    }

    suspend fun fetchCourses(token: String): CanvasApiResult<List<CanvasCourse>> {
        val initial = "${CanvasUrlPolicy.ORIGIN}/api/v1/courses" +
            "?enrollment_type=student&enrollment_state=active&per_page=${CanvasSyncPolicy.PER_PAGE}"
        val result = mutableListOf<CanvasCourse>()
        var next: String? = initial
        val seen = hashSetOf<String>()
        var pages = 0
        while (next != null) {
            if (pages >= CanvasSyncPolicy.MAX_PAGES) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            if (!seen.add(next) || !CanvasUrlPolicy.isAllowedApiUrl(next) || hasAccessTokenParam(next)) {
                return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            }
            pages += 1
            val response = when (val fetched = request(token, next)) {
                is CanvasApiResult.Failure -> return fetched
                is CanvasApiResult.Success -> fetched.value
            }
            if (!isJson(response.contentType)) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            val page = try {
                json.decodeFromString<List<CourseDto>>(response.body)
            } catch (_: Exception) {
                return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            }
            page.forEach { dto ->
                val id = dto.id?.trim().orEmpty()
                val name = dto.name?.trim().orEmpty()
                if (id.isEmpty() || name.isEmpty()) {
                    return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                }
                result += CanvasCourse(
                    id = id,
                    name = name,
                    courseCode = dto.courseCode?.trim().orEmpty(),
                    workflowState = dto.workflowState?.trim().orEmpty(),
                    accessRestrictedByDate = dto.accessRestrictedByDate == true,
                )
            }
            next = CanvasLinkHeader.next(response.linkHeader)
        }
        return CanvasApiResult.Success(result.distinctBy { it.id })
    }

    suspend fun fetchAnnouncements(
        token: String,
        courses: List<CanvasCourse>,
        startAtEpochMs: Long,
        endAtEpochMs: Long,
    ): CanvasApiResult<List<CanvasIncomingNotice>> {
        if (courses.isEmpty()) return CanvasApiResult.Failure(CanvasErrorCategory.NO_COURSES)
        val byContext = courses.associateBy { "course_${it.id}" }
        val params = mutableListOf<Pair<String, String>>()
        courses.forEach { params += "context_codes[]" to "course_${it.id}" }
        params += "start_date" to Instant.ofEpochMilli(startAtEpochMs).toString()
        params += "end_date" to Instant.ofEpochMilli(endAtEpochMs).toString()
        params += "active_only" to "true"
        params += "per_page" to CanvasSyncPolicy.PER_PAGE.toString()
        val query = params.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, Charsets.UTF_8.name()) + "=" + URLEncoder.encode(value, Charsets.UTF_8.name())
        }
        var next: String? = "${CanvasUrlPolicy.ORIGIN}/api/v1/announcements?$query"
        val seen = hashSetOf<String>()
        val byRemoteId = linkedMapOf<String, CanvasIncomingNotice>()
        var pages = 0
        while (next != null) {
            if (pages >= CanvasSyncPolicy.MAX_PAGES) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            if (!seen.add(next) || !CanvasUrlPolicy.isAllowedApiUrl(next) || hasAccessTokenParam(next)) {
                return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            }
            pages += 1
            val response = when (val fetched = request(token, next)) {
                is CanvasApiResult.Failure -> return fetched
                is CanvasApiResult.Success -> fetched.value
            }
            if (!isJson(response.contentType)) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            val page = try {
                json.decodeFromString<List<AnnouncementDto>>(response.body)
            } catch (_: Exception) {
                return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            }
            page.forEach { dto ->
                if (dto.published == false) return@forEach
                val mapped = mapAnnouncement(dto, byContext) ?: return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                byRemoteId[mapped.remoteId] = mapped
                if (byRemoteId.size > CanvasSyncPolicy.MAX_ANNOUNCEMENTS) {
                    return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                }
            }
            next = CanvasLinkHeader.next(response.linkHeader)
        }
        return CanvasApiResult.Success(byRemoteId.values.toList())
    }

    suspend fun fetchAssignments(
        token: String,
        courses: List<CanvasCourse>,
    ): CanvasApiResult<List<CanvasIncomingAssignment>> {
        if (courses.isEmpty()) return CanvasApiResult.Failure(CanvasErrorCategory.NO_COURSES)
        val byRemoteId = linkedMapOf<String, CanvasIncomingAssignment>()
        courses.forEach { course ->
            if (!course.id.matches(Regex("""[A-Za-z0-9_-]+"""))) {
                return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
            }
            val courseId = URLEncoder.encode(course.id, Charsets.UTF_8.name())
            var next: String? = "${CanvasUrlPolicy.ORIGIN}/api/v1/courses/$courseId/assignments" +
                "?per_page=${CanvasSyncPolicy.PER_PAGE}&order_by=due_at&order=asc&published=true" +
                "&include%5B%5D=submission"
            val seen = hashSetOf<String>()
            var pages = 0
            while (next != null) {
                if (pages >= CanvasSyncPolicy.MAX_PAGES) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                if (!seen.add(next) || !CanvasUrlPolicy.isAllowedApiUrl(next) || hasAccessTokenParam(next)) {
                    return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                }
                pages += 1
                val response = when (val fetched = request(token, next)) {
                    is CanvasApiResult.Failure -> return fetched
                    is CanvasApiResult.Success -> fetched.value
                }
                if (!isJson(response.contentType)) return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                val page = try {
                    json.decodeFromString<List<AssignmentDto>>(response.body)
                } catch (_: Exception) {
                    return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                }
                page.forEach { dto ->
                    if (dto.published == false) return@forEach
                    val mapped = mapAssignment(dto, course)
                        ?: return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                    byRemoteId[mapped.remoteId] = mapped
                    if (byRemoteId.size > CanvasSyncPolicy.MAX_ANNOUNCEMENTS) {
                        return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
                    }
                }
                next = CanvasLinkHeader.next(response.linkHeader)
            }
        }
        return CanvasApiResult.Success(byRemoteId.values.toList())
    }

    private suspend fun request(token: String, url: String): CanvasApiResult<CanvasHttpResponse> {
        val response = try {
            transport.get(
                url,
                buildMap {
                    if (token.isNotEmpty()) put("Authorization", "Bearer $token")
                    put("Accept", "application/json+canvas-string-ids")
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: CanvasResponseTooLargeException) {
            return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
        } catch (_: IOException) {
            return CanvasApiResult.Failure(CanvasErrorCategory.NETWORK)
        } catch (_: Exception) {
            return CanvasApiResult.Failure(CanvasErrorCategory.NETWORK)
        }
        if (response.body.length > CanvasSyncPolicy.MAX_RESPONSE_CHARS) {
            return CanvasApiResult.Failure(CanvasErrorCategory.FORMAT)
        }
        return when (response.statusCode) {
            200 -> CanvasApiResult.Success(response)
            401 -> when {
                url == identityUrl -> CanvasApiResult.Failure(
                    if (response.authenticateHeader.isNullOrBlank()) CanvasErrorCategory.FORBIDDEN
                    else CanvasErrorCategory.AUTH,
                )
                else -> when (val identity = fetchIdentity(token)) {
                    is CanvasApiResult.Success -> CanvasApiResult.Failure(CanvasErrorCategory.FORBIDDEN)
                    is CanvasApiResult.Failure -> identity
                }
            }
            403 -> CanvasApiResult.Failure(CanvasErrorCategory.FORBIDDEN)
            429 -> CanvasApiResult.Failure(
                CanvasErrorCategory.RATE_LIMIT,
                CanvasRetryPolicy.retryAfterMillis(response.retryAfterHeader, now()) / 1000L,
            )
            in 500..599 -> CanvasApiResult.Failure(CanvasErrorCategory.SERVER)
            else -> CanvasApiResult.Failure(CanvasErrorCategory.UNKNOWN)
        }
    }

    private fun mapAnnouncement(
        dto: AnnouncementDto,
        courses: Map<String, CanvasCourse>,
    ): CanvasIncomingNotice? {
        val id = dto.id?.trim().orEmpty()
        val contextCode = dto.contextCode?.trim().orEmpty()
        val course = courses[contextCode] ?: return null
        val title = dto.title?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        if (id.isEmpty() || title.isEmpty()) return null
        val created = dto.createdAt?.let(::parseTimestamp)
        val posted = dto.postedAt?.let(::parseTimestamp) ?: created ?: return null
        val createdAt = created ?: posted
        val url = dto.htmlUrl?.let(CanvasUrlPolicy::normalizedWebUrl) ?: return null
        val plain = CanvasHtml.toPlainText(dto.message.orEmpty()).take(CanvasSyncPolicy.MAX_BODY_CHARS)
        val author = dto.author?.displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: dto.userName?.trim()?.takeIf { it.isNotEmpty() }
        val hash = CanvasHtml.sha256("$title\n$plain")
        return CanvasIncomingNotice(
            remoteId = "$contextCode:$id",
            courseId = course.id,
            courseName = course.name,
            title = title.take(500),
            summary = CanvasHtml.summary(plain),
            body = plain,
            author = author,
            originalUrl = url,
            postedAtEpochMs = posted,
            createdAtEpochMs = createdAt,
            contentHash = hash,
        )
    }

    private fun mapAssignment(
        dto: AssignmentDto,
        course: CanvasCourse,
    ): CanvasIncomingAssignment? {
        val id = dto.id?.trim().orEmpty()
        val title = dto.name?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        if (id.isEmpty() || title.isEmpty()) return null
        val url = dto.htmlUrl?.let(CanvasUrlPolicy::normalizedWebUrl) ?: return null
        if (!url.contains("/assignments/")) return null
        val due = dto.dueAt?.let { parseTimestamp(it) ?: return null }
        val lock = dto.lockAt?.let { parseTimestamp(it) ?: return null }
        val unlock = dto.unlockAt?.let { parseTimestamp(it) ?: return null }
        val submission = dto.submission
        val submittedAt = submission?.submittedAt?.let { parseTimestamp(it) ?: return null }
        val submissionState = submission?.workflowState?.trim()?.takeIf { it.isNotEmpty() }
        val description = CanvasHtml.toPlainText(dto.description.orEmpty()).take(CanvasSyncPolicy.MAX_BODY_CHARS)
        val types = dto.submissionTypes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val hash = CanvasHtml.sha256(
            listOf(
                title,
                description,
                due?.toString().orEmpty(),
                lock?.toString().orEmpty(),
                unlock?.toString().orEmpty(),
                dto.pointsPossible?.toString().orEmpty(),
                types.joinToString(","),
                submittedAt?.toString().orEmpty(),
                submissionState.orEmpty(),
                submission?.excused?.toString().orEmpty(),
            ).joinToString("\n"),
        )
        return CanvasIncomingAssignment(
            remoteId = "${course.id}:$id",
            courseId = course.id,
            courseName = course.name,
            title = title.take(500),
            description = description,
            dueAtEpochMs = due,
            lockAtEpochMs = lock,
            unlockAtEpochMs = unlock,
            pointsPossible = dto.pointsPossible,
            submissionTypes = types,
            originalUrl = url,
            omitFromFinalGrade = dto.omitFromFinalGrade == true,
            submittedAtEpochMs = submittedAt,
            submissionState = submissionState,
            excused = submission?.excused,
            contentHash = hash,
        )
    }

    private fun parseTimestamp(raw: String): Long? {
        if (raw.isBlank()) return null
        return runCatching { Instant.parse(raw).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .getOrNull()
    }

    private fun isJson(contentType: String?): Boolean =
        contentType?.contains("json", ignoreCase = true) == true

    private fun hasAccessTokenParam(url: String): Boolean {
        val query = runCatching { URI(url).rawQuery }.getOrNull().orEmpty()
        return query.split('&').any { it.substringBefore('=').equals("access_token", ignoreCase = true) }
    }

    @Serializable
    private data class UserDto(val id: JsonPrimitive? = null)

    @Serializable
    private data class CourseDto(
        val id: String? = null,
        val name: String? = null,
        @SerialName("course_code") val courseCode: String? = null,
        @SerialName("workflow_state") val workflowState: String? = null,
        @SerialName("access_restricted_by_date") val accessRestrictedByDate: Boolean? = null,
    )

    @Serializable
    private data class AuthorDto(
        @SerialName("display_name") val displayName: String? = null,
    )

    @Serializable
    private data class AnnouncementDto(
        val id: String? = null,
        val title: String? = null,
        val message: String? = null,
        val published: Boolean? = null,
        @SerialName("context_code") val contextCode: String? = null,
        @SerialName("posted_at") val postedAt: String? = null,
        @SerialName("created_at") val createdAt: String? = null,
        @SerialName("html_url") val htmlUrl: String? = null,
        val author: AuthorDto? = null,
        @SerialName("user_name") val userName: String? = null,
    )

    @Serializable
    private data class AssignmentSubmissionDto(
        @SerialName("submitted_at") val submittedAt: String? = null,
        @SerialName("workflow_state") val workflowState: String? = null,
        val excused: Boolean? = null,
    )

    @Serializable
    private data class AssignmentDto(
        val id: String? = null,
        val name: String? = null,
        val description: String? = null,
        val published: Boolean? = null,
        @SerialName("due_at") val dueAt: String? = null,
        @SerialName("lock_at") val lockAt: String? = null,
        @SerialName("unlock_at") val unlockAt: String? = null,
        @SerialName("html_url") val htmlUrl: String? = null,
        @SerialName("points_possible") val pointsPossible: Double? = null,
        @SerialName("submission_types") val submissionTypes: List<String> = emptyList(),
        @SerialName("omit_from_final_grade") val omitFromFinalGrade: Boolean? = null,
        val submission: AssignmentSubmissionDto? = null,
    )
}
