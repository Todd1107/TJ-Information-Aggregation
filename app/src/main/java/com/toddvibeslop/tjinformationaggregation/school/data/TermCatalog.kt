package com.toddvibeslop.tjinformationaggregation.school.data

import android.content.Context
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import com.toddvibeslop.tjinformationaggregation.school.model.*
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate

internal fun manualTerm(owner: String, year: Int, semester: Int, monday: LocalDate, teaching: Int, exams: Int): Term {
    require(semester in 1..2 && year in 2000..2099 && monday.dayOfWeek == DayOfWeek.MONDAY)
    require(monday.year == year + semester - 1 && teaching in 1..24 && exams in 0..4)
    return TongjiSchoolConfig.term(owner).copy(
        id = "$year-${year+1}-$semester", name = "$year-${year+1}学年第${semester}学期",
        firstMonday = monday.toString(), totalWeeks = teaching + exams, teachingLastWeek = teaching,
        examFirstWeek = if (exams == 0) null else teaching+1,
        examLastWeek = if (exams == 0) null else teaching+exams,
    )
}

internal class TermCatalog(context: Context, private val owner: String) {
    private val prefs = context.getSharedPreferences("terms_$owner", Context.MODE_PRIVATE)
    fun terms(): List<Term> {
        val manual = Json.decodeFromString<List<Term>>(prefs.getString("terms", "[]") ?: "[]")
        return listOf(TongjiSchoolConfig.term(owner)) + manual.filter { it.accountKey == owner }
    }
    fun active(): Term {
        val list = terms()
        return list.firstOrNull { it.id == prefs.getString("active", null) } ?: list.first()
    }
    fun select(term: Term): Boolean {
        if (term.accountKey != owner) return false
        val list = terms()
        if (list.any { it.id == term.id && it != term }) return false
        val manual = (list + term).distinctBy { it.id }.filterNot { it.id == TongjiSchoolConfig.TERM_ID }
        return prefs.edit().putString("terms", Json.encodeToString(manual)).putString("active", term.id).commit()
    }
}

@Serializable
internal data class ArchiveRow(val key: String, val title: String, val detail: String, val body: String, val date: Long, val task: Boolean)

@Serializable
internal data class TermArchive(
    val saved: Long, val rows: List<ArchiveRow>, val appointments: List<Change> = emptyList(),
)

internal fun Term.containsDate(date: LocalDate) = date >= firstMondayDate() && date < firstMondayDate().plusWeeks(totalWeeks.toLong())

internal fun mergeArchive(previous: List<ArchiveRow>, incoming: List<ArchiveRow>) =
    (incoming + previous).distinctBy { it.key }.sortedByDescending { it.date }

// Keep every SQLite cursor row small, including when the archive has a full semester of long notices.
internal fun archiveParts(json: String) = sequence {
    var start = 0
    while (start < json.length) {
        var end = minOf(json.length, start + 128 * 1024)
        if (end < json.length && json[end - 1].isHighSurrogate()) end--
        yield(json.substring(start, end))
        start = end
    }
}

internal class LocalArchive(private val context: Context, val term: Term) {
    private val db = SchoolDatabase.get(context)
    private val dao = db.snapshotDao()
    private suspend fun latest(kind: String) = dao.latest(term.sourceId, term.accountKey, term.id, kind)
    suspend fun read(): TermArchive? {
        val parts = dao.archiveParts(term.sourceId, term.accountKey, term.id)
        return if (parts.isEmpty()) null else Json.decodeFromString<TermArchive>(parts.joinToString(""))
    }

    suspend fun schedule(): ScheduleDisplay {
        val json = Json { ignoreUnknownKeys = true }
        val classes = latest(ImportKind.TIMETABLE.storageKey)?.let { json.decodeFromString<TimetableSnapshot>(it.payloadJson) }
        val exams = latest(ImportKind.EXAM.storageKey)?.let { json.decodeFromString<ExamSnapshot>(it.payloadJson) }
        val now = LocalDate.now(campusZone)
        return (classes?.let { realScheduleDisplay(it, now, exams) } ?: calendarScheduleDisplay(now, exams, term))
            .adjusted(planStore(context, term.accountKey, term.id).changes() + read()?.appointments.orEmpty())
    }

    // Capture only the active identities. Never copy feed URLs, session data or browser credentials.
    suspend fun capture() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val rows = mutableListOf<ArchiveRow>()
        val board = readInbox(context)
        fun fromChat(item: NoticeEntity) = item.sourceId == DEVICE_SOURCE &&
            PushSource.entries.any { it.chat && it.packageName == item.courseId }
        val appointments = board.tasks.mapNotNull { row ->
            row.task.schedule()?.takeIf { term.containsDate(LocalDate.parse(row.task.day)) &&
                row.notices.none(::fromChat) }
        }
        val notices = NoticesDatabase.get(context).noticeDao()
        val canvas = CanvasCredentialStore(context).load()?.accountKey
        val one = onePrefs(context).getString("account", null)
        fun inside(ms: Long) = term.containsDate(java.time.Instant.ofEpochMilli(ms).atZone(campusZone).toLocalDate())
        for ((source, account) in listOf(CANVAS_SOURCE_ID to canvas, ONE_SOURCE_ID to one, DEVICE_SOURCE to DEVICE_ACCOUNT)) {
            if (account == null) continue
            for (item in notices.listNotices(source, account)) {
                if (!inside(item.postedAtEpochMs) || fromChat(item)) continue
                rows += ArchiveRow(CanvasHtml.sha256("n/$source/$account/${item.remoteId}"), item.title,
                    listOf(item.platform(), item.courseName, formatNoticeTime(item.postedAtEpochMs),
                        if (item.isRead) "已读" else "未读").distinct().joinToString(" · "),
                    item.body.ifBlank { item.summary }, item.postedAtEpochMs, false)
            }
        }
        if (canvas != null) for (task in notices.listAssignments(CANVAS_SOURCE_ID, canvas)) {
            val local = board.byAssignment[canvas to task.remoteId]?.task
            val date = if (local == null) task.dueAtEpochMs ?: task.firstSeenAtEpochMs
                else local.epoch ?: task.firstSeenAtEpochMs
            if (!inside(date)) continue
            val due = when {
                local?.day != null -> local.day + (local.time?.let { " $it" } ?: "") + " 截止"
                local != null || task.dueAtEpochMs == null -> "无截止日期"
                task.submissionTypes == "date_only" -> formatNoticeTime(date).substringBefore(" ") + " 截止"
                else -> formatNoticeTime(date) + " 截止"
            }
            val status = if (local?.done ?: assignmentCompleted(task, now)) "已完成" else assignmentSubmissionLabel(task, now) ?: "提交状态未知"
            rows += ArchiveRow(CanvasHtml.sha256("a/$canvas/${task.remoteId}"), local?.title ?: task.title,
                "${task.courseName} · $due · $status", task.description, date, true)
        }
        db.withTransaction {
            val dump = TermArchive(now, mergeArchive(read()?.rows.orEmpty(), rows), appointments)
            dao.clearArchive(term.sourceId, term.accountKey, term.id)
            archiveParts(Json.encodeToString(dump)).forEachIndexed { i, part ->
                dao.insert(SnapshotEntity(term.sourceId, term.accountKey, term.id, "archive", i + 1L, part, now))
            }
        }
    }
}
