package com.toddvibeslop.tjinformationaggregation

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.WindowDropdown
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val LocalNotes = staticCompositionLocalOf<SharedPreferences?> { null }
private val shortDate = DateTimeFormatter.ofPattern("M 月 d 日 E", Locale.CHINA)

@Composable
internal fun courseClock(): LocalDateTime {
    val now by produceState(LocalDateTime.now(campusZone)) {
        while (true) {
            value = LocalDateTime.now(campusZone)
            delay(60000 - System.currentTimeMillis() % 60000)
        }
    }
    return now
}

@Composable
internal fun CourseNotes(entry: ScheduleEntry) {
    val store = LocalNotes.current ?: return
    val key = "course:" + entry.courseCode.ifBlank { entry.title + "|" + entry.teacher }
    val labels = listOf("教材", "教室位置", "考核方式", "联系方式", "备注")
    var open by rememberSaveable(key) { mutableStateOf(false) }
    var notes by remember(key) { mutableStateOf(labels.map { store.getString("$key/$it", "").orEmpty() }) }
    var draft by rememberSaveable(key) { mutableStateOf(notes) }
    if (open) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            labels.forEachIndexed { i, label ->
                InputRow(label, draft[i]) { v -> draft = draft.toMutableList().apply { set(i, v) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HyperChip("取消", Modifier.weight(1f)) { open = false }
                HyperChip("保存备注", Modifier.weight(1f), ChipAction.Primary) {
                    notes = draft.map { it.trim() }
                    store.edit().apply {
                        labels.forEachIndexed { i, label ->
                            if (notes[i].isBlank()) remove("$key/$label") else putString("$key/$label", notes[i])
                        }
                    }.apply()
                    open = false
                }
            }
        }
    } else {
        SuperArrow("课程备注", summary = labels.mapIndexedNotNull { i, label ->
            notes[i].takeIf(String::isNotBlank)?.let { "$label  $it" }
        }.joinToString("\n").ifBlank { null }, onClick = { draft = notes; open = true })
    }
}

@Composable
internal fun ConflictHint(message: String?) {
    if (message != null) Text("$message · 仍可保存", color = Color(0xFFCE672A), style = fonts.body2)
}

@Composable
internal fun RepeatOptions(item: Change, plan: ScheduleDisplay, update: (Change) -> Unit) {
    val first = LocalDate.parse(item.target)
    var choosing by rememberSaveable { mutableStateOf(false) }
    val until = item.until?.let(LocalDate::parse) ?: plan.lastDay
    val modes = listOf("不重复", "每天", "每周", "单周", "双周", "自定义")
    SettingsSection("重复") {
        WindowDropdown(modes, modes.indexOf(item.frequency).let { if (it < 0) 5 else it }, "频率") {
            update(item.copy(intervalDays = listOf(0, 1, 7, 7, 7, 2)[it],
                parity = when (it) { 3 -> 1; 4 -> 2; else -> 0 }, until = if (it == 0) null else item.until))
        }
        if (item.intervalDays > 0) {
            if (item.frequency !in modes) {
                val intervals = (2..90).filterNot { it == 7 }
                WindowDropdown(intervals.map { "$it 天" }, intervals.indexOf(item.intervalDays).coerceAtLeast(0),
                    "间隔", maxHeight = 320.dp) { update(item.copy(intervalDays = intervals[it])) }
            }
            SuperArrow("重复至", summary = shortDate.format(until), onClick = { choosing = true })
        }
    }
    if (choosing) CalendarSheet("重复至", maxOf(first, until), first, plan.lastDay) {
        if (it != null) update(item.copy(until = it.toString()))
        choosing = false
    }
}

@Composable
internal fun AvailabilityPage(plan: ScheduleDisplay, first: LocalDate, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(first.toString()) }
    val date = LocalDate.parse(selected)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var week by rememberSaveable { mutableStateOf(0) }
    var length by rememberSaveable { mutableIntStateOf(1) }
    var range by rememberSaveable { mutableIntStateOf(0) }
    val edit = LocalEdit.current
    val durations = listOf(30, 60, 90, 120, 180)
    val ranges = listOf(480 to 1320, 360 to 720, 720 to 1080, 1080 to 1439, 0 to 1439)
    val (start, end) = ranges[range]
    val days = if (week == 0) listOf(date) else (1..7).map { date.with(java.time.DayOfWeek.of(it)) }
    if (choosing) CalendarSheet("选择日期", date, plan.firstMonday, plan.lastDay) {
        if (it != null) selected = it.toString()
        choosing = false
    }
    SecondaryScreen("查空闲", close, 16.dp) {
        SettingsSection("第 ${plan.week(date)} 周") {
            SuperArrow(shortDate.format(date), onClick = { choosing = true })
            WindowDropdown(listOf("当天", "整周"), week, "范围") { week = it }
            WindowDropdown(listOf("08:00 – 22:00", "上午", "下午", "晚上", "全天"), range, "时段") { range = it }
            WindowDropdown(durations.map { "$it 分钟" }, length, "至少") { length = it }
        }
        for (day in days) {
            val busy = remember(plan, day) { plan.busy(day) }
            val slots = freeSlots(busy, durations[length], start, end)
            SettingsSection(shortDate.format(day)) {
                busy.conflicts().forEach {
                    Text("重叠 · $it", Modifier.padding(16.dp, 8.dp), color = Color(0xFFCE672A), style = fonts.body2)
                }
                if (slots.isEmpty()) Text("没有符合条件的空档", Modifier.padding(16.dp), color = scheme.onSurfaceVariantSummary)
                for (slot in slots) ActionCard(slot.time, "", "添加日程") {
                    edit(personal(day).copy(startTime = minuteClock(slot.start),
                        endTime = minuteClock(slot.start + durations[length])))
                }
            }
        }
    }
}

@Composable
internal fun RevisionPage(plan: ScheduleDisplay, close: () -> Unit) {
    val edit = LocalEdit.current
    val now = courseClock()
    val today = now.toLocalDate()
    val exams = plan.examsByWeek.values.flatten().sortedBy { it.startsAt() }
    SecondaryScreen("考试复习", close, 16.dp) {
        if (exams.isEmpty()) Text("本学期暂无考试", color = scheme.onSurfaceVariantSummary)
        for (exam in exams.sortedBy { it.endsAt() <= now }) {
            val start = exam.startsAt()
            val date = start.toLocalDate()
            val days = ChronoUnit.DAYS.between(today, date)
            val status = when {
                exam.endsAt() <= now -> "已结束"
                start <= now -> "考试中"
                days == 0L -> "今天"
                else -> "还有 $days 天"
            }
            val time = start.toLocalTime().toString() + " – " + exam.endsAt().toLocalTime()
            SettingsSection("$status  ·  ${shortDate.format(date)}") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(exam.courseName, style = fonts.title3)
                    Text(listOf(time, exam.location).filter(String::isNotBlank).joinToString("  ·  "),
                        color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                }
                plan.changes.filter { it.examKey == exam.id }.sortedBy { it.target }.forEach { session ->
                    SuperArrow(session.title, summary = "${session.target}  ${session.startTime} – ${session.endTime}" +
                        if (session.intervalDays > 0) " · ${session.frequency}" else "", onClick = { edit(session) })
                }
                if (start > now) SuperArrow("添加复习安排", onClick = {
                    val day = maxOf(plan.firstMonday, today, date.minusDays(1))
                    val before = if (day == date) start.toLocalTime().toSecondOfDay()/60 else 1440
                    val earliest = if (day == today) now.toLocalTime().toSecondOfDay()/60 + 1 else 0
                    val slots = freeSlots(plan.busy(day), 60, maxOf(480, earliest), minOf(before, 1320))
                    val minute = slots.lastOrNull()?.let { 1140.coerceIn(it.start, it.end - 60) }
                        ?: maxOf(earliest, before - 90).coerceIn(0, 1379)
                    edit(personal(day).copy(title = "复习 · ${exam.courseName}", examKey = exam.id,
                        startTime = minuteClock(minute), endTime = minuteClock(minute + 60)))
                })
            }
        }
    }
}
