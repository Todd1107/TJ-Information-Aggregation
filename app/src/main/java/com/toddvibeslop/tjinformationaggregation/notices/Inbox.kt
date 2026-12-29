package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import android.content.SharedPreferences
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import com.toddvibeslop.tjinformationaggregation.school.data.RoomSchoolRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class Todo(
    val id: String = "local:" + UUID.randomUUID(),
    val title: String = "",
    val kind: String = OTHER,
    val day: String? = null,
    val time: String? = null,
    val end: String? = null,
    val place: String = "",
    val note: String = "",
    val done: Boolean = false,
    val dismissed: Boolean = false,
    val edited: Boolean = false,
) {
    val event get() = kind == MEETING || kind == TALK
    val local get() = id.startsWith("local:")
    val epoch get() = day?.let { LocalDate.parse(it).atTime(LocalTime.parse(time ?: "23:59"))
        .atZone(campusZone).toInstant().toEpochMilli() }

    fun inHistory(now: Long): Boolean {
        if (done) return true
        val until = schedule()?.endTime
        val cutoff = if (until == null) epoch else copy(time = until).epoch
        return cutoff != null && cutoff < now
    }

    fun schedule(): Change? {
        if (!event || day == null || time == null || done || dismissed) return null
        val until = end ?: minuteClock((clockMinute(time) + 60).coerceAtMost(1439))
        if (until <= time) return null
        return Change(ChangeKind.Personal, day, title = title, room = place, startTime = time,
            endTime = until, id = "todo:$id")
    }
}

internal fun SharedPreferences.todoEdits(): List<Todo> =
    Json.decodeFromString(getString("todo", null) ?: "[]")

internal fun SharedPreferences.saveTodos(tasks: List<Todo>) =
    edit().putString("todo", Json.encodeToString(tasks)).apply()

internal data class TaskRow(val task: Todo, val notices: List<NoticeEntity> = emptyList(),
                            val assignment: AssignmentEntity? = null, val course: String = "") {
    val sources get() = (listOfNotNull(assignment?.let { "Canvas" }) + notices.map { it.platform() })
        .distinct().joinToString("、").ifEmpty { "手动添加" }
    val stamp get() = notices.maxOfOrNull { it.postedAtEpochMs } ?: assignment?.firstSeenAtEpochMs ?: 0L
}

internal data class Inbox(val tasks: List<TaskRow> = emptyList(),
    val messages: List<List<NoticeEntity>> = emptyList()) {
    val appointments = tasks.mapNotNull { it.task.schedule() }
    val byNotice = tasks.flatMap { row -> row.notices.map { it.identity to row } }.toMap()
}

internal fun NoticeEntity.taskId() = CanvasHtml.sha256("$sourceId:$accountKey:$remoteId")
internal fun NoticeEntity.asTodo() = Todo(taskId(), title.take(64))
internal fun NoticeEntity.recent(now: Long) = postedAtEpochMs in (now - 30L * 86400000L)..now
private val punctuation = Regex("""@全体成员|@所有人|转发[:：]?|[^\p{L}\p{N}]""")
private fun String.normalized() = lowercase().replace(punctuation, "")

private fun NoticeEntity.classify(courses: List<String>): Recognition? {
    val chat = PushSource.entries.any { it.chat && it.packageName == courseId }
    val text = if (chat) body else "$title\n$body"
    return recognize(text, Instant.ofEpochMilli(postedAtEpochMs).atZone(campusZone).toLocalDate(),
        if (chat) title else courseName, author.orEmpty(), courses, chat)
}

// Keep every original for links and manual corrections. Don't merge distinct Canvas assignments.
internal fun inbox(notices: List<NoticeEntity>, assignments: List<AssignmentEntity>,
                   courses: List<String>, edits: List<Todo>, now: Long = System.currentTimeMillis()): Inbox {
    val overrides = edits.associateBy { it.id }
    val tasks = mutableListOf<TaskRow>()
    val messages = mutableListOf<List<NoticeEntity>>()
    val candidates = notices.sortedBy { it.postedAtEpochMs }.groupBy { n ->
        val text = n.body.ifBlank { n.title }.take(5000).normalized()
        val course = courses.firstOrNull { it.length >= 2 && (n.title.contains(it,true) || n.courseName.contains(it,true)) }
        val context = course ?: when {
            n.sourceId == CANVAS_SOURCE_ID -> n.courseId
            else -> n.title.normalized()
        }
        val day = Instant.ofEpochMilli(n.postedAtEpochMs).atZone(campusZone).toLocalDate()
        when {
            n.sourceId == ONE_SOURCE_ID -> n.identity
            text.length >= 12 -> "$day/$text"
            text.length >= 6 -> "$day/$context/$text"
            else -> "$day/${n.title.normalized()}/$text/${n.courseName}"
        }
    }
    for (a in assignments) {
        val at = a.dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(campusZone) }
        val task = Todo(CanvasHtml.sha256("assignment:${a.accountKey}:${a.remoteId}"), a.title, HOMEWORK,
            at?.toLocalDate()?.toString(), at?.takeUnless { a.submissionTypes == "date_only" }
                ?.toLocalTime()?.withSecond(0)?.withNano(0)?.toString(), done = assignmentCompleted(a, now))
        tasks += TaskRow(task, assignment = a, course = a.courseName)
    }
    for (group in candidates.values) {
        val first = group.first()
        val hit = group.asSequence().mapNotNull { it.classify(courses) }.maxByOrNull {
            (if (it.kind != null) 4 else 0) + (if (it.course.isNotEmpty()) 2 else 0) + (if (it.day != null) 1 else 0)
        }
        val edit = group.firstNotNullOfOrNull { overrides[it.taskId()] }
        if (edit?.dismissed == true || hit?.kind == null && edit == null) {
            if (first.sourceId != ONE_SOURCE_ID) messages += group
            continue
        }
        val task = if (hit?.kind == null) requireNotNull(edit) else Todo(first.taskId(), hit.title,
            hit.kind, hit.day, hit.time, hit.end, hit.place)
        val course = hit?.course?.takeIf { it.isNotEmpty() } ?: first.courseName.takeIf { first.sourceId == CANVAS_SOURCE_ID }.orEmpty()
        val titleKey = task.title.normalized()
        val match = if (task.day == null || titleKey.length < 4) -1 else tasks.indexOfFirst { other ->
            val sameCourse = course.isNotEmpty() && other.course.contains(course, true)
            val otherTitle = other.task.title.substringBeforeLast(" [").normalized()
            other.task.kind == task.kind && other.task.day == task.day &&
                (other.task.time == task.time || other.task.time == null || task.time == null) &&
                (sameCourse || (titleKey.length >= 8 && task.time != null && other.course.isBlank() && course.isBlank())) &&
                (titleKey == otherTitle || sameCourse && otherTitle.length >= 5 && titleKey.contains(otherTitle))
        }
        if (match < 0) tasks += TaskRow(task, group, course = course)
        else tasks[match] = tasks[match].copy(notices = tasks[match].notices + group)
    }
    val merged = tasks.map { row ->
        val t = row.task
        val override = overrides[t.id] ?: row.notices.firstNotNullOfOrNull { overrides[it.taskId()] }
        if (override == null) row else row.copy(task = (if (override.edited) override else t)
            .copy(id = override.id, done = if (row.assignment?.canMarkComplete() == true) t.done else override.done || t.done))
    } + edits.filter { it.local }.map { TaskRow(it) }
    return Inbox(merged.sortedWith(compareBy<TaskRow> { it.task.epoch ?: Long.MAX_VALUE }
        .thenByDescending { it.stamp }.thenBy { it.task.title }),
        messages.sortedByDescending { it.last().postedAtEpochMs })
}

// Background alarms and the UI use the same projection, including local corrections.
internal suspend fun readInbox(context: Context): Inbox {
    val school = RoomSchoolRepository(context)
    val term = school.activeTerm.value
    val dao = NoticesDatabase.get(context).noticeDao()
    val canvas = CanvasCredentialStore(context).load()?.accountKey
    val one = onePrefs(context).getString("account", null)
    val notices = dao.listNotices(DEVICE_SOURCE, DEVICE_ACCOUNT) +
        canvas?.let { dao.listNotices(CANVAS_SOURCE_ID, it) }.orEmpty() +
        one?.let { dao.listNotices(ONE_SOURCE_ID, it) }.orEmpty()
    return inbox(notices, canvas?.let { dao.listAssignments(CANVAS_SOURCE_ID, it) }.orEmpty(),
        school.currentTimetable()?.courses.orEmpty().map { it.name },
        planStore(context, term.accountKey, term.id).todoEdits())
}
