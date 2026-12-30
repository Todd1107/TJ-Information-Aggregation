package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.WindowDropdown
import java.time.LocalDate
import kotlin.math.*

internal fun Change.keepBefore(day: String, scope: Int): Change? = when {
    intervalDays == 0 || scope == 2 -> null
    scope == 0 -> copy(excluded = excluded + day)
    day <= target -> null
    else -> copy(until = LocalDate.parse(day).minusDays(1).toString())
}

internal fun Change.scoped(scope: Int): Change {
    val start = pivot ?: target
    val shifted = draggedTo ?: start
    val delta = LocalDate.parse(shifted).toEpochDay() - LocalDate.parse(start).toEpochDay()
    val day = if (scope == 2) LocalDate.parse(target).plusDays(delta).toString() else shifted
    return copy(date = if (kind == ChangeKind.Personal) day else date,
        target = day, intervalDays = if (scope == 0) 0 else intervalDays,
        parity = if (scope == 0) 0 else parity, until = until.takeUnless { scope == 0 },
        excluded = if (scope == 0) emptySet() else excluded.mapTo(mutableSetOf()) {
            LocalDate.parse(it).plusDays(delta).toString()
        }, pivot = null, draggedTo = null)
}

@Composable
internal fun ColorOptions(value: String?, update: (String?) -> Unit) {
    val options = listOf(null, "Math", "Physics", "Code", "English", "Art", "Lab", "Sport", "City", "Data")
    WindowDropdown(listOf("自动", "雾蓝", "薄荷", "浅紫", "杏橙", "樱粉", "浅黄", "青柠", "天蓝", "珊瑚"),
        options.indexOf(value).coerceAtLeast(0), "颜色") { update(options[it]) }
}

@Composable
internal fun ConflictList(plan: ScheduleDisplay, pending: List<Change>) {
    val conflicts = remember(plan, pending) {
        val ids = pending.map { it.id }.toSet()
        pending.flatMap { plan.datesOf(it) }.distinct().sorted().flatMap { date ->
            val all = plan.busy(date)
            all.filter { a -> all.any { b -> a !== b && b.rule in ids && a.overlaps(b) } }
                .map { "$date  ${minuteClock(it.start)}–${minuteClock(it.end)}  ${it.title}" }
        }
    }
    if (conflicts.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    SettingsSection("时间冲突 · 仍可保存") {
        if (conflicts.size == 1) Text(conflicts.first(), Modifier.padding(16.dp), color = scheme.onSurface)
        else ActionCard(conflicts.first(), "共 ${conflicts.size} 项重叠安排", expanded = expanded) { expanded = !expanded }
        if (expanded) conflicts.drop(1).forEach { Text(it, Modifier.padding(16.dp), color = scheme.onSurface) }
    }
}

internal fun Modifier.dragSchedule(item: ScheduleOccurrence, axis: PeriodGrid, width: Dp, unit: Dp,
                                   edit: (Change) -> Unit): Modifier {
    val entry = item.entry
    if (!entry.personal || entry.adjustment!!.id.startsWith("todo:")) return this
    return composed {
        var offset by remember(item) { mutableStateOf(Offset.Zero) }
        var edge by remember(item) { mutableIntStateOf(0) }
        val onEdit by rememberUpdatedState(edit)
        zIndex(if (offset == Offset.Zero) 0f else 2f)
            .graphicsLayer {
                if (edge == 0) {
                    translationX = offset.x
                    translationY = offset.y
                } else if (size.height > 0f) {
                    transformOrigin = TransformOrigin(.5f, if (edge < 0) 1f else 0f)
                    scaleY = (1f + edge * offset.y / size.height).coerceAtLeast(.1f)
                }
                if (offset != Offset.Zero) alpha = .85f
            }
            .pointerInput(item, axis, width, unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        edge = when {
                            it.y < size.height * .22f -> -1
                            it.y > size.height * .78f -> 1
                            else -> 0
                        }
                    },
                    onDragCancel = { offset = Offset.Zero },
                    onDragEnd = {
                        val days = (offset.x / width.toPx()).roundToInt()
                        val rows = offset.y / unit.toPx()
                        val start = entry.startMinute
                        val end = entry.endMinute
                        val at = if (edge > 0) end else start
                        val target = axis.offset(at) + rows
                        val minute = if (abs(rows) < .08f) at else
                            (0..1435 step 5).minWith(compareBy<Int> { abs(axis.offset(it) - target) }
                                .thenBy { if (edge > 0) it else -it })
                        val from = when (edge) {
                            -1 -> minute.coerceAtMost(end - 1)
                            1 -> start
                            else -> minute.coerceIn(0, 1439 - end + start)
                        }
                        val to = when (edge) {
                            -1 -> end
                            1 -> minute.coerceAtLeast(start + 1)
                            else -> from + end - start
                        }
                        offset = Offset.Zero
                        if (days != 0 || start != from || end != to)
                            onEdit(item.draft().copy(draggedTo = item.date.plusDays(days.toLong()).toString(),
                                startTime = minuteClock(from), endTime = minuteClock(to)))
                    }
                ) { change, delta ->
                    change.consume()
                    offset += if (edge == 0) delta else Offset(0f, delta.y)
                }
            }
    }
}
