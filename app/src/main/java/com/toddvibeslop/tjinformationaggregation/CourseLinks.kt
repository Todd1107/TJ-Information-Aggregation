package com.toddvibeslop.tjinformationaggregation

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import top.yukonga.miuix.kmp.basic.Text

internal val ScheduleEntry.subjectKey get() = courseCode.ifBlank { "$title|$teacher" }
internal fun ScheduleDisplay.colored(prefs: SharedPreferences) = copy(entries = entries.map {
    val key = prefs.getString("tint:" + it.subjectKey, null)
    if (key == null) it else it.copy(colorSeed = key)
})

internal class Links(
    val notices: List<NoticeEntity>, val rules: RecognitionRules,
    val deadlines: Map<String, List<TaskRow>>,
    val show: (TaskRow) -> Unit, val read: (NoticeEntity) -> Unit, val tint: (String, String?) -> Unit,
    val data: () -> Unit, val search: () -> Unit,
    val change: (Todo) -> Unit
)

internal val LocalLinks = compositionLocalOf<Links?> { null }

internal fun subjectMatch(entries: List<ScheduleEntry>, rules: RecognitionRules, context: String): String? {
    val coded = entries.filter { it.courseCode.length >= 4 && it.courseCode in context }
    if (coded.isNotEmpty()) return coded.map { it.subjectKey }.distinct().singleOrNull()
    val hits = entries.mapNotNull { e ->
        val keys = rules.aliases.filterValues { it == e.title }.keys + e.title
        keys.filter { it.length >= 2 && context.contains(it, true) }.maxOfOrNull { it.length }?.let { e.subjectKey to it }
    }
    val longest = hits.maxOfOrNull { it.second }
    return hits.filter { it.second == longest }.map { it.first }.distinct().singleOrNull()
}

@Composable
internal fun CourseLinks(entry: ScheduleEntry, close: () -> Unit) {
    val links = LocalLinks.current ?: return
    val plan = LocalOriginal.current ?: return
    val board = LocalTasks.current.inbox
    val key = entry.subjectKey
    val store = LocalNotes.current ?: return
    var color by remember(key) { mutableStateOf(store.getString("tint:$key", null)) }
    var expanded by remember(key) { mutableStateOf(false) }
    val courses = remember(plan) { plan.entries.distinctBy { it.subjectKey } }
    val tasks = remember(board, key, courses, links.rules) {
        board.tasks.filter { row ->
            !row.task.done && !row.task.cancelled &&
                (row.task.subject ?: subjectMatch(courses, links.rules, listOfNotNull(row.course, row.assignment?.courseName,
                    row.task.title, row.notices.firstOrNull()?.title).joinToString(" "))) == key
        }
    }
    val news = remember(key, links.notices, links.rules, courses, board) {
        links.notices.asSequence().filter { n -> n.sourceId != ONE_SOURCE_ID && n.identity !in board.byNotice &&
            subjectMatch(courses, links.rules, "${n.courseName} ${n.title} ${n.summary}") == key }
            .sortedByDescending { it.postedAtEpochMs }.take(4).toList()
    }
    val exams = plan.examsByWeek.values.flatten().filter {
        subjectMatch(courses, links.rules, it.courseCode + " " + it.courseName) == key
    }
    CourseNotes(entry)
    ColorOptions(color) { color = it; links.tint(key, it) }
    if (tasks.isNotEmpty() || news.isNotEmpty() || exams.isNotEmpty()) {
        ActionCard("课程动态", "${tasks.size} 项待办 · ${news.size} 条通知 · ${exams.size} 场考试", expanded = expanded) {
            expanded = !expanded
        }
        androidx.compose.animation.AnimatedVisibility(expanded) {
            Column {
                exams.forEach { Text("考试  ${it.startAt.replace('T', ' ')}  ${it.location}", Modifier.padding(12.dp), color = scheme.onSurface) }
                tasks.forEach { row ->
                    ActionCard(row.task.title, listOfNotNull(row.task.kind, row.task.day, row.task.time).joinToString(" · ")) {
                        close()
                        links.show(row)
                    }
                }
                news.forEach { n ->
                    ActionCard(n.title, n.platform() + " · " + formatNoticeTime(n.postedAtEpochMs)) {
                        close()
                        links.read(n)
                    }
                }
            }
        }
    }
}
