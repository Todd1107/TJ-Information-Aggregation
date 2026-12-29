package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch

internal fun parseRules(input: String) = input.split(',', '，', '、', '\n', ';', '；')
    .map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }

internal fun NoticeEntity.matchesAny(rules: List<String>) = rules.any { word ->
    title.contains(word, true) || body.contains(word, true) || summary.contains(word, true) || courseName.contains(word, true)
}

internal fun rulePrefs(context: Context) = context.getSharedPreferences("notice_rules", Context.MODE_PRIVATE)

@Composable
internal fun RuleSettings() {
    val context = LocalContext.current
    val prefs = remember { rulePrefs(context) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var saved by remember { mutableStateOf(prefs.getString("words", "").orEmpty()) }
    var draft by rememberSaveable { mutableStateOf(saved) }
    val rules = remember(draft) { parseRules(draft) }
    val focus = LocalFocusManager.current
    SettingsSection("重要通知") {
        SuperSwitch(enabled, {
            prefs.edit().putBoolean("enabled", it).apply()
            enabled = it
        }, "关键词自动置顶", summary = "四个来源的标题、正文或课程命中任一关键词即置顶，手动置顶独立保留")
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(draft, { draft = it.take(600) },
                Modifier.fillMaxWidth().background(scheme.background, RoundedCornerShape(14.dp)).padding(14.dp),
                textStyle = fonts.body2.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                maxLines = 5, decorationBox = { field ->
                    if (draft.isEmpty()) Text("例如 考试、调课、补选", color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                    field()
                })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("逗号或换行分隔 · ${rules.size} 项", Modifier.weight(1f), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                HyperChip(if (saved == draft) "已保存" else "保存", action = ChipAction.Primary, enabled = saved != draft) {
                    saved = rules.joinToString("、")
                    draft = saved
                    enabled = rules.isNotEmpty()
                    prefs.edit().putString("words", saved).putBoolean("enabled", enabled).apply()
                    focus.clearFocus()
                }
            }
        }
    }
}

internal data class SearchHit(
    val source: String, val course: String, val title: String, val text: String, val date: Long?,
    val notice: NoticeEntity? = null, val task: AssignmentEntity? = null, val todo: Todo? = null,
) {
    fun matches(query: String, platform: String?, subject: String?, start: LocalDate?, end: LocalDate?): Boolean {
        if (platform != null && source != platform || subject != null && course != subject) return false
        if (start != null || end != null) {
            val day = date?.let { Instant.ofEpochMilli(it).atZone(campusZone).toLocalDate() } ?: return false
            if (start != null && day < start || end != null && day > end) return false
        }
        return query.trim().split(' ').all { word ->
            word.isBlank() || title.contains(word, true) || text.contains(word, true) || course.contains(word, true)
        }
    }
}

internal fun NoticeEntity.platform() = when (sourceId) {
    ONE_SOURCE_ID -> "教务公告"
    DEVICE_SOURCE -> PushSource.entries.firstOrNull { it.packageName == courseId }?.label ?: courseName
    else -> "Canvas"
}

@Composable
private fun FilterRow(labels: List<String>, selected: String?, all: String, choose: (String?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOf(null) + labels).forEach { label ->
            val active = selected == label
            Text(label ?: all, Modifier.press { choose(label) }
                .background(if (active) scheme.primary.copy(alpha = .12f) else scheme.surfaceContainer, RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp), style = fonts.body2,
                color = if (active) scheme.primary else scheme.onSurface)
        }
    }
}

@Composable
internal fun SearchPage(notices: List<NoticeEntity>, assignments: List<AssignmentEntity>,
                        openNotice: (NoticeEntity) -> Unit, openTask: (AssignmentEntity) -> Unit, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var course by rememberSaveable { mutableStateOf<String?>(null) }
    var start by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var end by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    val focus = LocalFocusManager.current
    val input = remember { FocusRequester() }
    val tasks = LocalTasks.current
    val index = remember(notices, assignments, tasks.inbox) {
        (notices.map { notice ->
            val task = tasks.inbox.byNotice[notice.identity]?.task
            SearchHit(notice.platform(), notice.courseName, task?.title ?: notice.title,
                listOfNotNull(notice.title, notice.author, notice.summary, notice.body, task?.note, task?.place)
                    .joinToString(" "), task?.epoch ?: notice.postedAtEpochMs, notice = notice)
        } + assignments.map { a ->
            val t = tasks.inbox.byAssignment[a.accountKey to a.remoteId]?.task
            SearchHit("Canvas", a.courseName, t?.title ?: a.title, listOfNotNull(a.title, a.description,
                t?.place, t?.note).joinToString(" "), if (t == null) a.dueAtEpochMs else t.epoch, task = a)
        } + tasks.inbox.tasks.map { it.task }.filter { it.local }.map {
                SearchHit("本机待办", it.kind, it.title, it.note + " " + it.place, it.epoch, todo = it)
            })
            .sortedByDescending { it.date }
    }
    val subjects = remember(index, source) { index.filter { it.source == "Canvas" && (source == null || source == it.source) }
        .map { it.course }.filter { it.isNotBlank() }.distinct().sorted() }
    val results = remember(index, query, source, course, start, end) {
        index.filter { it.matches(query, source, course, start, end) }
    }
    var limit by remember(query, source, course, start, end) { mutableIntStateOf(20) }
    val today = LocalDate.now(campusZone)
    picking?.let { first ->
        val selected = (if (first) start ?: end else end ?: start) ?: today
        CalendarSheet(if (first) "开始日期" else "结束日期", selected,
            if (first) LocalDate.of(2000,1,1) else start ?: LocalDate.of(2000,1,1),
            LocalDate.of(2100,12,31)) { date ->
            if (date != null) {
                if (first) {
                    start = date
                    if (end?.isBefore(date) == true) end = null
                } else end = date
            }
            picking = null
        }
    }
    SecondaryScreen("搜索待办和通知", close, compactTitle = true) {
        Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(22.dp)).padding(16.dp)) {
            BasicTextField(query, { query = it.take(120) }, Modifier.weight(1f).focusRequester(input),
                textStyle = fonts.body1.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }), singleLine = true,
                decorationBox = { field ->
                    if (query.isEmpty()) Text("标题、正文、课程或发布人", color = scheme.onSurfaceVariantSummary)
                    field()
                })
            if (query.isNotEmpty()) Text("清除", Modifier.press { query = "" }, color = scheme.primary)
        }
        LaunchedEffect(Unit) { input.requestFocus() }
        FilterRow(listOf("Canvas") + PushSource.entries.map { it.label } + "教务公告" + "本机待办", source, "全部来源") {
            source = it; course = null; focus.clearFocus()
        }
        if (subjects.isNotEmpty()) FilterRow(subjects, course, "全部课程") { course = it; focus.clearFocus() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (first in listOf(true, false)) {
                val date = if (first) start else end
                Text(date?.toString() ?: if (first) "开始日期" else "结束日期",
                    Modifier.weight(1f).press { focus.clearFocus(); picking = first }.padding(10.dp),
                    style = fonts.body2, color = if (date == null) scheme.onSurfaceVariantSummary else scheme.primary)
            }
            Text("重置", Modifier.press { query = ""; source = null; course = null; start = null; end = null; focus.clearFocus() }
                .padding(10.dp), color = scheme.primary, style = fonts.body2)
        }
        Text("共 ${results.size} 条 · 按发布时间或作业截止日期筛选", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        if (results.isEmpty()) Text("没有匹配的本地记录", Modifier.padding(12.dp), color = scheme.onSurface)
        for (hit in results.take(limit)) {
            val date = hit.date?.let { formatNoticeTime(it).substringBefore(" ") } ?: "无截止日期"
            val meta = listOf(hit.source, hit.course, date + if (hit.task != null && hit.date != null) " 截止" else "")
                .distinct().filter { it.isNotBlank() }.joinToString(" · ")
            Column(Modifier.fillMaxWidth().press {
                focus.clearFocus()
                hit.notice?.let(openNotice)
                hit.task?.let(openTask)
                hit.todo?.let(tasks.edit)
            }.background(scheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(16.dp)) {
                Text(meta, style = fonts.footnote1, color = scheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(hit.title, Modifier.padding(top = 5.dp), color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (results.size > limit) HyperChip("显示更多", Modifier.fillMaxWidth()) { limit += 20 }
    }
}

internal fun canvasHealth(state: NoticesUiState): String {
    val sync = state.syncState
    if (state.loading) return "正在读取本地记录"
    if (!state.connected) return "尚未连接"
    val status = when {
        state.syncing -> "同步中"
        sync?.requiresReauth == true -> "网页会话需重新验证"
        sync?.lastErrorCategory == "FEEDS_FAILED" -> "同步失败"
        sync?.lastErrorCategory == "FEEDS_PARTIAL" -> if (sync.lastErrorMessage.isNullOrBlank())
            "部分更新 · 刷新后可查看具体原因" else "部分更新"
        sync?.lastErrorCategory == "FEEDS" -> "上次验证已登录 · 每 6 小时同步"
        else -> "尚未验证订阅"
    }
    return listOfNotNull(status, sync?.lastSuccessAtEpochMs?.let { "上次更新 " + formatNoticeTime(it) },
        sync?.lastErrorMessage?.takeIf { it.isNotBlank() },
        sync?.lastAttemptAtEpochMs?.takeIf { it != sync.lastSuccessAtEpochMs }?.let { "最近尝试 " + formatNoticeTime(it) }
    ).joinToString("\n")
}
