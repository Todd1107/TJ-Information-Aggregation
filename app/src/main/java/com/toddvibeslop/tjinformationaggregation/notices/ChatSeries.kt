package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity

internal const val CHAT_WINDOW = 180_000L

internal data class ChatSeries(val rows: List<NoticeEntity>, val combined: NoticeEntity, val hit: Recognition?) {
    fun extend(next: NoticeEntity, courses: List<String>): ChatSeries? {
        val first = rows.first()
        if (rows.size >= 5 || next.postedAtEpochMs !in rows.last().postedAtEpochMs..first.postedAtEpochMs + CHAT_WINDOW ||
            combined.body.length + next.body.length >= 5000 || rows.any { it.remoteId == next.remoteId } ||
            !canExtendChat(combined.body, next.body)) return null
        val body = combined.body + "\n" + next.body
        val item = first.copy(body = body, summary = CanvasHtml.summary(body),
            isRead = combined.isRead && next.isRead)
        val merged = item.classify(courses)
        if (hit?.kind != null && merged?.kind != hit.kind) return null
        if (hit != null && merged == null) return null
        return ChatSeries(rows + next, item, merged)
    }
}

// Confine to the listener's serialized worker or to a single Inbox projection.
// Unconfirmed fragments live only in this small, short-lived buffer.
internal class ChatSeriesBuffer {
    private data class Sender(val source: String, val account: String, val group: String, val author: String)
    private val active = linkedMapOf<Sender, ChatSeries>()

    val pending get() = active.isNotEmpty()

    fun expire(now: Long) {
        active.values.removeAll { now - it.combined.postedAtEpochMs > CHAT_WINDOW }
    }

    fun add(row: NoticeEntity, courses: List<String>): ChatSeries {
        val sender = row.author
        val key = if (sender.isNullOrBlank() || row.title.isBlank() || row.title == row.courseName ||
            sender.length >= 100 || row.title.length >= 160) null
            else Sender(row.courseId, row.accountKey, row.title, sender)
        val previous = key?.let { active[it] }
        if (previous != null && previous.rows.any { it.remoteId == row.remoteId }) return previous
        val extended = previous?.extend(row, courses)
        val series = extended ?: ChatSeries(listOf(row), row, row.classify(courses))
        if (key != null && (extended != null || canStartChat(row.body))) {
            active.remove(key)
            active[key] = series
            if (active.size > 64) active.remove(active.keys.first())
        }
        return series
    }
}
