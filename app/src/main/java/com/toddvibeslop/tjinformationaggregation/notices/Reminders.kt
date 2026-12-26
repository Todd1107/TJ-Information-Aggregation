package com.toddvibeslop.tjinformationaggregation.notices

import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import com.toddvibeslop.tjinformationaggregation.MainActivity
import com.toddvibeslop.tjinformationaggregation.R
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object Reminders {
    private val mutex = Mutex()
    private const val JOB = 6150
    private const val HOUR = 3600000L
    fun settings(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun clear(context: Context, key: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag?.startsWith("$key/") == true }
            .forEach { manager.cancel(it.tag, it.id) }
        val prefs = settings(context)
        val changes = prefs.edit()
        prefs.all.keys.filter { it.startsWith("$key/") }.forEach { changes.remove(it) }
        changes.apply()
    }

    fun quietEnd(time: Long): Long {
        val at = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
        if (at.hour in 8..22) return time
        val day = if (at.hour == 23) at.toLocalDate().plusDays(1) else at.toLocalDate()
        return day.atTime(8, 0).atZone(at.zone).toInstant().toEpochMilli()
    }

    suspend fun refresh(context: Context, key: String? = null, baseline: Boolean = false) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val prefs = settings(context)
                val scheduler = context.getSystemService(JobScheduler::class.java)
                val manager = context.getSystemService(NotificationManager::class.java)
                val dao = NoticesDatabase.get(context).noticeDao()
                val now = System.currentTimeMillis()
                val enabled = prefs.getBoolean("enabled", false) && allowed(context)
                val quiet = prefs.getBoolean("quiet", true)
                val morning = if (quiet) quietEnd(now) else now
                var next = Long.MAX_VALUE
                val active = mutableSetOf<String>()
                val changes = prefs.edit()
                for (source in listOf(CANVAS_SOURCE_ID, ONE_SOURCE_ID)) {
                    for (account in dao.accounts(source)) {
                        if (source == ONE_SOURCE_ID && onePrefs(context).getString("account", null) != account) continue
                        val prefix = "$account/$source/"
                        val notices = dao.listNotices(source, account)
                        val newest = notices.maxOfOrNull { it.firstSeenAtEpochMs } ?: 0L
                        val cutoff = prefs.getLong(prefix + "seen", newest)
                        val fresh = notices.filter { !it.isRead && it.firstSeenAtEpochMs > cutoff && it.postedAtEpochMs >= now - 30L * 86400000L }
                        val tag = prefix + "news"
                        if (!enabled || !prefs.getBoolean(source, true)) manager.cancel(tag, 1)
                        if (enabled && prefs.getBoolean(source, true) && fresh.isNotEmpty() &&
                            !(baseline && account == key)) {
                            if (morning > now) {
                                next = minOf(next, morning)
                                if (source == ONE_SOURCE_ID) continue
                            }
                            if (morning == now) {
                                val last = prefs.getLong(tag, 0L)
                                val count = if (now - last < 600000) prefs.getInt(tag + "count", 0) else 0
                                val total = count + fresh.size
                                val single = fresh.singleOrNull()?.takeIf { total == 1 }
                                val title = if (source == ONE_SOURCE_ID) "教务公告" else "Canvas 公告"
                                send(context, tag, source, title, single?.title ?: "$total 条新公告",
                                    account, single?.remoteId, now - last < 600000)
                                changes.putLong(tag, now).putInt(tag + "count", total)
                            }
                        }
                        if (morning == now || !enabled || baseline || !prefs.getBoolean(source, true)) changes.putLong(prefix + "seen", newest)
                        if (source != CANVAS_SOURCE_ID || !enabled) continue
                        val leads = listOf(24, 2, 1).filter { prefs.getBoolean("lead$it", it != 1) }
                        for (item in dao.listAssignments(source, account)) {
                            val due = item.dueAtEpochMs ?: continue
                            if (due <= now || item.submissionTypes == "date_only" ||
                                assignmentCompleted(item, now) || item.locallyCompleted) continue
                            val task = prefix + "due/" + CanvasHtml.sha256(item.remoteId) + "/$due"
                            if (leads.isEmpty()) continue
                            active.add(task)
                            val times = leads.map { hours ->
                                val time = due - hours * HOUR
                                if (quiet && quietEnd(time) >= due) {
                                    Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
                                        .minusHours(if (Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).hour < 8) 24 else 0)
                                        .withHour(22).withMinute(55).withSecond(0).withNano(0).toInstant().toEpochMilli()
                                } else if (quiet) quietEnd(time) else time
                            }.distinct().sorted()
                            val passed = times.lastOrNull { it <= now }
                            if (passed != null && passed > prefs.getLong(task, 0L)) {
                                if (morning > now && morning < due) next = minOf(next, morning)
                                else {
                                    if (morning == now && !(baseline && account == key)) {
                                        send(context, task, "deadline", "即将截止，请确认提交", item.title,
                                            account, item.remoteId, false)
                                    }
                                    changes.putLong(task, passed)
                                }
                            }
                            times.firstOrNull { it > now }?.let { next = minOf(next, it) }
                            if (passed != null) next = minOf(next, due)
                        }
                    }
                }
                changes.apply()
                manager.activeNotifications.filter { it.tag?.contains("/due/") == true && it.tag !in active }
                    .forEach { manager.cancel(it.tag, it.id) }
                scheduler.cancel(JOB)
                if (next != Long.MAX_VALUE) {
                    scheduler.schedule(JobInfo.Builder(JOB, ComponentName(context, ReminderJob::class.java))
                        .setMinimumLatency((next - now).coerceAtLeast(1000L)).setPersisted(true).build())
                }
            }
        }

    private fun send(context: Context, tag: String, channel: String, title: String, body: String,
                     account: String, id: String?, silent: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val label = when (channel) {
            "deadline" -> "作业截止"
            ONE_SOURCE_ID -> "教务公告"
            else -> "Canvas 公告"
        }
        manager.createNotificationChannel(NotificationChannel(channel, label, NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, MainActivity::class.java).setAction("juji.$tag")
            .putExtra("channel", channel).putExtra("account", account).putExtra("item", id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(context, channel).setSmallIcon(R.mipmap.juji_launcher)
            .setContentTitle(title).setContentText(body).setOnlyAlertOnce(silent)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pending)
        if (allowed(context)) manager.notify(tag, 1, note.build())
    }
}

class ReminderJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Main).launch {
            try {
                Reminders.refresh(applicationContext)
                jobFinished(params, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                jobFinished(params, true)
            }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Reminders.refresh(context) } finally { pending.finish() }
        }
    }
}