package com.toddvibeslop.tjinformationaggregation

import android.app.DatePickerDialog
import android.app.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val editSaver = Saver<Change?, String>(
    save = { it?.let { change -> Json.encodeToString(change) } },
    restore = { Json.decodeFromString<Change>(it) },
)
private val batchSaver = Saver<List<Change>, String>(
    save = { Json.encodeToString(it) }, restore = { Json.decodeFromString(it) },
)

internal val LocalEdit = staticCompositionLocalOf<(Change) -> Unit> { {} }
internal val LocalPlan = staticCompositionLocalOf<ScheduleDisplay?> { null }

internal fun personal(date: LocalDate, first: Int = 1) = Change(ChangeKind.Personal, date.toString(), first = first)

internal fun ScheduleOccurrence.draft(): Change {
    val old = entry.adjustment
    if (old != null && old.kind != ChangeKind.Transfer) return old
    return Change(ChangeKind.Lesson, entry.originalDate ?: date.toString(), date.toString(),
        entry.title, entry.room, entry.first, entry.last, entry.originalId ?: entry.id)
}

private val dayFormat = DateTimeFormatter.ofPattern("M 月 d 日 E", Locale.CHINA)

@Composable
internal fun PlanSettings() {
    val plan = LocalPlan.current ?: return
    val open = LocalEdit.current
    val today = LocalDate.now(campusZone).coerceIn(plan.firstMonday, plan.firstMonday.plusWeeks(plan.totalWeeks.toLong()).minusDays(1))
    SettingsSection("本学期安排") {
        ActionCard("节假日调课", "整日补课、调休或连续放假") { open(Change(ChangeKind.Transfer, today.toString())) }
        ActionCard("添加日程", "也可以长按周课表空白处添加") { open(personal(today)) }
    }
    if (plan.changes.isNotEmpty()) SettingsSection("日程与调课记录") {
        plan.changes.sortedBy { it.target }.forEach { item ->
            val detail = if (item.kind == ChangeKind.Personal) {
                item.date + " · " + (item.startTime ?: plan.periods[item.first-1].first) + " – " +
                    (item.endTime ?: plan.periods[item.last-1].second)
            } else item.dates
            ActionCard(item.summary, detail, "管理") { open(item) }
        }
    }
}

@Composable
private fun InputRow(label: String, value: String, update: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(label, Modifier.width(66.dp), color = scheme.onSurfaceVariantSummary)
        BasicTextField(value, { update(it.take(64)) }, Modifier.weight(1f),
            textStyle = fonts.body1.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary), singleLine = true)
    }
}

@Composable
internal fun EditPlan(base: ScheduleDisplay, initial: Change, close: () -> Unit, save: (List<Change>) -> Unit) {
    val context = LocalContext.current
    var batch by rememberSaveable(initial, stateSaver = batchSaver) { mutableStateOf(listOf(initial)) }
    var index by rememberSaveable(initial) { mutableIntStateOf(0) }
    val item = batch[index]
    fun update(value: Change) { batch = batch.toMutableList().apply { set(index, value) } }
    val personal = item.kind == ChangeKind.Personal
    val holiday = item.kind == ChangeKind.Holiday
    val transfer = item.kind == ChangeKind.Transfer
    val cancel = item.kind == ChangeKind.Cancel
    val source = LocalDate.parse(item.date)
    val dest = LocalDate.parse(item.target)
    val start = item.startTime ?: base.periods[item.first-1].first
    val end = item.endTime ?: base.periods[item.last-1].second
    fun pickTime(isStart: Boolean) {
        val value = java.time.LocalTime.parse(if (isStart) start else end)
        android.app.TimePickerDialog(context, { _, hour, minute ->
            val clock = java.time.LocalTime.of(hour, minute).toString()
            update(if (isStart) item.copy(startTime = clock) else item.copy(endTime = clock))
        }, value.hour, value.minute, true).show()
    }
    val existing = base.changes.any { it.id == item.id }
    val rest = remember(base, initial) { base.changes.filterNot { it.id == initial.id } }
    fun pick(date: LocalDate, result: (String) -> Unit) {
        DatePickerDialog(context, { _, year, month, day -> result(LocalDate.of(year, month + 1, day).toString()) },
            date.year, date.monthValue - 1, date.dayOfMonth).apply {
            val zone = ZoneId.systemDefault()
            datePicker.minDate = base.firstMonday.atStartOfDay(zone).toInstant().toEpochMilli()
            datePicker.maxDate = base.firstMonday.plusWeeks(base.totalWeeks.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        }.show()
    }
    fun slot(start: Boolean) {
        val slots = base.periods.mapIndexed { index, pair -> "第 ${index + 1} 节    ${pair.first} – ${pair.second}" }
        AlertDialog.Builder(context).setTitle(if (start) "开始节次" else "结束节次")
            .setItems(slots.toTypedArray()) { _, i ->
                update(if (start) item.copy(first = i+1, last = maxOf(item.last, i+1)) else item.copy(last = i+1, first = minOf(item.first, i+1)))

            }.show()
    }
    val candidate = if (cancel) item.copy(target = item.date) else item.copy(title = item.title.trim(), room = item.room.trim())
    val original = LocalOriginal.current ?: return
    val pending = if (transfer || holiday) batch else listOf(candidate)
    val preview = remember(original, rest, pending) { original.adjusted(rest + pending) }
    val originLessons = original.onDate(source)
    val changed = preview.entries.filter { it.adjustment?.id == item.id }
    val issue = when {
        personal && start >= end -> "结束时间须晚于开始时间，请选择同一天内的时间"
        personal && candidate.title.isBlank() -> "请填写日程名称"
        holiday || transfer -> original.batchIssue(batch, rest) ?: batch.indexOfFirst { row ->
            row.kind == ChangeKind.Transfer && preview.entries.none { it.adjustment?.id == row.id }
        }.takeIf { it >= 0 }?.let { "第 ${it+1} 项 · 当天课程均已单独调整" }
        !transfer && !holiday && !personal && originLessons.none { it.id == item.original } -> "原课程已变化，请撤销记录后重新选择"
        else -> null
    }
    SecondaryScreen(if (personal) "个人日程" else if (holiday || transfer) "节假日调课" else "调整本次课程", close, 16.dp) {
        if (batch.size == 1 && !existing && (holiday || transfer)) {
            Text("选好日期后可继续添加多项，最后统一保存。", style = fonts.body2, color = scheme.onSurfaceVariantSummary)
        }
        if (batch.size > 1) SettingsSection("本次调整 · 共 ${batch.size} 项") {
            batch.forEachIndexed { i, rule ->
                val conflict = rule.kind == ChangeKind.Transfer && preview.hasConflict(LocalDate.parse(rule.target))
                ActionCard("${i+1}. ${rule.summary}", rule.dates + if (conflict) " · 时间冲突" else "",
                    if (index == i) "编辑中" else "编辑") { index = i }
            }
        }
        if (!personal) {
            SettingsSection(if (transfer || holiday) "调整方式" else item.title + " · " + dayFormat.format(source)) {
                if (transfer || holiday) {
                    SuperSwitch(holiday, { update(item.copy(kind = if (it) ChangeKind.Holiday else ChangeKind.Transfer)) },
                        "仅放假停课", summary = "关闭后可将一整天的课移到另一日期")
                } else {
                    SuperSwitch(cancel, { update(item.copy(kind = if (it) ChangeKind.Cancel else ChangeKind.Lesson)) },
                        "本次停课", summary = "关闭后可更改日期、节次和教室")
                }
            }
        }
        if (!cancel) SettingsSection(if (holiday || transfer) "调整日期" else "时间与地点") {
            if (personal) InputRow("名称", item.title) { update(item.copy(title = it)) }
            if (holiday || transfer) ActionCard(if (holiday) "放假开始" else "原上课日", dayFormat.format(source)) {
                pick(source) { update(item.copy(date = it, target = if (holiday && it > item.target) it else item.target)) }
            }
            ActionCard(if (holiday) "放假结束（含当天）" else if (transfer) "补课日" else "日期", dayFormat.format(dest)) {
                pick(dest) { update(item.copy(target = it, date = if (personal) it else item.date)) }
            }
            if (transfer) SuperSwitch(item.replaceDay, { update(item.copy(replaceDay = it)) }, "替换补课日原有课程",
                summary = "默认保留补课日原有课程。个人日程、考试和单独调整始终保留")
            if (!holiday && !transfer) {
                if (personal) {
                    ActionCard("开始时间", start) { pickTime(true) }
                    ActionCard("结束时间", end) { pickTime(false) }
                } else {
                    ActionCard("开始", "第 ${item.first} 节 · ${base.periods[item.first-1].first}") { slot(true) }
                    ActionCard("结束", "第 ${item.last} 节 · ${base.periods[item.last-1].second}") { slot(false) }
                }
                InputRow("地点", item.room) { update(item.copy(room = it)) }
            }
        }
        if (issue != null) Text(issue, color = scheme.onSurfaceVariantSummary)
        else {
            val summary = when {
                holiday -> "仅暂停日期范围内的原课。补课、单独调整、考试和个人日程保留。"
                transfer -> "按原第 ${base.week(source)} 周的实际课程补课，原日停课。单独调课优先。"
                cancel -> "本次不再显示或提醒，其他周不变。"
                else -> "第 ${preview.week(dest)} 周 · ${dayFormat.format(dest)}"
            }
            Text(summary, color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            if (!holiday && !cancel) {
                SettingsSection("当天预览") {
                    preview.onDate(dest).sortedBy { it.startMinute }.forEach {
                        Text("${it.time}   ${it.title}  ${it.room}", Modifier.padding(14.dp),
                            style = fonts.body2, color = if (it in changed) scheme.primary else scheme.onSurface)
                    }
                }
                if (preview.hasConflict(dest)) Text("当天存在时间冲突，保存后会同时保留。", color = androidx.compose.ui.graphics.Color(0xFFDA6432))
            }
        }
        if ((transfer || holiday) && !existing) {
            HyperChip("＋ 继续添加调整", Modifier.fillMaxWidth(), enabled = issue == null) {
                batch = batch + Change(ChangeKind.Transfer, item.date)
                index = batch.lastIndex
            }
            if (batch.size > 1) HyperChip("移除第 ${index+1} 项", Modifier.fillMaxWidth(), ChipAction.Destructive) {
                batch = batch.filterIndexed { i, _ -> i != index }
                index = index.coerceAtMost(batch.lastIndex)
            }
        }
        HyperChip(if (batch.size > 1) "保存全部 ${batch.size} 项" else "保存",
            Modifier.fillMaxWidth(), ChipAction.Primary, enabled = issue == null) { save(rest + pending) }
        if (existing) {
            var confirm by remember { mutableStateOf(false) }
            HyperChip(if (confirm) "确认移除这条记录" else if (personal) "删除日程" else "撤销调整",
                Modifier.fillMaxWidth(), ChipAction.Destructive) { if (confirm) save(rest) else confirm = true }
        }
    }
}

internal val LocalOriginal = staticCompositionLocalOf<ScheduleDisplay?> { null }
