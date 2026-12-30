package com.toddvibeslop.tjinformationaggregation.notices

import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity

internal const val CHAT_WINDOW = 600_000L

internal data class ChatSeries(val rows: List<NoticeEntity>, val combined: NoticeEntity, val hit: Recognition?) {
    fun extend(next: NoticeEntity, courses: List<String>): ChatSeries? {
        val first = rows.first()
        if (rows.size >= 12 || next.postedAtEpochMs !in rows.last().postedAtEpochMs..first.postedAtEpochMs + CHAT_WINDOW ||
            combined.body.length + next.body.length >= 5000 || rows.any { it.remoteId == next.remoteId }) return null
        val leading = hit == null && !canStartChat(combined.body) && rows.all { leadingDetail(it.body) }
        if (leading) {
            if (rows.size > 3 || next.postedAtEpochMs - first.postedAtEpochMs > 120_000 ||
                !leadingDetail(next.body) && !canStartChat(next.body)) return null
        } else if (!canExtendChat(combined.body, next.body)) return null
        if (hasRevision(next.body) || first.date() != next.date()) return null
        if (hit?.kind != null) {
            // A display title keeps only one clause. A later clause can call the same
            // report "作业", which is how a follow-up refers to its submission time.
            if (hit.kind == HOMEWORK && differentWork(combined.body, next.body)) return null
            val other = next.classify(courses)
            if (other?.kind != null) {
                if (hit.day != null && other.day != null && other.day != hit.day) return null
                if (hit.time != null && other.time != null && other.time != hit.time) return null
                val type = when (hit.kind) { MEETING -> meeting; TALK -> lecture; else -> null }
                if (type != null && type.containsMatchIn(next.body) &&
                    type.find(combined.body)?.value != type.find(next.body)?.value) return null
            }
        }
        val body = combined.body + "\n" + next.body
        val item = first.copy(body = body, summary = CanvasHtml.summary(body),
            isRead = combined.isRead && next.isRead)
        val merged = item.classify(courses)
        if (leading && !leadingDetail(next.body) && merged?.kind == null) return null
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

    fun add(row: NoticeEntity, courses: List<String>, rules: RecognitionRules = RecognitionRules()): ChatSeries {
        val sender = row.author
        val key = if (sender.isNullOrBlank() || row.title.isBlank() || row.title == row.courseName ||
            sender.length >= 100 || row.title.length >= 160) null
            else Sender(row.courseId, row.accountKey, row.title, sender)
        val previous = key?.let { active[it] }
        if (previous != null && previous.rows.any { it.remoteId == row.remoteId }) return previous
        fun authority(item: NoticeEntity) = teacher.containsMatchIn(item.author.orEmpty()) || rules.trusted(item)
        val own = previous?.extend(row, courses)
        // A short clarification needs a single authoritative thread. Never guess among several.
        val peer = if (own == null && key != null && authority(row) && row.body.length <= 120 &&
            (leadingDetail(row.body) || likelyDetail(row.body)) && !studentQuestion(row.body)) {
            active.filter { (other, series) ->
                other != key && other.copy(author = key.author) == key && series.hit?.kind != null &&
                    authority(series.combined) && row.postedAtEpochMs - series.rows.last().postedAtEpochMs in 0L..120000L
            }.entries.singleOrNull()
        } else null
        val extended = own ?: peer?.value?.extend(row, courses)
        if (extended != null && own == null && peer != null) {
            active[peer.key] = extended
            return extended
        }
        // An otherwise unrecognizable correction can only follow an accepted item in this thread.
        val followUp = previous?.hit?.kind != null && row.postedAtEpochMs in
            previous.combined.postedAtEpochMs..previous.combined.postedAtEpochMs + CHAT_WINDOW
        val series = extended ?: ChatSeries(listOf(row), row, row.classify(courses, followUp, rules.trusted(row)))
        if (key != null && (extended != null || canStartChat(row.body) || leadingDetail(row.body) || series.hit != null && hasRevision(row.body))) {
            active.remove(key)
            active[key] = series
            if (active.size > 64) active.remove(active.keys.first())
        }
        return series
    }
}
