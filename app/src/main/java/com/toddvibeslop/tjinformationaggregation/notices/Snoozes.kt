package com.toddvibeslop.tjinformationaggregation.notices

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

internal fun snoozeAction(context: Context, tag: String, event: Boolean): Notification.Action {
    val action = Intent(context, ReminderReceiver::class.java).setAction("later." + CanvasHtml.sha256(tag))
        .putExtra("later", tag).putExtra("event", event)
    val pending = PendingIntent.getBroadcast(context, 0, action,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    return Notification.Action.Builder(null, "10 分钟后提醒", pending).build()
}

internal class Snoozes(context: Context, event: Boolean, private val now: Long) {
    private val prefs = context.getSharedPreferences("snooze-$event", Context.MODE_PRIVATE)
    private val stale = prefs.all.toMutableMap()

    fun due(tag: String, end: Long): Long {
        val key = CanvasHtml.sha256(tag)
        val due = stale[key] as? Long ?: return Long.MAX_VALUE
        if (due >= end) return Long.MAX_VALUE
        if (due > now) stale.remove(key)
        return due
    }

    fun finish() {
        val editor = prefs.edit()
        stale.forEach { (key, old) -> if (prefs.getLong(key, -1L) == old) editor.remove(key) }
        editor.apply()
    }

    companion object {
        fun defer(context: Context, tag: String, event: Boolean) {
            context.getSharedPreferences("snooze-$event", Context.MODE_PRIVATE).edit()
                .putLong(CanvasHtml.sha256(tag), System.currentTimeMillis() + 600000L).apply()
        }
    }
}
