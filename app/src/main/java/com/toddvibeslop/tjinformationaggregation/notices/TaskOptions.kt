package com.toddvibeslop.tjinformationaggregation.notices

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.*
import top.yukonga.miuix.kmp.extra.WindowDropdown
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun TaskOptions(item: Todo, row: TaskRow?, change: (Todo) -> Unit, close: () -> Unit) {
    val board = LocalTasks.current.inbox
    val links = LocalLinks.current ?: return
    val subjects = LocalOriginal.current?.entries.orEmpty().distinctBy { it.subjectKey }.sortedBy { it.title }
    var expanded by remember { mutableStateOf(false) }
    val label = subjects.firstOrNull { it.subjectKey == item.subject }?.title ?: when (item.subject) {
        null -> "自动匹配"
        "" -> "无课程"
        else -> "未找到课程"
    }
    val canAlert = (item.kind == HOMEWORK || item.event) && item.time != null && item.day != null
    SettingsSection("更多") {
        val summary = if (!canAlert) label else label + " · " + when {
            item.leads == null -> "默认提醒"
            item.leads.isEmpty() -> "不提醒"
            else -> "${item.leads.size} 次提醒"
        }
        ActionCard(if (row == null) "课程与提醒" else "课程、提醒与合并", summary, expanded = expanded) { expanded = !expanded }
        if (expanded) {
            val keys = listOf(null, "") + subjects.map { it.subjectKey }
            WindowDropdown(listOf("自动匹配", "无课程") + subjects.map { (it.title + " " + it.teacher).trim() },
                keys.indexOf(item.subject).coerceAtLeast(0), "所属课程") { change(item.copy(subject = keys[it])) }
            if (canAlert) {
                SuperSwitch(item.leads != null, { change(item.copy(leads = if (it) listOf(if (item.event) 15 else 120) else null)) },
                    "自定义提醒", summary = "需开启对应的提醒开关")
                item.leads?.let { selected ->
                    FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (minutes in listOf(5, 10, 15, 30, 60, 120, 360, 720, 1440, 2880)) {
                            val on = minutes in selected
                            val title = if (minutes < 60) "$minutes 分钟" else "${minutes/60} 小时"
                            HyperChip(title, action = if (on) ChipAction.Primary else ChipAction.Neutral) {
                                change(item.copy(leads = if (on) selected - minutes else selected + minutes))
                            }
                        }
                    }
                }
            }
            if (row != null) {
                val targets = board.tasks.filter { it.task.kind == item.kind && it.task.id != item.id &&
                    !it.task.cancelled && !it.task.done && it.task.review.isBlank() }
                if (targets.isNotEmpty() && row.assignment == null && row.children.isEmpty() && !item.done && !item.cancelled) {
                    WindowDropdown(listOf("独立保留") + targets.map { it.task.title + " " + it.task.day.orEmpty() },
                        targets.indexOfFirst { it.task.id == item.parent } + 1, "合并到") { index ->
                        change(item.copy(parent = targets.getOrNull(index - 1)?.task?.id))
                    }
                }
                if (item.parent != null) {
                    val target = targets.firstOrNull { it.task.id == item.parent }
                    if (target != null) top.yukonga.miuix.kmp.basic.Text("保存后沿用目标待办的时间和提醒",
                        Modifier.padding(14.dp), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                }
                row.children.forEach { child ->
                    ActionCard(child.title, "已合并", "拆出", navigate = false) { links.change(child.copy(parent = null, standalone = true)); close() }
                }
                val originals = row.notices.flatMap(board::originals)
                if (originals.size > 1 || row.assignment != null) {
                    originals.filter { it.taskId() != item.id && row.children.none { child -> child.id == it.taskId() } }.forEach { n ->
                        var confirm by remember(n.identity) { mutableStateOf(false) }
                        ActionCard(n.platform(), n.body.take(64), "拆为待办", navigate = false) { confirm = true }
                        if (confirm) GlassPrompt("拆为独立待办？", n.body.take(120), "拆出", { confirm = false }) {
                            confirm = false
                            val hit = n.classify(subjects.map { it.title })
                            links.change(Todo(n.taskId(), hit?.title ?: n.body.take(48).ifBlank { n.title },
                                hit?.kind ?: item.kind, hit?.day, hit?.time, hit?.end, hit?.place.orEmpty(),
                                edited = true, standalone = true))
                            close()
                        }
                    }
                }
            }
        }
    }
}
