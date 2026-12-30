package com.toddvibeslop.tjinformationaggregation.notices

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.toddvibeslop.tjinformationaggregation.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import java.time.LocalDate

internal class Tasks(val inbox: Inbox, val edit: (Todo) -> Unit, val toggle: (TaskRow) -> Unit)
internal val LocalTasks = staticCompositionLocalOf<Tasks> { error("Missing tasks") }
internal val todoSaver = Saver<Todo?, String>(save = { it?.let { t -> Json.encodeToString(t) } },
    restore = { Json.decodeFromString<Todo>(it) })

@Composable
internal fun CompletionDialog(row: TaskRow, dismiss: () -> Unit, confirm: () -> Unit) {
    val task = row.task
    val hint = when {
        row.assignment != null -> "仅在本机标记，不会向 Canvas 提交作业。"
        task.schedule() != null -> "完成后将从日程中移除，并停止提醒。"
        else -> null
    }
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth()
            .background(scheme.background, RoundedCornerShape(28.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("标记为完成？", style = fonts.title2, fontWeight = FontWeight.Medium,
                color = scheme.onSurface, modifier = Modifier.semantics { heading() })
            Text(task.title, style = fonts.body1, color = scheme.onSurface,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (hint != null) Text(hint, style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HyperChip("取消", Modifier.weight(1f), click = dismiss)
                HyperChip("完成", Modifier.weight(1f), ChipAction.Primary, click = confirm)
            }
        }
    }
}

@Composable
internal fun TodoCard(row: TaskRow, now: Long, open: () -> Unit) {
    val t = row.task
    val actions = LocalTasks.current
    val dark = isSystemInDarkTheme()
    val muted = scheme.onSurfaceVariantSummary
    val accent = when {
        t.done || t.cancelled -> muted
        t.kind == TALK -> if (dark) Color(0xFFCAB1FF) else Color(0xFF7350B4)
        t.kind == MEETING -> if (dark) Color(0xFF75DCCA) else Color(0xFF137969)
        else -> scheme.primary
    }
    val urgent = !t.done && !t.cancelled && t.review.isBlank() && (t.epoch ?: Long.MAX_VALUE) - now < 86400000L
    val whenColor = if (urgent) (if (dark) Color(0xFFFFA67C) else Color(0xFFB34219)) else accent
    val status = row.assignment?.let { assignmentSubmissionLabel(it, now) }
    var correcting by remember { mutableStateOf(false) }
    val item = row.notices.firstOrNull()
    if (correcting && item != null) CorrectionDialog(item, { correcting = false }, {})
    val badge = when {
        t.cancelled -> "已取消"
        t.review.isNotBlank() -> t.review
        row.changes.isNotEmpty() -> "有变更"
        else -> null
    }
    val info = listOfNotNull(badge, t.kind, row.sources, row.course.takeIf { it.isNotBlank() }, status).joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(21.dp))
        .press(longClick = if (item != null) ({ correcting = true }) else null, click = open).padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(info, style = fonts.footnote1, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.title.removeSuffix(" [${row.assignment?.courseName}]"), color = if (t.done) muted else scheme.onSurface, style = fonts.body1,
                    fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            val locked = row.assignment?.completedByCanvas(now) == true
            if (t.review.isNotBlank()) {
                HyperChip("核对", action = ChipAction.Primary) { actions.edit(t) }
            } else if (!t.cancelled) Box(Modifier.size(48.dp).semantics {
                role = Role.Checkbox
                contentDescription = if (locked) "Canvas 已完成" else if (t.done) "撤销完成" else "标记完成"
                stateDescription = if (t.done) "已完成" else "未完成"
            }.press(enabled = !locked) { actions.toggle(row) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(23.dp).then(if (t.done) Modifier.background(scheme.primary, CircleShape)
                    else Modifier.border(1.5.dp, muted.copy(.65f), CircleShape)), contentAlignment = Alignment.Center) {
                    if (t.done) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = scheme.surface)
                }
            }
        }
        val due = t.epoch
        val date = if (due == null) (if (t.event) "待补时间" else "未设截止") else buildString {
            append(if (t.time == null) formatNoticeTime(due).substringBefore(" ") else formatNoticeTime(due))
            if (t.event && t.end != null) append(" – " + t.end)
            if (!t.event) append(" 截止")
            if (!t.done && !t.cancelled && !t.event && t.time != null) append(" · " + assignmentDeadlineLabel(due, now))
            if (t.event && t.time == null) append(" · 待补时间")
        }
        Row(Modifier.padding(top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(date, Modifier.background(whenColor.copy(.1f), RoundedCornerShape(8.dp)).padding(7.dp, 4.dp),
                style = fonts.footnote1, color = whenColor)
            if (t.place.isNotEmpty()) Text(t.place, style = fonts.footnote1, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal val Todo.clockField get() = if (event) PlanField.Start else PlanField.Deadline

internal fun Todo.withPickedClock(field: PlanField, date: LocalDate, value: Change): Todo = when (field) {
    PlanField.Deadline -> copy(day = date.toString(), time = value.startTime, end = null)
    PlanField.Start -> copy(day = date.toString(), time = value.startTime)
    PlanField.End -> copy(end = value.endTime)
    else -> this
}

internal fun Todo.reclassify(category: String): Todo {
    val next = copy(kind = category)
    return next.copy(end = end.takeIf { next.event }, leads = leads.takeIf { event == next.event && category != OTHER },
        parent = parent.takeIf { kind == category })
}

@Composable
internal fun EditTodo(initial: Todo, close: () -> Unit, save: (Todo?) -> Unit) {
    val plan = LocalPlan.current ?: return
    val board = LocalTasks.current.inbox
    val row = board.tasks.find { it.task.id == initial.id }
    val existing = row != null
    var draft by rememberSaveable(initial.id, stateSaver = todoSaver) { mutableStateOf<Todo?>(initial) }
    val item = draft ?: return
    val nextHour = remember { java.time.ZonedDateTime.now(campusZone).plusHours(1).withMinute(0) }
    val day = item.day?.let { LocalDate.parse(it) } ?: nextHour.toLocalDate()
    val suggested = item.time?.let(::clockMinute) ?: if (day == nextHour.toLocalDate()) nextHour.hour * 60 else 540
    var picker by rememberSaveable { mutableStateOf<PlanField?>(null) }
    picker?.let { field ->
        if (field == PlanField.Target) CalendarSheet(if (item.event) "选择日期" else "截止日期", day, LocalDate.of(2000,1,1), LocalDate.of(2100,12,31)) {
            if (it != null) draft = item.copy(day = it.toString())
            picker = null
        } else PlanPicker(field, personal(day).copy(startTime = minuteClock(suggested),
            endTime = if (item.event) item.end ?: minuteClock((suggested+60).coerceAtMost(1439)) else null), plan) { value ->
            if (value != null) draft = item.withPickedClock(field, day, value)
            picker = null
        }
    }
    val invalid = item.event && item.time != null && (item.time >= (item.end ?: "24:00") || item.time == "23:59")
    val review = row?.task?.review?.isNotBlank() == true
    val restoring = row?.task?.cancelled == true
    val title = when {
        restoring -> "恢复待办"
        review -> "核对待办"
        existing -> "编辑待办"
        else -> "添加待办"
    }
    SecondaryScreen(title, close, 16.dp) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in listOf(HOMEWORK, MEETING, TALK, OTHER)) {
                HyperChip(kind, action = if (item.kind == kind) ChipAction.Primary else ChipAction.Neutral) {
                    draft = item.reclassify(kind)
                }
            }
        }
        SettingsSection("内容") {
            InputRow("标题", item.title, "填写待办名称") { draft = item.copy(title = it) }
            InputRow("地点", item.place, "选填") { draft = item.copy(place = it) }
            InputRow("备注", item.note, "选填") { draft = item.copy(note = it) }
        }
        val timingTitle = when {
            item.event -> "日程"
            item.kind == HOMEWORK -> "提交期限"
            else -> "期限"
        }
        SettingsSection(timingTitle) {
            ActionCard(if (item.event) "日期" else "截止日期", item.day ?: "未设置") { picker = PlanField.Target }
            ActionCard(item.clockField.label, item.time ?: "未设置") { picker = item.clockField }
            if (item.event && item.time != null) ActionCard("结束时间", item.end ?: if (clockMinute(item.time) > 1379) "当天 23:59" else "默认 1 小时") { picker = PlanField.End }
            if (item.day != null && item.time != null) ActionCard("仅保留日期", "", navigate = false) {
                draft = item.copy(time = null, end = null)
            }
            if (item.day != null || item.time != null) ActionCard("清除日期和时间", "", navigate = false) {
                draft = item.copy(day = null, time = null, end = null)
            }
        }
        TaskOptions(item, row, { draft = it }, close)
        val hint = when {
            invalid -> "请选择同一天内晚于开始的结束时间"
            item.event && (item.day == null || item.time == null) -> "补齐日期和开始时间后同步至日程"
            item.event && plan.week(day) !in 1..plan.totalWeeks -> "日期不在当前学期内，仅保留在待办中"
            row?.assignment != null -> "修改仅在本机生效"
            else -> null
        }
        if (hint != null) Text(hint, color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        val conflict = remember(plan, item) {
            item.copy(cancelled = false, review = "", dismissed = false).schedule()?.let { draft ->
                val range = Interval(clockMinute(draft.startTime!!), clockMinute(draft.endTime!!))
                plan.busy(day).filter { it.rule != draft.id && it.overlaps(range) }.takeIf { it.isNotEmpty() }
                    ?.joinToString("\n") { "${minuteClock(it.start)}–${minuteClock(it.end)} 与「${it.title}」重叠" }
            }
        }
        ConflictHint(conflict)
        val ready = !review || !item.event || item.day != null && item.time != null
        HyperChip(if (restoring) "确认恢复" else if (review) "确认并保存" else "保存",
            Modifier.fillMaxWidth(), ChipAction.Primary, enabled = item.title.isNotBlank() && !invalid && ready) {
            save(item.copy(title = item.title.trim(), leads = item.leads.takeIf { item.time != null && (item.event || item.kind == HOMEWORK) }, end = item.end.takeIf { item.event },
                acceptedRevision = row?.changes?.lastOrNull()?.key ?: item.acceptedRevision,
                done = row?.task?.done ?: item.done).savedOver(row?.task ?: initial))
        }
        if (row != null && (row.notices.isNotEmpty() || row.assignment != null)) Evidence(row)
        if (existing && row.assignment == null) {
            var confirm by remember { mutableStateOf(false) }
            HyperChip(if (confirm) "确认移除" else if (item.local) "删除待办" else "移出待办，保留原通知",
                Modifier.fillMaxWidth(), ChipAction.Destructive) {
                if (confirm) save(if (item.local) null else item.copy(dismissed = true))
                else confirm = true
            }
        }
    }
}
