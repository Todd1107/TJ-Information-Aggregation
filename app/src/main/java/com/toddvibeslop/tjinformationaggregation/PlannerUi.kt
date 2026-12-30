package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import java.time.LocalDate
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
    if (old != null && old.kind != ChangeKind.Transfer) return if (old.intervalDays > 0) old.copy(pivot = date.toString()) else old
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
    }
    val records = plan.changes.filterNot { it.id.startsWith("todo:") }
    if (records.isNotEmpty()) SettingsSection("日程与调课记录") {
        records.sortedBy { it.target }.forEach { item ->
            val detail = if (item.kind == ChangeKind.Personal) {
                item.date + " · " + (item.startTime ?: plan.periods[item.first-1].first) + " – " +
                    (item.endTime ?: plan.periods[item.last-1].second)
            } else item.dates
            ActionCard(item.summary, detail + if (item.intervalDays > 0) " · ${item.frequency}" else "") { open(item) }
        }
    }
}

@Composable
internal fun InputRow(label: String, value: String, hint: String = "", update: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(label, Modifier.width(82.dp), color = scheme.onSurfaceVariantSummary)
        BasicTextField(value, { update(it.take(64)) }, Modifier.weight(1f),
            textStyle = fonts.body1.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary), singleLine = true,
            decorationBox = { input ->
                Box {
                    if (value.isEmpty()) Text(hint, style = fonts.body1, color = scheme.onSurfaceVariantSummary.copy(.65f))
                    input()
                }
            })
    }
}

@Composable
internal fun EditPlan(base: ScheduleDisplay, initial: Change, close: () -> Unit, save: (List<Change>) -> Unit) {
    var picker by rememberSaveable { mutableStateOf<PlanField?>(null) }
    var batch by rememberSaveable(initial, stateSaver = batchSaver) { mutableStateOf(listOf(initial.scoped(0).takeIf { initial.pivot != null } ?: initial.scoped(2))) }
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
    val existing = base.changes.any { it.id == item.id }
    val prior = base.changes.firstOrNull { it.id == initial.id }
    val series = prior != null && prior.intervalDays > 0
    val pivot = initial.pivot ?: initial.target
    var mode by rememberSaveable(initial) { mutableIntStateOf(if (initial.pivot != null) 0 else 2) }
    val newId = rememberSaveable(initial) { java.util.UUID.randomUUID().toString() }
    val rest = remember(base, initial, mode) {
        base.changes.filterNot { it.id == initial.id } + listOfNotNull(prior?.keepBefore(pivot, mode))
    }
    picker?.let { field ->
        PlanPicker(field, item, base) { change ->
            if (change != null) update(change)
            picker = null
        }
    }
    val candidate = if (cancel) item.copy(target = item.date) else item.copy(title = item.title.trim(), room = item.room.trim())
    val original = LocalOriginal.current ?: return
    val pending = if (transfer || holiday) batch else listOf(if (series && mode != 2) candidate.copy(id = newId) else candidate)
    val preview = remember(original, rest, pending) { original.adjusted(rest + pending) }
    val originLessons = original.onDate(source)
    val dates = remember(base, item) { base.datesOf(item) }
    val issue = when {
        personal && dest !in base.firstMonday..base.lastDay -> "日期超出当前学期"
        personal && start >= end -> "结束时间须晚于开始时间，请选择同一天内的时间"
        personal && item.until != null && item.until < item.target -> "重复结束日期早于开始日期"
        personal && dates.isEmpty() -> "所选日期内没有符合条件的周次"
        personal && candidate.title.isBlank() -> "请填写日程名称"
        holiday || transfer -> original.batchIssue(batch, rest) ?: batch.indexOfFirst { row ->
            row.kind == ChangeKind.Transfer && preview.entries.none { it.adjustment?.id == row.id }
        }.takeIf { it >= 0 }?.let { "第 ${it+1} 项 · 当天课程均已单独调整" }
        !transfer && !holiday && !personal && originLessons.none { it.id == item.original } -> "原课程已变化，请撤销记录后重新选择"
        else -> null
    }
    SecondaryScreen(if (personal) "个人日程" else if (holiday || transfer) "节假日调课" else "调整本次课程", close, 16.dp) {
        if (series) SettingsSection("修改或删除") {
            top.yukonga.miuix.kmp.extra.WindowDropdown(listOf("仅这一次", "这次及以后", "整个系列"), mode, "范围") {
                val timed = initial.copy(startTime = item.startTime, endTime = item.endTime,
                    title = item.title, room = item.room, tint = item.tint)
                mode = it
                update(timed.scoped(mode))
            }
        }
        if (batch.size > 1) SettingsSection("本次调整 · 共 ${batch.size} 项") {
            batch.forEachIndexed { i, rule ->
                val conflict = rule.kind == ChangeKind.Transfer && preview.hasConflict(LocalDate.parse(rule.target))
                ActionCard("${i+1}. ${rule.summary}", rule.dates + if (conflict) " · 时间冲突" else "",
                    if (index == i) "编辑中" else "编辑", navigate = false) { index = i }
            }
        }
        if (!personal) {
            SettingsSection(if (transfer || holiday) "调整方式" else item.title + " · " + dayFormat.format(source)) {
                if (transfer || holiday) {
                    SuperSwitch(holiday, { update(item.copy(kind = if (it) ChangeKind.Holiday else ChangeKind.Transfer)) },
                        "仅放假停课")
                } else {
                    SuperSwitch(cancel, { update(item.copy(kind = if (it) ChangeKind.Cancel else ChangeKind.Lesson)) },
                        "本次停课")
                }
            }
        }
        if (!cancel) SettingsSection(if (holiday || transfer) "调整日期" else "时间与地点") {
            if (personal) InputRow("名称", item.title) { update(item.copy(title = it)) }
            if (holiday || transfer) ActionCard(if (holiday) "放假开始" else "原上课日", dayFormat.format(source)) {
                picker = PlanField.Source
            }
            ActionCard(if (holiday) "放假结束（含当天）" else if (transfer) "补课日" else "日期", dayFormat.format(dest)) {
                picker = PlanField.Target
            }
            if (transfer) SuperSwitch(item.replaceDay, { update(item.copy(replaceDay = it)) }, "替换补课日原有课程",
                summary = "保留个人日程、考试和单独调课")
            if (!holiday && !transfer) {
                if (personal) {
                    ActionCard("开始时间", start) { picker = PlanField.Start }
                    ActionCard("结束时间", end) { picker = PlanField.End }
                } else {
                    ActionCard("开始", "第 ${item.first} 节 · ${base.periods[item.first-1].first}") { picker = PlanField.First }
                    ActionCard("结束", "第 ${item.last} 节 · ${base.periods[item.last-1].second}") { picker = PlanField.Last }
                }
                InputRow("地点", item.room) { update(item.copy(room = it)) }
            }
        }
        if (personal) {
            SettingsSection("日程颜色") { ColorOptions(item.tint) { update(item.copy(tint = it)) } }
            if (!series || mode != 0) RepeatOptions(item, base, ::update)
            if (item.intervalDays > 0 && dates.isNotEmpty()) {
                Text("共 ${dates.size} 次 · 首次 ${dayFormat.format(dates.first())} · 末次 ${dayFormat.format(dates.last())}",
                    color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            }
        }
        if (issue != null) Text(issue, color = scheme.onSurfaceVariantSummary)
        else ConflictList(preview, pending)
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
        HyperChip(if (batch.size > 1) "保存全部 ${batch.size} 项" else if (series && mode == 2) "保存整个系列" else "保存",
            Modifier.fillMaxWidth(), ChipAction.Primary, enabled = issue == null) { save(rest + pending) }
        if (existing) {
            var confirm by remember(mode, item) { mutableStateOf(false) }
            val label = if (series && mode == 2) "删除整个系列" else if (personal) "删除日程" else "撤销调整"
            HyperChip(label, Modifier.fillMaxWidth(), ChipAction.Destructive) { confirm = true }
            if (confirm) GlassPrompt("$label？", if (series && mode == 2) "系列中的所有日程都将移除。" else item.date,
                label, { confirm = false }, destructive = true) {
                confirm = false
                save(rest)
            }
        }
    }
}

internal val LocalOriginal = staticCompositionLocalOf<ScheduleDisplay?> { null }
