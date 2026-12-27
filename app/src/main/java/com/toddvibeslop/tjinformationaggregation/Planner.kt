package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

internal val campusZone = ZoneId.of(TongjiSchoolConfig.TIME_ZONE_ID)

@Serializable
internal enum class ChangeKind { Personal, Holiday, Transfer, Lesson, Cancel }

@Serializable
internal data class Change(
    val kind: ChangeKind,
    val date: String,
    val target: String = date,
    val title: String = "",
    val room: String = "",
    val first: Int = 1,
    val last: Int = first,
    val original: String = "",
    val replaceDay: Boolean = false,
    val startTime: String? = null,
    val endTime: String? = null,
    val id: String = UUID.randomUUID().toString(),
) {
    val summary get() = when (kind) {
        ChangeKind.Holiday -> "放假停课"
        ChangeKind.Transfer -> if (replaceDay) "整日调休 · 替换当天课程" else "整日补课 · 保留当天课程"
        ChangeKind.Cancel -> "停课 · $title"
        ChangeKind.Lesson -> "调课 · $title"
        ChangeKind.Personal -> title
    }
    val dates get() = if (date == target) date else "$date → $target"
}

internal fun planStore(context: Context, account: String) =
    context.getSharedPreferences("plan_${TongjiSchoolConfig.TERM_ID}_$account", Context.MODE_PRIVATE)

internal fun android.content.SharedPreferences.changes(): List<Change> =
    Json.decodeFromString(getString("changes", "[]") ?: "[]")

internal fun android.content.SharedPreferences.saveChanges(changes: List<Change>) =
    edit().putString("changes", Json.encodeToString(changes)).apply()

internal fun ScheduleDisplay.week(date: LocalDate) =
    Math.floorDiv(ChronoUnit.DAYS.between(firstMonday, date).toInt(), 7) + 1

internal fun ScheduleDisplay.onDate(date: LocalDate) =
    entriesByWeek[week(date)]?.get(date.dayOfWeek.value).orEmpty()

// Resolve against the imported dates, never against another transfer's output.
// A holiday may cover the source of a makeup day. A date swap works in either order.
internal fun ScheduleDisplay.adjusted(changes: List<Change>): ScheduleDisplay {
    if (changes.isEmpty()) return this
    val breaks = changes.filter { it.kind == ChangeKind.Holiday }
    val moves = changes.filter { it.kind == ChangeKind.Transfer }.associateBy { it.date }
    val replaced = moves.values.filter { it.replaceDay }.map { it.target }.toSet()
    val singles = changes.filter { it.kind == ChangeKind.Lesson || it.kind == ChangeKind.Cancel }
        .associateBy { it.original to it.date }
    val result = mutableListOf<ScheduleEntry>()
    fun add(entry: ScheduleEntry, change: Change, source: String, wholeDay: Boolean = false) {
        val date = LocalDate.parse(change.target)
        val first = if (wholeDay) entry.first else change.first
        val last = if (wholeDay) entry.last else change.last
        if (week(date) !in 1..totalWeeks || first !in 1..periods.size || last !in first..periods.size) return
        result += entry.copy(
            id = "${change.id}:${entry.id}", day = date.dayOfWeek.value, weeks = setOf(week(date)),
            first = first, last = last, room = if (wholeDay) entry.room else change.room,
            time = "${change.startTime ?: periods[first - 1].first} – ${change.endTime ?: periods[last - 1].second}",
            adjustment = change, originalId = entry.id, originalDate = source,
        )
    }
    for (entry in entries) {
        val kept = entry.weeks.filterTo(mutableSetOf()) { week ->
            val date = firstMonday.plusWeeks(week - 1L).plusDays(entry.day - 1L).toString()
            val one = singles[entry.id to date]
            val move = moves[date]
            when {
                one != null -> { if (one.kind == ChangeKind.Lesson) add(entry, one, date); false }
                move != null -> { add(entry, move, date, true); false }
                date in replaced || breaks.any { date in it.date..it.target } -> false
                else -> true
            }
        }
        if (kept.isNotEmpty()) result += entry.copy(weeks = kept)
    }
    for (item in changes.filter { it.kind == ChangeKind.Personal }) {
        add(ScheduleEntry(item.id, item.title, "", item.room, 1, 1, 1, emptySet(), "", item.title), item, item.date)
    }
    return copy(entries = result, changes = changes)
}

internal fun ScheduleDisplay.dayLabel(date: LocalDate): String? {
    val day = date.toString()
    return when {
        changes.any { it.kind == ChangeKind.Transfer && it.target == day } -> "补"
        changes.any { (it.kind == ChangeKind.Holiday && day in it.date..it.target) ||
            (it.kind == ChangeKind.Transfer && day == it.date) } -> "休"
        changes.any { it.kind in listOf(ChangeKind.Cancel, ChangeKind.Lesson) && day in listOf(it.date, it.target) } -> "调"
        else -> null
    }
}

internal fun ScheduleDisplay.hasConflict(date: LocalDate): Boolean {
    val lessons = onDate(date)
    return lessons.any { a ->
        lessons.any { b -> a !== b && a.startMinute < b.endMinute && b.startMinute < a.endMinute } ||
            examsByWeek[week(date)].orEmpty().any {
                it.startsAt() < date.atStartOfDay().plusMinutes(a.endMinute.toLong()) &&
                    it.endsAt() > date.atStartOfDay().plusMinutes(a.startMinute.toLong())
            }
    }
}

internal fun clockMinute(clock: String) = java.time.LocalTime.parse(clock).toSecondOfDay() / 60
internal fun minuteClock(minute: Int) = java.time.LocalTime.ofSecondOfDay(minute * 60L).toString()
internal val ScheduleEntry.startMinute get() = clockMinute(time.substringBefore(" – "))
internal val ScheduleEntry.endMinute get() = clockMinute(time.substringAfter(" – "))
internal val ScheduleEntry.personal get() = adjustment?.kind == ChangeKind.Personal

// Coordinates are in timetable rows. A long break costs one row only when used.
internal class PeriodGrid(periods: List<Pair<String, String>>, entries: List<ScheduleEntry>) {
    private val starts = periods.map { clockMinute(it.first) }
    private val ends = periods.map { clockMinute(it.second) }
    val breaks = (1 until periods.size).filter { i ->
        starts[i] - ends[i-1] >= 60 && entries.any {
            it.personal && it.startMinute < starts[i] && it.endMinute > ends[i-1]
        }
    }
    val rows = periods.size + breaks.size
    val positions = starts.indices.map { i -> i + breaks.count { it <= i } }

    fun offset(minute: Int): Float {
        for (i in starts.indices) {
            val row = positions[i].toFloat()
            if (minute < starts[i]) {
                if (i !in breaks) return row
                return row - (starts[i] - minute).toFloat() / (starts[i] - ends[i-1])
            }
            if (minute <= ends[i]) return row + (minute - starts[i]).toFloat() / (ends[i] - starts[i])
        }
        return rows.toFloat()
    }

    fun top(entry: ScheduleEntry) = if (entry.personal) offset(entry.startMinute)
        else positions[entry.first-1].toFloat()

    fun span(entry: ScheduleEntry) = if (entry.personal) offset(entry.endMinute) - top(entry)
        else (positions[entry.last-1] - positions[entry.first-1] + 1).toFloat()

    fun draft(date: LocalDate, row: Int): Change {
        val index = positions.indexOf(row)
        if (index >= 0) return personal(date, index + 1)
        val after = breaks.first { positions[it] - 1 == row }
        return personal(date).copy(startTime = minuteClock(ends[after-1]), endTime = minuteClock(starts[after]))
    }
}

internal fun minuteBlocks(entries: List<ScheduleEntry>): List<OverviewBlock> {
    val originals = entries.associateBy { it.id }
    // dayBlocks uses inclusive intervals, while end times are exclusive.
    return dayBlocks(entries.map { it.copy(first = it.startMinute + 1, last = it.endMinute) })
        .map { it.copy(entry = originals.getValue(it.entry.id)) }
}

internal fun ScheduleDisplay.batchIssue(batch: List<Change>, saved: List<Change>): String? {
    val sources = saved.filter { it.kind == ChangeKind.Transfer }.mapTo(mutableSetOf()) { it.date }
    val ranges = saved.filter { it.kind == ChangeKind.Holiday }.mapTo(mutableSetOf()) { it.dates }
    for ((i, rule) in batch.withIndex()) {
        val error = when (rule.kind) {
            ChangeKind.Transfer -> when {
                rule.date == rule.target -> "请选择不同的补课日期"
                !sources.add(rule.date) -> "原上课日已有补课安排"
                onDate(LocalDate.parse(rule.date)).isEmpty() -> "原上课日没有导入课程"
                else -> null
            }
            ChangeKind.Holiday -> when {
                rule.target < rule.date -> "结束日期不能早于开始日期"
                !ranges.add(rule.dates) -> "这段假期已添加"
                else -> null
            }
            else -> null
        }
        if (error != null) return "第 ${i+1} 项 · $error"
    }
    return null
}
