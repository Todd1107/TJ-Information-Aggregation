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
    // Null on legacy edits means all fields were explicitly saved.
    val changed: Set<String>? = null,
) {
    val event get() = kind == MEETING || kind == TALK
    val local get() = id.startsWith("local:")
    val epoch get() = day?.let { LocalDate.parse(it).atTime(LocalTime.parse(time ?: "23:59"))
        .atZone(campusZone).toInstant().toEpochMilli() }

    fun savedOver(original: Todo): Todo {
        val fields = if (original.edited && original.changed == null) null else buildSet<String> {
            addAll(original.changed.orEmpty())
            if (title != original.title) add("title")
            if (kind != original.kind) add("kind")
            if (place != original.place) add("place")
            if (day != original.day) {
                add("day")
                if (day == null) add("clock")
            }
            if (time != original.time || end != original.end) add("clock")
        }
        return copy(edited = true, changed = fields, dismissed = false)
    }

    fun applyLocal(local: Todo, completed: Boolean): Todo {
        val fields = local.changed
        if (!local.edited) return copy(id = local.id, done = completed)
        if (fields == null) return local.copy(done = completed)
        return local.copy(
            title = if ("title" in fields) local.title else title,
            kind = if ("kind" in fields) local.kind else kind,
            day = if ("day" in fields) local.day else day,
            time = if ("clock" in fields) local.time else time,
            end = if ("clock" in fields) local.end else end,
            place = if ("place" in fields) local.place else place,
            done = completed,
        )
    }

    fun homeworkDue(now: Long) = epoch?.takeIf {
        kind == HOMEWORK && !done && !dismissed && it > now
    }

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
    val messages: List<List<NoticeEntity>> = emptyList(),
    val series: Map<Triple<String, String, String>, ChatSeries> = emptyMap()) {
    private val visibleChat = (messages.asSequence().flatten() + tasks.asSequence().flatMap { it.notices })
        .filter { it.isChat }.map { it.identity }.toHashSet()
    // Resolve again after a sync. Never apply a pending confirmation as a toggle.
    fun completionTarget(id: String, now: Long = System.currentTimeMillis()): TaskRow? =
        tasks.singleOrNull { it.task.id == id }?.takeUnless {
            it.task.done || it.task.dismissed || it.assignment?.completedByCanvas(now) == true
        }

    fun accepts(item: NoticeEntity) = !item.isChat || item.identity in visibleChat
    fun display(item: NoticeEntity) = series[item.identity]?.combined ?: item
    fun originals(item: NoticeEntity) = series[item.identity]?.rows ?: listOf(item)
    val appointments = tasks.mapNotNull { it.task.schedule() }
    val byAssignment = tasks.mapNotNull { row -> row.assignment?.let { (it.accountKey to it.remoteId) to row } }.toMap()
    val byNotice = tasks.flatMap { row -> row.notices.map { it.identity to row } }.toMap()
}

internal fun NoticeEntity.taskId() = CanvasHtml.sha256("$sourceId:$accountKey:$remoteId")
internal fun NoticeEntity.asTodo() = if (sourceId == ONE_SOURCE_ID) null else Todo(taskId(), title.take(64))
internal fun NoticeEntity.recent(now: Long) = postedAtEpochMs in (now - 30L * 86400000L)..now
private val punctuation = Regex("""@全体成员|@所有人|转发[:：]?|[^\p{L}\p{N}]""")
private fun String.normalized() = lowercase().replace(punctuation, "")

internal val NoticeEntity.isChat get() = sourceId == DEVICE_SOURCE &&
    PushSource.entries.any { it.chat && it.packageName == courseId }

internal fun NoticeEntity.classify(courses: List<String>): Recognition? {
    val chat = isChat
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
    // 1 系统只进公告。必须在识别、同文归并和套用旧编辑记录之前隔离。
    // Re-evaluate cached chat rows before deduplication. Never mix rejected chat into a
    // valid course notice, but preserve an explicit manual conversion.
    val recognized = linkedMapOf<NoticeEntity, Recognition?>()
    val series = mutableMapOf<Triple<String, String, String>, ChatSeries>()
    val buffer = ChatSeriesBuffer()
    for (item in notices.sortedBy { it.postedAtEpochMs }) {
        if (item.sourceId == ONE_SOURCE_ID) continue
        if (!item.isChat) {
            recognized[item] = item.classify(courses)
            continue
        }
        val batch = buffer.add(item, courses)
        if (batch.rows.size > 1) {
            val previous = series.put(batch.combined.identity, batch)
            recognized.remove(previous?.combined ?: batch.rows.first())
        }
        recognized[batch.combined] = batch.hit
    }
    val candidates = recognized.keys.filter { !it.isChat || recognized[it] != null || overrides[it.taskId()]?.edited == true }
        .sortedBy { it.postedAtEpochMs }.groupBy { n ->
            val text = n.body.ifBlank { n.title }.take(5000).normalized()
            val course = courses.firstOrNull { it.length >= 2 && (n.title.contains(it,true) || n.courseName.contains(it,true)) }
            val context = course ?: when {
                n.sourceId == CANVAS_SOURCE_ID -> n.courseId
                else -> n.title.normalized()
            }
            val day = Instant.ofEpochMilli(n.postedAtEpochMs).atZone(campusZone).toLocalDate()
            when {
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
        val hit = group.asSequence().mapNotNull { recognized[it] }.maxByOrNull {
            (if (it.kind != null) 4 else 0) + (if (it.course.isNotEmpty()) 2 else 0) + (if (it.day != null) 1 else 0)
        }
        val edit = group.firstNotNullOfOrNull { notice ->
            overrides[notice.taskId()] ?: series[notice.identity]?.rows?.firstNotNullOfOrNull { overrides[it.taskId()] }
        }
        if (edit?.dismissed == true || hit?.kind == null && edit?.edited != true) {
            messages += group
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
        val override = overrides[t.id] ?: row.assignment?.let { assignment ->
            val priorId = "calendar:" + assignment.remoteId.substringAfter(':')
            overrides[CanvasHtml.sha256("assignment:${assignment.accountKey}:$priorId")]
        } ?: row.notices.firstNotNullOfOrNull { notice ->
            overrides[notice.taskId()] ?: series[notice.identity]?.rows?.firstNotNullOfOrNull { overrides[it.taskId()] }
        }
        if (override == null) row else row.copy(task = t.applyLocal(override,
            if (row.assignment?.canMarkComplete() == true) t.done else override.done || t.done))
    } + edits.filter { it.local }.map { TaskRow(it) }
    return Inbox(merged.sortedWith(compareBy<TaskRow> { it.task.epoch ?: Long.MAX_VALUE }
        .thenByDescending { it.stamp }.thenBy { it.task.title }),
        messages.sortedByDescending { it.last().postedAtEpochMs }, series)
}

// Background alarms and the UI use the same projection, including local corrections.
internal suspend fun readInbox(context: Context): Inbox {
    val school = RoomSchoolRepository(context)
    val term = school.activeTerm.value
    val dao = NoticesDatabase.get(context).noticeDao()
    val canvas = CanvasCredentialStore(context).load()?.accountKey
    val notices = dao.listNotices(DEVICE_SOURCE, DEVICE_ACCOUNT) +
        canvas?.let { dao.listNotices(CANVAS_SOURCE_ID, it) }.orEmpty()
    return inbox(notices, canvas?.let { dao.listAssignments(CANVAS_SOURCE_ID, it) }.orEmpty(),
        school.currentTimetable()?.courses.orEmpty().map { it.name },
        planStore(context, term.accountKey, term.id).todoEdits())
}
