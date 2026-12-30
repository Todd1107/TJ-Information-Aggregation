package com.toddvibeslop.tjinformationaggregation

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal val ScheduleDisplay.lastDay: LocalDate get() = firstMonday.plusWeeks(totalWeeks.toLong()).minusDays(1)

internal fun ScheduleDisplay.datesOf(change: Change): List<LocalDate> {
    val first = LocalDate.parse(change.target)
    if (change.intervalDays <= 0) return listOf(first)
    val limit = minOf(change.until?.let(LocalDate::parse) ?: lastDay, lastDay)
    val step = if (change.parity == 0) change.intervalDays.toLong() else 7L
    return generateSequence(first) { it.plusDays(step) }.takeWhile { it <= limit }.filter {
        it.toString() !in change.excluded && it >= firstMonday && (change.parity == 0 || (week(it) - 1) % 2 + 1 == change.parity)
    }.toList()
}

internal val Change.frequency get() = when {
    parity == 1 -> "单周"
    parity == 2 -> "双周"
    intervalDays == 0 -> "不重复"
    intervalDays == 1 -> "每天"
    intervalDays == 7 -> "每周"
    else -> "每 $intervalDays 天"
}

internal data class Interval(val start: Int, val end: Int, val title: String = "", val rule: String? = null) {
    fun overlaps(other: Interval) = start < other.end && other.start < end
    val time get() = "${minuteClock(start)} – ${minuteClock(end)}"
}

internal fun ScheduleDisplay.busy(date: LocalDate): List<Interval> = buildList {
    onDate(date).forEach { add(Interval(it.startMinute, it.endMinute, it.title, it.adjustment?.id)) }
    examsByWeek[week(date)].orEmpty().filter { it.startsAt().toLocalDate() == date }.forEach {
        add(Interval(it.startsAt().toLocalTime().toSecondOfDay()/60,
            ChronoUnit.MINUTES.between(date.atStartOfDay(), it.endsAt()).toInt().coerceAtMost(1440),
            "${it.courseName}考试"))
    }
}.sortedBy { it.start }

internal fun List<Interval>.conflicts(rules: Set<String>? = null) = buildList {
    for ((i, a) in this@conflicts.withIndex()) for (j in i+1 until this@conflicts.size) {
        val b = this@conflicts[j]
        if (a.overlaps(b) && (rules == null || a.rule in rules || b.rule in rules)) {
            add(if (rules != null && b.rule in rules) a.title else b.title.takeIf { rules != null } ?: "${a.title}、${b.title}")
        }
    }
}.distinct()

internal fun ScheduleDisplay.hasConflict(date: LocalDate) = busy(date).conflicts().isNotEmpty()

internal fun ScheduleDisplay.conflictHint(pending: List<Change>): String? {
    val rules = pending.mapTo(mutableSetOf()) { it.id }
    val hits = pending.flatMap { datesOf(it) }.distinct().sorted().mapNotNull { date ->
        busy(date).conflicts(rules).firstOrNull()?.let { "${date.monthValue}/${date.dayOfMonth} 与「$it」重叠" }
    }
    return hits.firstOrNull()?.plus(if (hits.size > 1) "（共 ${hits.size} 天）" else "")
}

internal fun freeSlots(busy: List<Interval>, minLength: Int, start: Int = 480, end: Int = 1320): List<Interval> = buildList {
    var cursor = start
    for (item in busy.sortedBy { it.start }) {
        if (item.start >= end) break
        if (item.start - cursor >= minLength) add(Interval(cursor, item.start))
        cursor = maxOf(cursor, item.end)
    }
    if (end - cursor >= minLength) add(Interval(cursor, end))
}

internal fun ScheduleDisplay.countdown(now: LocalDateTime): String? {
    val minute = now.toLocalTime().toSecondOfDay()/60
    val lesson = onDate(now.toLocalDate()).filter { !it.personal && it.endMinute > minute }.minByOrNull { it.startMinute }
        ?: return null
    val active = lesson.startMinute <= minute
    val delta = (if (active) lesson.endMinute else lesson.startMinute) - minute
    val duration = if (delta >= 60) "${delta/60}时" + if (delta%60 == 0) "" else "${delta%60}分" else "$delta 分"
    return duration + if (active) "后下课" else "后上课"
}
