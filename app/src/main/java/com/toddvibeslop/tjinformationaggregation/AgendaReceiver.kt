package com.toddvibeslop.tjinformationaggregation

import com.toddvibeslop.tjinformationaggregation.notices.Snoozes
import com.toddvibeslop.tjinformationaggregation.notices.snoozeAction
import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.os.Build
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.school.data.RoomSchoolRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime

internal data class AgendaItem(val entry: ScheduleEntry, val date: LocalDate, val start: Long, val end: Long)

internal fun ScheduleDisplay.timeline(): List<AgendaItem> = entries.flatMap { entry ->
    entry.weeks.map { week ->
        val date = firstMonday.plusWeeks(week - 1L).plusDays(entry.day - 1L)
        fun clock(value: String) = date.atTime(LocalTime.parse(value)).atZone(campusZone).toInstant().toEpochMilli()
        AgendaItem(entry, date, clock(entry.time.substringBefore(" – ")), clock(entry.time.substringAfter(" – ")))
    }
}.sortedBy { it.start }

internal fun AgendaItem.alertTime(minutes: Int) = start - minutes * 60_000L
internal fun AgendaItem.alertKey(account: String) = "class/$account/$start/${entry.id}"

internal fun scheduleIntent(context: Context) = PendingIntent.getActivity(context, 51,
    Intent(context, MainActivity::class.java).setAction("juji.schedule")
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal fun coursePrefs(context: Context) = context.getSharedPreferences("lesson_alerts", Context.MODE_PRIVATE)

internal fun AlarmManager.precise() = Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()

class AgendaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, TICK -> Unit
            else -> if (Build.VERSION.SDK_INT < 31 ||
                intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) return
        }
        val pending = goAsync()
        scope.launch {
            try { refresh(context) } finally { pending.finish() }
        }
    }

    companion object {
        private const val TICK = "com.toddvibeslop.tjinformationaggregation.AGENDA_TICK"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lock = Mutex()

        private val updates = kotlinx.coroutines.channels.Channel<Context>(kotlinx.coroutines.channels.Channel.CONFLATED)
        init {
            scope.launch {
                for (app in updates) {
                    delay(250)
                    updates.tryReceive()
                    refresh(app)
                }
            }
        }
        fun enqueue(context: Context) {
            updates.trySend(context.applicationContext)
        }

        suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
            lock.withLock {
                try { rebuild(context.applicationContext) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { android.util.Log.w("Agenda", "Unable to refresh local agenda") }
            }
        }

        private suspend fun rebuild(context: Context) {
            val alarm = context.getSystemService(AlarmManager::class.java)
            val pending = PendingIntent.getBroadcast(context, 51, Intent(context, AgendaReceiver::class.java).setAction(TICK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val widgetTick = PendingIntent.getBroadcast(context, 52, Intent(context, AgendaReceiver::class.java).setAction(TICK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val prefs = coursePrefs(context)
            val enabled = prefs.getBoolean("enabled", false) && Reminders.allowed(context)
            val widgets = widgetIds(context, AppWidgetManager.getInstance(context))
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!enabled) {
                manager.cancelAllClasses()
                prefs.edit().remove("next").apply()
                Snoozes(context, true, System.currentTimeMillis()).finish()
            }
            if (!enabled && widgets.isEmpty()) {
                alarm.cancel(pending)
                alarm.cancel(widgetTick)
                return
            }
            val school = RoomSchoolRepository(context)
            val owner = school.accountKey.value
            val today = LocalDate.now(campusZone)
            val term = school.activeTerm.value
            val inbox = readInbox(context)
            val now = System.currentTimeMillis()
            var next = Long.MAX_VALUE
            if (enabled) {
                val lead = prefs.getInt("lead", 15)
                val active = mutableSetOf<String>()
                val snoozes = Snoozes(context, true, now)
                val delivered = mutableSetOf<String>()
                val sent = prefs.getStringSet("sent", emptySet()).orEmpty()
                val channel = "lessons"
                manager.createNotificationChannel(NotificationChannel(channel, "会议与讲座提醒", NotificationManager.IMPORTANCE_HIGH))
                for (row in inbox.tasks) {
                    val task = row.task
                    val change = task.schedule() ?: continue
                    val start = task.epoch ?: continue
                    if (start <= now) continue
                    val tag = "class/$owner/$start/${change.id}"
                    val times = (task.leads ?: listOf(lead)).map { start - it * 60000L }
                    if (times.isEmpty()) continue
                    val repeat = snoozes.due(tag, start)
                    val targets = times + repeat
                    next = minOf(next, targets.filter { it > now }.minOrNull() ?: Long.MAX_VALUE)
                    val target = times.filter { it <= now }.maxOrNull() ?: continue
                    val token = "$tag/$target"
                    delivered.add(token)
                    if (active.add(tag) && (token !in sent && tag !in sent || repeat <= now)) {
                        val note = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_reminder)
                            .setContentTitle("${task.kind}即将开始").setContentText("${formatNoticeTime(start)} 开始，点按查看日程")
                            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(scheduleIntent(context))
                            .apply { if (start - now > 600000L) addAction(snoozeAction(context, tag, true)) }
                            .setAutoCancel(true).setTimeoutAfter(start-now).build()
                        manager.notify(tag, 51, note)
                    }
                }
                manager.cancelAllClasses(active)
                snoozes.finish()
                prefs.edit().putStringSet("sent", delivered).putLong("next", next).apply()
            }
            if (next == Long.MAX_VALUE) alarm.cancel(pending)
            else {
                val scheduled = alarm.precise() && runCatching {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
                }.isSuccess
                if (!scheduled) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
            // Widget boundaries don't need to wake a sleeping device. Keep the user alert independent.
            if (widgets.isEmpty()) alarm.cancel(widgetTick)
            else {
                val exams = school.currentExams()?.takeIf { it.term == term }
                val base = school.currentTimetable()?.takeIf { it.term == term }?.let { realScheduleDisplay(it, today, exams) }
                    ?: calendarScheduleDisplay(today, exams, term)
                val store = planStore(context, term.accountKey, term.id)
                val items = base.colored(store).adjusted(store.changes() + inbox.appointments).widgetTimeline()
                var tick = today.plusDays(1).atStartOfDay(campusZone).toInstant().toEpochMilli()
                items.forEach {
                    if (it.start > now) tick = minOf(tick, it.start)
                    if (it.end > now) tick = minOf(tick, it.end)
                }
                if (widgets.values.any { it == R.layout.widget_overview || it == R.layout.widget_tasks }) inbox.tasks.forEach { row ->
                    val due = row.task.epoch?.takeIf { it > now } ?: return@forEach
                    tick = minOf(tick, due)
                    if (due - now > 86400000L) tick = minOf(tick, due - 86400000L)
                }
                alarm.set(AlarmManager.RTC, tick, widgetTick)
                renderWidgets(context, widgets, items, now, today, inbox)
            }
        }

        private fun NotificationManager.cancelAllClasses(keep: Set<String> = emptySet()) {
            activeNotifications.filter { it.id == 51 && it.tag?.startsWith("class/") == true && it.tag !in keep }
                .forEach { cancel(it.tag, it.id) }
        }
    }
}
