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
    val subject: String? = null,
    val leads: List<Int>? = null,
    val parent: String? = null,
    val standalone: Boolean = false,
    val acceptedRevision: String? = null,
    @kotlinx.serialization.Transient val cancelled: Boolean = false,
    @kotlinx.serialization.Transient val review: String = "",
) {
    val event get() = kind == MEETING || kind == TALK
    val local get() = id.startsWith("local:")
    @kotlinx.serialization.Transient
    val epoch: Long? = day?.let { LocalDate.parse(it).atTime(LocalTime.parse(time ?: "23:59"))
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
        if (!local.edited) return copy(id = local.id, done = completed, subject = local.subject, leads = local.leads, parent = local.parent, standalone = local.standalone)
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
        kind == HOMEWORK && !cancelled && review.isBlank() && !done && !dismissed && it > now
    }

    fun inHistory(now: Long): Boolean {
        if (done || cancelled) return true
        if (review.isNotBlank()) return false
        val cutoff = if (event && day != null && time != null && !dismissed) {
            LocalDate.parse(day).atTime(LocalTime.parse(eventEnd())).atZone(campusZone).toInstant().toEpochMilli()
        } else epoch
        return cutoff != null && cutoff < now
    }

    private fun eventEnd() = end ?: minuteClock((clockMinute(requireNotNull(time)) + 60).coerceAtMost(1439))

    fun schedule(): Change? {
        if (!event || cancelled || review.isNotBlank() || day == null || time == null || done || dismissed) return null
        val until = eventEnd()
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
                            val assignment: AssignmentEntity? = null, val course: String = "",
                            val changes: List<RevisionLog> = emptyList(), val children: List<Todo> = emptyList()) {
    val sources get() = (listOfNotNull(assignment?.let { "Canvas" }) + notices.map { it.platform() })
        .distinct().joinToString("、").ifEmpty { "手动添加" }
    val stamp get() = notices.maxOfOrNull { it.postedAtEpochMs } ?: assignment?.firstSeenAtEpochMs ?: 0L
}

internal data class Inbox(val tasks: List<TaskRow> = emptyList(),
    val messages: List<List<NoticeEntity>> = emptyList(),
    val series: Map<Triple<String, String, String>, ChatSeries> = emptyMap(),
    val unmatched: Set<Triple<String, String, String>> = emptySet()) {
    // Resolve again after a sync. Never apply a pending confirmation as a toggle.
    fun completionTarget(id: String, now: Long = System.currentTimeMillis()): TaskRow? =
        tasks.singleOrNull { it.task.id == id }?.takeUnless {
            it.task.done || it.task.cancelled || it.task.dismissed || it.assignment?.completedByCanvas(now) == true
        }

    val groups = (messages + tasks.map { it.notices }).flatMap { group ->
        group.map { it.identity to group }
    }.toMap()
    fun accepts(item: NoticeEntity) = item.sourceId == ONE_SOURCE_ID || item.identity in groups
    fun display(item: NoticeEntity) = series[item.identity]?.combined ?: item
    fun originals(item: NoticeEntity) = series[item.identity]?.rows ?: listOf(item)
    val appointments = tasks.mapNotNull { it.task.schedule() }
    val byAssignment = tasks.mapNotNull { row -> row.assignment?.let { (it.accountKey to it.remoteId) to row } }.toMap()
    val byNotice = tasks.flatMap { row -> row.notices.map { it.identity to row } }.toMap()
}

internal fun NoticeEntity.taskId() = CanvasHtml.sha256("$sourceId:$accountKey:$remoteId")
internal fun NoticeEntity.asTodo() = if (sourceId == ONE_SOURCE_ID) null else Todo(taskId(), title.take(64))
internal fun NoticeEntity.recent(now: Long) = postedAtEpochMs in (now - 30L * 86400000L)..now
private val courseCode = Regex("""\s+\d{6,}.*""")
private val punctuation = Regex("""@全体成员|@所有人|转发[:：]?|[^\p{L}\p{N}]""")
internal fun String.normalized() = lowercase().replace(punctuation, "")

internal val NoticeEntity.isChat get() = sourceId == DEVICE_SOURCE &&
    PushSource.entries.any { it.chat && it.packageName == courseId }

internal fun NoticeEntity.classify(courses: List<String>, followUp: Boolean = false, trusted: Boolean = false): Recognition? {
    val chat = isChat
    val text = if (chat) body else "$title\n$body"
    if (hasRevision(text)) {
        if (chat && !validRevisionChat(this, followUp)) return null
        val course = courses.firstOrNull { it.length >= 2 && (title.contains(it, true) ||
            courseName.contains(it, true) || body.contains(it, true)) }.orEmpty()
        return Recognition(null, title, course = course)
    }
    return recognize(text, Instant.ofEpochMilli(postedAtEpochMs).atZone(campusZone).toLocalDate(),
        if (chat) title else courseName, if (trusted) "老师" else author.orEmpty(), courses, chat)
}

// Keep every original for links and manual corrections. Don't merge distinct Canvas assignments.
internal fun inbox(notices: List<NoticeEntity>, assignments: List<AssignmentEntity>,
                   courses: List<String>, edits: List<Todo>, now: Long = System.currentTimeMillis(),
                   rules: RecognitionRules = RecognitionRules()): Inbox {
    val names = rules.names(courses + assignments.map { it.courseName.substringBefore(" [").replace(courseCode, "") })
    fun canonical(value: String): String = rules.aliases[value] ?: value
    fun courseOf(item: NoticeEntity): String {
        val name = names.firstOrNull { it.length >= 2 && (item.title.contains(it, true) || item.courseName.contains(it, true)) }
            ?: names.firstOrNull { it.length >= 2 && item.body.contains(it, true) }
        return canonical(name ?: item.courseName.takeIf { item.sourceId == CANVAS_SOURCE_ID }.orEmpty())
    }
    val unmatched = mutableSetOf<Triple<String, String, String>>()
    val overrides = edits.associateBy { it.id }
    val tasks = mutableListOf<TaskRow>()
    val messages = mutableListOf<List<NoticeEntity>>()
    // 1 系统只进公告。必须在识别、同文归并和套用旧编辑记录之前隔离。
    // Re-evaluate cached chat rows before deduplication. Never mix rejected chat into a
    // valid course notice, but preserve an explicit manual conversion.
    val recognized = linkedMapOf<NoticeEntity, Recognition?>()
    val series = mutableMapOf<Triple<String, String, String>, ChatSeries>()
    val buffer = ChatSeriesBuffer()
    for (item in notices.sortedWith(compareBy({ it.postedAtEpochMs }, { it.createdAtEpochMs }))) {
        if (item.sourceId == ONE_SOURCE_ID || !rules.allows(item)) continue
        if (!item.isChat || overrides[item.taskId()]?.standalone == true) {
            recognized[item] = rules.corrected(item, item.classify(names, trusted = rules.trusted(item)))
            continue
        }
        val batch = buffer.add(item, names, rules)
        if (batch.rows.size > 1) {
            val previous = series.put(batch.combined.identity, batch)
            recognized.remove(previous?.combined ?: batch.rows.first())
        }
        recognized[batch.combined] = rules.corrected(batch.combined, batch.hit)
    }
    val subjects = recognized.keys.associateWith(::courseOf)
    val candidates = recognized.keys.filter { !it.isChat || recognized[it] != null || overrides[it.taskId()]?.edited == true }
        .sortedBy { it.postedAtEpochMs }.groupBy { n ->
            val text = n.body.ifBlank { n.title }.take(5000).normalized()
            val course = subjects.getValue(n).ifBlank { null }
            val context = course ?: when {
                n.sourceId == CANVAS_SOURCE_ID -> n.courseId
                else -> n.title.normalized()
            }
            val day = Instant.ofEpochMilli(n.postedAtEpochMs).atZone(campusZone).toLocalDate()
            when {
                overrides[n.taskId()]?.standalone == true -> n.taskId()
                hasRevision(n.signalText()) -> "$day/$context/$text"
                text.length >= 12 -> "$day/${course.orEmpty()}/$text"
                text.length >= 6 -> "$day/$context/$text"
                else -> "$day/${n.title.normalized()}/$text/${n.courseName}"
            }
        }
    for (a in assignments) {
        val at = a.dueAtEpochMs?.let { Instant.ofEpochMilli(it).atZone(campusZone) }
        val task = Todo(CanvasHtml.sha256("assignment:${a.accountKey}:${a.remoteId}"), a.title, HOMEWORK,
            at?.toLocalDate()?.toString(), at?.takeUnless { a.submissionTypes == "date_only" }
                ?.toLocalTime()?.withSecond(0)?.withNano(0)?.toString(), done = assignmentCompleted(a, now))
        val course = names.firstOrNull { it.length >= 2 && a.courseName.contains(it, true) }
        tasks += TaskRow(task, assignment = a, course = canonical(course ?: a.courseName))
    }
    for (group in candidates.values) {
        val first = group.first()
        val hit = group.asSequence().mapNotNull { recognized[it] }.maxByOrNull {
            (if (it.kind != null) 4 else 0) + (if (it.course.isNotEmpty()) 2 else 0) + (if (it.day != null) 1 else 0)
        }
        val edit = group.firstNotNullOfOrNull { notice ->
            overrides[notice.taskId()] ?: series[notice.identity]?.rows?.firstNotNullOfOrNull { overrides[it.taskId()] }
        }
        val course = subjects.getValue(first).ifBlank { canonical(hit?.course.orEmpty()) }
        if (hasRevision(first.signalText()) && edit?.edited != true && edit?.dismissed != true) {
            val change = first.revision()
            val target = change?.target(tasks, first, course)
            if (change != null && target != null) {
                tasks[target] = tasks[target].revise(change, group)
            } else {
                unmatched += group.map { it.identity }
                messages += group
            }
            continue
        }
        if (edit?.dismissed == true || hit?.kind == null && edit?.edited != true) {
            messages += group
            continue
        }
        val task = if (hit?.kind == null) requireNotNull(edit) else Todo(first.taskId(), hit.title,
            hit.kind, hit.day, hit.time, hit.end, hit.place)
        val match = if (edit?.standalone == true || edit?.parent != null) null else tasks.indices.filter {
            overrides[tasks[it].task.id]?.standalone != true && tasks[it].duplicateOf(task, course, first) }.singleOrNull()
        if (match == null) tasks += TaskRow(task, group, course = course)
        else {
            val prior = tasks[match]
            val t = prior.task
            tasks[match] = prior.copy(notices = prior.notices + group, task = t.copy(
                day = t.day ?: task.day, time = t.time ?: task.time,
                end = t.end ?: task.end?.takeIf { task.time == t.time || t.time == null },
                place = t.place.ifBlank { task.place }))
        }
    }
    val merged = tasks.map { row ->
        val t = row.task
        val override = overrides[t.id] ?: row.assignment?.let { assignment ->
            val priorId = "calendar:" + assignment.remoteId.substringAfter(':')
            overrides[CanvasHtml.sha256("assignment:${assignment.accountKey}:$priorId")]
        } ?: row.notices.firstNotNullOfOrNull { notice ->
            overrides[notice.taskId()] ?: series[notice.identity]?.rows?.firstNotNullOfOrNull { overrides[it.taskId()] }
        }
        val mergedRow = if (override == null) row else {
            val local = t.applyLocal(override, if (row.assignment?.canMarkComplete() == true) t.done else override.done || t.done)
            row.copy(task = local.copy(cancelled = t.cancelled, review = t.review))
        }
        mergedRow.withReview(override?.acceptedRevision)
    } + edits.filter { it.local }.map { TaskRow(it) }
    val rows = merged.associateByTo(linkedMapOf()) { it.task.id }
    for (child in merged) {
        val root = rows[child.task.parent] ?: continue
        if (root.task.parent != null || root.task.id == child.task.id || root.task.kind != child.task.kind ||
            child.assignment != null || root.task.cancelled || child.task.cancelled) continue
        rows[root.task.id] = root.copy(notices = (root.notices + child.notices).distinctBy { it.identity },
            changes = (root.changes + child.changes).distinctBy { it.key }.sortedBy { it.at },
            children = root.children + child.task)
        rows.remove(child.task.id)
    }
    return Inbox(rows.values.sortedWith(compareBy<TaskRow> { it.task.epoch ?: Long.MAX_VALUE }
        .thenByDescending { it.stamp }.thenBy { it.task.title }),
        messages.sortedByDescending { it.last().postedAtEpochMs }, series, unmatched)
}

// Background alarms and the UI use the same projection, including local corrections.
internal suspend fun readInbox(context: Context): Inbox =
    readInbox(context, CanvasCredentialStore(context).load()?.accountKey, null)

internal suspend fun readInbox(context: Context, canvas: String?, cached: List<NoticeEntity>?): Inbox {
    val school = RoomSchoolRepository(context)
    val term = school.activeTerm.value
    val dao = NoticesDatabase.get(context).noticeDao()
    val notices = dao.listNotices(DEVICE_SOURCE, DEVICE_ACCOUNT) +
        canvas?.let { cached ?: dao.listNotices(CANVAS_SOURCE_ID, it) }.orEmpty()
    return inbox(notices, canvas?.let { dao.listAssignments(CANVAS_SOURCE_ID, it) }.orEmpty(),
        school.currentTimetable()?.courses.orEmpty().map { it.name },
        planStore(context, term.accountKey, term.id).todoEdits(), rules = recognitionRules(context))
}

private fun TaskRow.duplicateOf(candidate: Todo, subject: String, source: NoticeEntity): Boolean {
    val old = task
    if (old.kind != candidate.kind || old.cancelled || old.review.isNotEmpty()) return false
    if (old.day != null && candidate.day != null && old.day != candidate.day &&
        changes.none { candidate.day in it.description }) return false
    if (candidate.time != null && old.time != null && candidate.time != old.time && changes.isEmpty()) return false
    if (old.place.isNotEmpty() && candidate.place.isNotEmpty() && old.place != candidate.place && changes.isEmpty()) return false
    if ((candidate.day == null || old.day == null) && assignment == null) return false
    if (candidate.kind == HOMEWORK && differentWork(old.title, candidate.title)) return false
    val left = old.title.substringBeforeLast(" [").normalized()
    val right = candidate.title.normalized()
    val sameCourse = subject.isNotEmpty() && course == subject
    if (!sameCourse && subject.isNotEmpty() && course.isNotEmpty()) return false
    val a = taskNumberIn(left)
    val b = taskNumberIn(right)
    if (a != null && b != null && a != b) return false
    val sameDate = old.day != null && old.day == candidate.day
    val numbered = a != null && a == b && old.kind == HOMEWORK
    if (sameCourse && numbered && (sameDate || assignment != null && candidate.day == null ||
            changes.isNotEmpty())) return true
    if (!sameDate || minOf(left.length, right.length) < 4) return false
    if (old.event && candidate.time != null && candidate.time == old.time &&
        notices.any { it.platform() != source.platform() }) {
        val type = if (old.kind == TALK) lecture else meeting
        val detail = type.find(left)?.value
        val specific = detail != null && detail !in listOf("会议","开会","讲座") && detail == type.find(right)?.value
        val sameRoom = old.place.isNotEmpty() && old.place == candidate.place
        if (specific && (sameCourse || sameRoom) || sameRoom && sameCourse) return true
    }
    if (sameCourse && assignment != null && candidate.time != null && candidate.time == old.time &&
        left.length >= 5 && source.body.normalized().contains(left)) return true
    if (sameCourse) return left == right || minOf(left.length, right.length) >= 5 &&
        (left.contains(right) || right.contains(left))
    return candidate.time != null && left == right && left.length >= 8 &&
        notices.any { it.platform() != source.platform() }
}
