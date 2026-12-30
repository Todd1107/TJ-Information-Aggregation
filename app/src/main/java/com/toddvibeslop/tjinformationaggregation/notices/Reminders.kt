package com.toddvibeslop.tjinformationaggregation.notices

import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import com.toddvibeslop.tjinformationaggregation.R
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object Reminders {
    private val mutex = Mutex()
    private const val JOB = 6150
    fun settings(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    fun allowed(context: Context) = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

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

    internal fun reminderTimes(due: Long, leads: List<Int>, quiet: Boolean): List<Long> {
        return minuteTimes(due, leads.map { it * 60 }, quiet)
    }

    private fun minuteTimes(due: Long, leads: List<Int>, quiet: Boolean): List<Long> {
        val deadline = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
        return leads.map { minutes ->
            val time = due - minutes * 60000L
            when {
                !quiet -> time
                quietEnd(time) < due -> quietEnd(time)
                else -> {
                    val day = if (deadline.hour <= 8) deadline.toLocalDate().minusDays(1) else deadline.toLocalDate()
                    day.atTime(22, 55).atZone(deadline.zone).toInstant().toEpochMilli()
                }
            }
        }.distinct().sorted()
    }

    internal fun homeworkTimes(item: Todo, now: Long, leads: List<Int>, quiet: Boolean): List<Long> {
        val due = item.homeworkDue(now) ?: return emptyList()
        if (item.time != null && item.leads != null) return minuteTimes(due, item.leads, quiet)
        if (leads.isEmpty()) return emptyList()
        if (item.time != null) return reminderTimes(due, leads, quiet)
        // Date-only submissions never acquire a fabricated precise deadline.
        return listOf(LocalDate.parse(item.day).atTime(9, 0)
            .atZone(com.toddvibeslop.tjinformationaggregation.campusZone).toInstant().toEpochMilli())
    }

    internal data class DeadlinePlan(val tag: String, val passed: Long?, val next: Long)

    internal fun deadlinePlan(item: AssignmentEntity, now: Long, leads: List<Int>, quiet: Boolean): DeadlinePlan? {
        val due = item.dueAtEpochMs ?: return null
        if (due <= now || item.submissionTypes == "date_only" || leads.isEmpty() ||
            item.completedByCanvas(now) || item.locallyCompleted) return null
        val tag = "${item.accountKey}/${item.sourceId}/due/${CanvasHtml.sha256(item.remoteId)}/$due"
        val times = reminderTimes(due, leads, quiet)
        return DeadlinePlan(tag, times.lastOrNull { it <= now }, times.firstOrNull { it > now } ?: due)
    }

    suspend fun refresh(context: Context, key: String? = null, baseline: Boolean = false,
                        fromJob: Boolean = false, suppressPast: Boolean = false) =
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
                var nextAlert = Long.MAX_VALUE
                val active = mutableSetOf<String>()
                val snoozes = Snoozes(context, false, now)
                val cancel = mutableSetOf<String>()
                val changes = prefs.edit()
                val rules = recognitionRules(context)
                val activeCanvas = CanvasCredentialStore(context).load()?.accountKey
                var canvasNotices: List<NoticeEntity>? = null
                for (source in listOf(CANVAS_SOURCE_ID, ONE_SOURCE_ID)) {
                    for (account in dao.accounts(source)) {
                        if (source == CANVAS_SOURCE_ID && account != activeCanvas) continue
                        if (source == ONE_SOURCE_ID && onePrefs(context).getString("account", null) != account) continue
                        val prefix = "$account/$source/"
                        val cached = dao.listNotices(source, account)
                        if (source == CANVAS_SOURCE_ID) canvasNotices = cached
                        val notices = cached.filter(rules::allows)
                        val newest = notices.maxOfOrNull { it.firstSeenAtEpochMs } ?: 0L
                        val cutoff = prefs.getLong(prefix + "seen", newest)
                        val fresh = notices.filter {
                            !it.isRead && it.firstSeenAtEpochMs > cutoff && it.postedAtEpochMs >= now - 30L * 86400000L
                        }
                        val tag = prefix + "news"
                        if (!enabled || !prefs.getBoolean(source, true) || notices.none { !it.isRead }) {
                            manager.cancel(tag, 1)
                            changes.remove(tag + "count")
                        }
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
                        if (morning == now || !enabled || (baseline && account == key) || !prefs.getBoolean(source, true)) changes.putLong(prefix + "seen", newest)
                    }
                }
                if (enabled) {
                    val leads = listOf(24, 2, 1).filter { prefs.getBoolean("lead$it", it != 1) }
                    for (row in readInbox(context, activeCanvas, canvasNotices).tasks) {
                        val item = row.task
                        val due = item.homeworkDue(now) ?: continue
                        val times = homeworkTimes(item, now, leads, quiet)
                        if (times.isEmpty()) continue
                        val account = row.assignment?.accountKey ?: DEVICE_ACCOUNT
                        val task = row.assignment?.let {
                            "$account/${it.sourceId}/due/${CanvasHtml.sha256(it.remoteId)}/$due"
                        } ?: "local/due/${item.id}/$due"
                        val repeat = snoozes.due(task, due)
                        val passed = maxOf(times.lastOrNull { it <= now } ?: 0L, repeat.takeIf { it <= now } ?: 0L).takeIf { it > 0 }
                        nextAlert = minOf(nextAlert, times.firstOrNull { it > now } ?: Long.MAX_VALUE,
                            repeat.takeIf { it > now } ?: Long.MAX_VALUE)
                        if (repeat > now) next = minOf(next, repeat)
                        active.add(task)
                        val lastSent = prefs.getLong(task, 0L)
                        val skip = suppressPast || (baseline && account == key)
                        if (passed == null) cancel.add(task)
                        if (passed != null && passed > lastSent) {
                            if (!skip && morning > now && morning < due) {
                                next = minOf(next, morning)
                                nextAlert = minOf(nextAlert, morning)
                            } else {
                                if (!skip && morning == now) {
                                    val body = if (item.time == null) "今天截止，具体时间请查看原通知"
                                        else "${formatNoticeTime(due)} 截止，点按查看待办"
                                    send(context, task, "deadline", "作业即将截止", body,
                                        account, row.assignment?.remoteId, false, due - now)
                                }
                                changes.putLong(task, passed)
                            }
                        }
                        next = minOf(next, times.firstOrNull { it > now } ?: due)
                    }
                }
                prefs.all.keys.filter { "/due/" in it && (it !in active || it in cancel) }.forEach { changes.remove(it) }
                snoozes.finish()
                changes.putLong("next", nextAlert).apply()
                manager.activeNotifications.filter { it.tag?.contains("/due/") == true && (it.tag !in active || it.tag in cancel) }
                    .forEach { manager.cancel(it.tag, it.id) }
                if (!fromJob && next == Long.MAX_VALUE) scheduler.cancel(JOB)
                if (next != Long.MAX_VALUE) {
                    scheduler.schedule(JobInfo.Builder(JOB, ComponentName(context, ReminderJob::class.java))
                        .setMinimumLatency((next - now).coerceAtLeast(1000L)).setPersisted(true).build())
                }
            }
        }

    internal fun send(context: Context, tag: String, channel: String, title: String, body: String,
                     account: String, id: String?, silent: Boolean, timeout: Long? = null) {
        if (channel !in setOf("deadline", ONE_SOURCE_ID, CANVAS_SOURCE_ID)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val label = when (channel) {
            "deadline" -> "作业截止"
            ONE_SOURCE_ID -> "教务公告"
            else -> "Canvas 公告"
        }
        manager.createNotificationChannel(NotificationChannel(channel, label, NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent().setClassName(context, context.packageName + ".ReminderTarget").setAction("juji.$tag")
            .putExtra("channel", channel).putExtra("account", account).putExtra("item", id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(title).setContentText(body).setOnlyAlertOnce(silent)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pending)
        if (timeout != null) {
            note.setTimeoutAfter(timeout)
            if (channel == "deadline" && timeout > 600000L) note.addAction(snoozeAction(context, tag, false))
        }
        if (allowed(context)) manager.notify(tag, 1, note.build())
    }
}

class ReminderJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Main).launch {
            try {
                Reminders.refresh(applicationContext, fromJob = true)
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
        val action = intent.action ?: return
        val tag = when (action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> null
            else -> intent.getStringExtra("later")?.takeIf {
                it.length <= 512 && action == "later." + CanvasHtml.sha256(it)
            } ?: return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val event = tag != null && intent.getBooleanExtra("event", false)
                if (tag != null) {
                    Snoozes.defer(context, tag, event)
                    context.getSystemService(NotificationManager::class.java).cancel(tag, if (event) 51 else 1)
                }
                if (event) com.toddvibeslop.tjinformationaggregation.AgendaReceiver.refresh(context)
                else Reminders.refresh(context)
            } finally { pending.finish() }
        }
    }
}