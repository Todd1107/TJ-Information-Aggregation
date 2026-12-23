package com.toddvibeslop.tjinformationaggregation.notices

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object CanvasRetryPolicy {
    private const val DEFAULT_RATE_LIMIT_MS = 60_000L
    private const val BASE_BACKOFF_MS = 30_000L
    private const val MAX_BACKOFF_MS = 30L * 60L * 1000L

    fun retryAfterMillis(header: String?, nowEpochMs: Long): Long {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return DEFAULT_RATE_LIMIT_MS
        raw.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(1L) * 1000L).coerceAtMost(24L * 60L * 60L * 1000L)
        }
        val date = runCatching {
            ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrNull() ?: return DEFAULT_RATE_LIMIT_MS
        return (date - nowEpochMs).coerceAtLeast(1_000L).coerceAtMost(24L * 60L * 60L * 1000L)
    }

    fun backoffMillis(consecutiveFailures: Int, jitterMs: Long = 0L): Long {
        val exponent = (consecutiveFailures.coerceIn(1, 8) - 1)
        val base = (BASE_BACKOFF_MS shl exponent).coerceAtMost(MAX_BACKOFF_MS)
        return (base + jitterMs.coerceAtLeast(0L)).coerceAtMost(MAX_BACKOFF_MS)
    }
}
