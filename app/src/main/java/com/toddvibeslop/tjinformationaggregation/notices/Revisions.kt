package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.campusZone
import com.toddvibeslop.tjinformationaggregation.notices.data.CANVAS_SOURCE_ID
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import java.time.Instant
import java.time.LocalDate

private val revisionVerb = Regex("""(?<!未)(?<!不)(?<!没有)(?:取消(?!报名|预约|资格|置顶)|无需参加|不用交了|无需再提交|暂停举行|推迟|延后|延期|延长至|延长到|提前至|提前到|顺延|改期|调整为|调整至|调整到|变更为|更改为|改成|改为|改到|改至|更正为|换到|移至|另行通知)""")
private val eventScope = Regex("作业|报告|论文|讲座|会议|班会|组会|例会|开会|习题课|截止|地点|时间|教室|会场|答辩|研讨会|活动")
private val locationLabel = Regex("地点|地址|会场|教室|会议室")
private val roomName = Regex("""(?:[一-龥A-Za-z]{0,8}(?:楼|馆|教|室|区|厅)|[A-Z])\s*[-A-Za-z]?\d{2,4}(?:室)?""")
private val cancelAction = Regex("取消|无需参加|不用交了|无需再提交")
private val uncertain = Regex("不取消|不会取消|取消了?吗|并不|并没有|不要延期|不延期|可能|也许|建议|考虑|要不|好像|听说|如果|假如|不确定|能否|请问|[?？]|是否|不要取消|并未取消|没有取消|暂不取消")
private val vague = Regex("待定|另行通知|稍后通知|另行公布|时间待通知|时间未定")
private val workForm = Regex("预习报告|实验报告|课程论文|小组展示|作业")
internal fun differentWork(a: String, b: String): Boolean {
    val first = workForm.find(a)?.value ?: return false
    val second = workForm.find(b)?.value ?: return false
    return first != second && first !in b && second !in a
}

private val taskNumber = Regex("""(?:第\s*([一二两三四五六七八九十\d]+)\s*(?:次|份|项|个|章)|(?:作业|报告|实验|练习|习题|任务)\s*[(（#]?\s*([一二两三四五六七八九十\d]+))""")

internal fun taskNumberIn(value: String): String? {
    val s = taskNumber.find(value)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return null
    return s.toIntOrNull()?.toString() ?: if (s == "两") "2" else
        if (s.length == 1) ("一二三四五六七八九十".indexOf(s) + 1).toString() else s
}

internal fun hasRevision(text: String): Boolean {
    val verb = revisionVerb.find(text) ?: return false
    if (uncertain.containsMatchIn(text) || "时间不变" in text && "地点不变" in text) return false
    if (text.contains(Regex("提交方式|文件格式|作业格式|改为线上提交|改为线下提交|取消提交次数限制"))) return false
    return eventScope.containsMatchIn(text) || verb.range.first < 8 &&
        (verb.value.startsWith("改") || verb.value.startsWith("延") || verb.value.startsWith("推迟"))
}

internal fun validRevisionChat(item: NoticeEntity, followUp: Boolean): Boolean {
    val text = item.body.replace(atAll, "").trim()
    if (sensitiveChat(text) || studentQuestion(item.body) || personalReply.containsMatchIn(text) ||
        conversation.containsMatchIn(text) || leisure.containsMatchIn(item.title)) return false
    val academic = meeting.containsMatchIn(text) || lecture.containsMatchIn(text) || assignment.containsMatchIn(text)
    val broadcast = atAll.containsMatchIn(item.body) || teacher.containsMatchIn(item.author.orEmpty())
    return academic || (broadcast || followUp) && (eventScope.containsMatchIn(text) || clock.containsMatchIn(text) ||
        readDay(text, item.date()) != null || roomName.containsMatchIn(text))
}

internal fun NoticeEntity.signalText() = if (isChat) body else "$title\n$body"
internal fun NoticeEntity.date() = Instant.ofEpochMilli(postedAtEpochMs).atZone(campusZone).toLocalDate()

internal data class RevisionLog(val key: String, val at: Long, val description: String)

internal data class Revision(
    val kind: String?, val number: String?, val oldDay: String?, val day: String?,
    val start: String?, val end: String?, val room: String?, val cancel: Boolean, val hold: Boolean,
)

internal fun NoticeEntity.revision(): Revision? {
    val text = signalText().take(5000)
    if (!hasRevision(text)) return null
    if (uncertain.containsMatchIn(text)) return null
    val verb = revisionVerb.findAll(text).lastOrNull { !locationLabel.containsMatchIn(
        text.take(it.range.first).takeLast(5)) } ?: revisionVerb.find(text) ?: return null
    val before = text.take(verb.range.first)
    val after = text.drop(verb.range.last + 1).trimStart('至','到','为',' ', '：',':')
    val base = date()
    val cancel = cancelAction.containsMatchIn(verb.value)
    val oldDay = readDay(before, base)?.toString()
    val day = readDay(after, base)?.toString()
    val first = clock.find(after)
    val start = first?.let { readClock(it) }
    val end = if (start != null) {
        val rest = after.drop(first.range.last + 1)
        clock.find(rest)?.takeIf { rest.take(it.range.first).trim() in setOf("-", "–", "—", "~", "～", "至", "到") }
            ?.let { readClock(it, start.hour >= 12) }?.takeIf { it > start }
    } else null
    val explicitRoom = Regex("""(?:地点|会场|教室|地址)(?:由[^，。\n]{1,25}?)?\s*(?:更改为|改为|改成|调整为|变更为|换到|改到|改至|调整至|调整到|[:：])\s*([^\n，,。；]{1,36})""")
        .find(text)?.groupValues?.get(1)?.trim()
    val room = explicitRoom ?: roomName.find(after)?.value
    val kind = when {
        lecture.containsMatchIn(text) -> TALK
        meeting.containsMatchIn(text) -> MEETING
        assignment.containsMatchIn(text) || "截止" in text -> HOMEWORK
        else -> null
    }
    val hold = !cancel && day == null && start == null && room == null &&
        (vague.containsMatchIn(text) || verb.value in setOf("延期","延后","改期","推迟","暂停举行","顺延"))
    if (!cancel && !hold && day == null && start == null && room == null) return null
    return Revision(kind, taskNumberIn(text), oldDay, day, start?.toString(), end?.toString(), room, cancel, hold)
}

private const val DAY_MS = 86_400_000L

// A bare "改到…" needs a recent, unique conversation. A subject match on a different
// platform needs both course identity and an explicit assignment number or full subject.
internal fun Revision.target(rows: List<TaskRow>, notice: NoticeEntity, course: String): Int? {
    val text = notice.signalText().normalized()
    val matches = rows.indices.filter { index ->
        val row = rows[index]
        val t = row.task
        if (t.done || t.cancelled || kind != null && kind != t.kind) return@filter false
        if (course.isNotBlank() && row.course.isNotBlank() && course != row.course) return@filter false
        if (kind == HOMEWORK && differentWork(t.title, text)) return@filter false
        val sameCourse = course.isNotBlank() && course == row.course
        val subject = t.title.substringBefore(" [").normalized()
        val exact = subject.length >= 4 && text.contains(subject)
        val id = taskNumberIn(t.title)
        if (number != null && id != number) return@filter false
        val numbered = number != null && id == number
        if (oldDay != null && t.day != null && oldDay != t.day && !(exact || numbered)) return@filter false
        val related = row.notices.any { from ->
            if (from.sourceId != notice.sourceId || from.accountKey != notice.accountKey ||
                from.courseId != notice.courseId) return@any false
            val elapsed = notice.postedAtEpochMs - from.postedAtEpochMs
            if (elapsed !in 0..(30 * DAY_MS)) return@any false
            if (notice.isChat) {
                if (from.title != notice.title || notice.author.isNullOrBlank() || from.author != notice.author) return@any false
            } else if (notice.sourceId != CANVAS_SOURCE_ID && from.title != notice.title) return@any false
            when {
                exact || numbered -> true
                kind == null -> elapsed <= CHAT_WINDOW
                else -> elapsed <= 7 * DAY_MS
            }
        }
        if (!related && notice.isChat && row.notices.any { it.isChat && it.courseId == notice.courseId })
            return@filter false
        if (!related && !(sameCourse && (numbered || exact) &&
            (!notice.isChat || teacher.containsMatchIn(notice.author.orEmpty()) || atAll.containsMatchIn(notice.body)))) return@filter false
        if (!numbered && !exact && t.day != null && LocalDate.parse(t.day) < notice.date().minusDays(1)) return@filter false
        val subjectWord = when (kind) { MEETING -> meeting; TALK -> lecture; HOMEWORK -> assignment; else -> null }
        val a = subjectWord?.find(t.title)?.value
        val b = subjectWord?.find(text)?.value
        if (a != null && b != null && a != b && !exact && !numbered &&
            a !in listOf("会议","作业","开会") && b !in listOf("会议","作业","开会")) return@filter false
        true
    }
    if (matches.size > 1) {
        val subject = when (kind) { MEETING -> meeting; TALK -> lecture; HOMEWORK -> assignment; else -> null }
        val word = subject?.find(text)?.value
        if (word != null && word !in listOf("作业","会议","开会","讲座","上交","预习")) {
            return matches.singleOrNull { word in rows[it].task.title }
        }
    }
    return matches.singleOrNull()
}

internal fun TaskRow.revise(update: Revision, group: List<NoticeEntity>): TaskRow {
    val from = group.first()
    val old = task
    val revised = when {
        update.cancel -> old.copy(cancelled = true, review = "")
        update.hold -> old.copy(day = null, time = null, end = null, review = "已延期，等待新时间")
        else -> old.copy(day = update.day ?: old.day, time = update.start ?: old.time,
            end = when {
                !old.event -> null
                update.start != null -> update.end ?: old.end?.takeIf { update.start == old.time }
                else -> old.end
            },
            place = update.room ?: old.place, review = "")
    }
    val diff = buildList {
        if (update.cancel) add("已取消")
        else if (update.hold) add(revised.review)
        else {
            if (old.day != revised.day || old.time != revised.time || old.end != revised.end)
                add(old.period() + " → " + revised.period())
            if (old.place != revised.place) add(old.place.ifBlank { "地点待定" } + " → " + revised.place)
        }
    }.joinToString(" · ")
    val log = if (diff.isBlank()) changes else changes + RevisionLog(from.taskId(), from.postedAtEpochMs, diff)
    return copy(task = revised, notices = notices + group, changes = log)
}

internal fun Todo.period() = listOfNotNull(day, time?.let { it + (end?.takeIf { event }?.let { s -> "–$s" } ?: "") })
    .joinToString(" ").ifEmpty { "时间待定" }

internal fun TaskRow.withReview(accepted: String?): TaskRow {
    val id = changes.lastOrNull()?.key
    val t = task
    val approved = accepted != null && accepted == id
    val reason = when {
        approved || t.done || t.cancelled || t.local -> ""
        t.review.isNotEmpty() -> t.review
        t.event && (t.day == null || t.time == null) -> "待补日期或开始时间"
        assignment == null && !t.edited && t.kind == HOMEWORK && t.day == null -> "待核对截止时间"
        else -> ""
    }
    return copy(task = t.copy(review = reason, cancelled = t.cancelled && !approved))
}
