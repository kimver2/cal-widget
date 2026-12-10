package com.calwidget.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.calwidget.R
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

object EventReminderScheduler {
    const val CHANNEL_ID = "calwidget_event_reminders"
    private const val CHANNEL_NAME = "일정 알림"
    private const val CHANNEL_DESC = "설정한 시간(10분 전 등)에 일정 알림을 보냅니다."
    private const val PREFS_NAME = "calwidget_reminder_alarms"
    private const val KEY_SCHEDULED_CODES = "scheduled_codes"
    private const val KEY_FIRED_KEYS = "fired_keys"
    private const val MAX_SCHEDULED_ALARMS = 100
    private const val MAX_FIRED_CACHE = 300
    private const val LOOKAHEAD_DAYS = 14L
    private const val LOOKBACK_MS = 60_000L

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
            description = CHANNEL_DESC
            enableVibration(true)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun isAlreadyFired(context: Context, firedKey: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_FIRED_KEYS, emptySet()) ?: emptySet()
        return set.contains(firedKey)
    }

    fun markFired(context: Context, firedKey: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = (prefs.getStringSet(KEY_FIRED_KEYS, emptySet()) ?: emptySet()).toMutableList()
        if (!current.contains(firedKey)) {
            current.add(firedKey)
        }
        val trimmed = if (current.size > MAX_FIRED_CACHE) {
            current.takeLast(MAX_FIRED_CACHE).toSet()
        } else {
            current.toSet()
        }
        prefs.edit().putStringSet(KEY_FIRED_KEYS, trimmed).apply()
    }

    suspend fun rescheduleAll(context: Context) {
        ensureChannel(context)
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. 기존 예약 알람 모두 취소
        val oldCodes = prefs.getStringSet(KEY_SCHEDULED_CODES, emptySet()) ?: emptySet()
        for (codeStr in oldCodes) {
            val code = codeStr.toIntOrNull() ?: continue
            val cancelIntent = Intent(appContext, EventReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                appContext,
                code,
                cancelIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }

        // 2. 활성 캘린더 및 미완료 일정 로드 후 향후 14일 알림 트리거 수집
        val db = CalDatabase.getInstance(appContext)
        val activeCalendarIds = db.calendarDao().getActiveCalendarsSnapshot().map { it.id }.toSet()
        val rawEvents = db.eventDao().getActiveIncompleteEvents()
        val events = if (activeCalendarIds.isEmpty()) {
            rawEvents
        } else {
            rawEvents.filter { it.calendarId in activeCalendarIds }
        }
        val nowMs = System.currentTimeMillis()
        val windowStartMs = nowMs - LOOKBACK_MS
        val windowEndMs = nowMs + LOOKAHEAD_DAYS * 86_400_000L
        val zone = ZoneId.systemDefault()
        val firedSet = prefs.getStringSet(KEY_FIRED_KEYS, emptySet()) ?: emptySet()

        data class PlannedAlarm(
            val triggerAtMs: Long,
            val reqCode: Int,
            val event: EventEntity,
            val occurrenceMs: Long,
            val dateKey: String,
            val reminderMinutes: Int,
            val firedKey: String,
        )

        val planned = mutableListOf<PlannedAlarm>()
        for (ev in events) {
            if (ev.reminderMinutes.isEmpty()) continue
            val occurrences = expandUpcomingOccurrences(ev, windowStartMs, windowEndMs, zone)
            val uniqueMinutes = ev.reminderMinutes.filter { it >= 0 }.distinct()
            for ((occMs, dateKey) in occurrences) {
                for (mins in uniqueMinutes) {
                    val triggerAt = occMs - mins * 60_000L
                    if (triggerAt < windowStartMs || triggerAt > windowEndMs) continue
                    val firedKey = "${ev.id}::${triggerAt}::${mins}"
                    if (firedSet.contains(firedKey)) continue
                    val reqCode = firedKey.hashCode()
                    planned.add(
                        PlannedAlarm(
                            triggerAtMs = triggerAt,
                            reqCode = reqCode,
                            event = ev,
                            occurrenceMs = occMs,
                            dateKey = dateKey,
                            reminderMinutes = mins,
                            firedKey = firedKey,
                        )
                    )
                }
            }
        }

        val sorted = planned.sortedBy { it.triggerAtMs }.take(MAX_SCHEDULED_ALARMS)
        val newCodes = mutableSetOf<String>()
        val useExact = canScheduleExactAlarms(appContext)

        for (item in sorted) {
            val intent = Intent(appContext, EventReminderReceiver::class.java).apply {
                putExtra(EventReminderReceiver.EXTRA_EVENT_ID, item.event.id)
                putExtra(EventReminderReceiver.EXTRA_TITLE, item.event.title)
                putExtra(EventReminderReceiver.EXTRA_LOCATION, item.event.location ?: "")
                putExtra(EventReminderReceiver.EXTRA_REMINDER_MINUTES, item.reminderMinutes)
                putExtra(EventReminderReceiver.EXTRA_OCCURRENCE_MS, item.occurrenceMs)
                putExtra(EventReminderReceiver.EXTRA_IS_ALL_DAY, item.event.isAllDay)
                putExtra(EventReminderReceiver.EXTRA_DATE_KEY, item.dateKey)
                putExtra(EventReminderReceiver.EXTRA_FIRED_KEY, item.firedKey)
                putExtra(EventReminderReceiver.EXTRA_NOTIF_ID, item.reqCode)
            }
            val pi = PendingIntent.getBroadcast(
                appContext,
                item.reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val effectiveTrigger = maxOf(item.triggerAtMs, nowMs + 1500L)
            if (useExact) {
                runCatching {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, effectiveTrigger, pi)
                }.onFailure {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, effectiveTrigger, pi)
                }
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, effectiveTrigger, pi)
            }
            newCodes.add(item.reqCode.toString())
        }

        prefs.edit().putStringSet(KEY_SCHEDULED_CODES, newCodes).apply()
    }

    fun showNotification(
        context: Context,
        notifId: Int,
        title: String,
        body: String,
        dateKey: String?,
        openTab: Int = -1,
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!dateKey.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_SELECTED_DATE, dateKey)
            }
            if (openTab >= 0) {
                putExtra(MainActivity.EXTRA_OPEN_TAB, openTab)
            }
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_calendar)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(notifId, notification)
    }

    fun showTestNotification(context: Context) {
        showNotification(
            context = context,
            notifId = 990_001,
            title = "CalWidget 알림 테스트",
            body = "일정 알림(10분 전 등)이 정상적으로 표시됩니다.",
            dateKey = LocalDate.now().toString(),
        )
    }

    private fun expandUpcomingOccurrences(
        ev: EventEntity,
        windowStartMs: Long,
        windowEndMs: Long,
        zone: ZoneId,
    ): List<Pair<Long, String>> {
        val baseInstant = runCatching { Instant.parse(ev.startAt) }.getOrNull() ?: return emptyList()
        val rrule = ev.rrule?.trim().orEmpty()
        val exdateKeys = ev.exdates.map { it.take(10) }.toSet()

        if (rrule.isEmpty()) {
            val (anchorMs, dateKey) = resolveAnchor(ev, baseInstant, zone)
            if (exdateKeys.contains(dateKey)) return emptyList()
            return listOf(anchorMs to dateKey)
        }

        val parts = rrule.split(';').mapNotNull {
            val kv = it.split('=')
            if (kv.size == 2) kv[0].uppercase() to kv[1].uppercase() else null
        }.toMap()
        val freq = parts["FREQ"] ?: return emptyList()
        val interval = (parts["INTERVAL"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
        val countLimit = parts["COUNT"]?.toIntOrNull()
        val untilInstant = parts["UNTIL"]?.let { parseRRuleUntil(it) }

        val maxSearchEndMs = windowEndMs + 48L * 3_600_000L
        val results = mutableListOf<Pair<Long, String>>()
        val baseZdt = if (ev.isAllDay) {
            val localDate = runCatching { LocalDate.parse(ev.startAt.take(10)) }
                .getOrElse { baseInstant.atZone(zone).toLocalDate() }
            ZonedDateTime.of(localDate, LocalTime.of(9, 0), zone)
        } else {
            baseInstant.atZone(zone)
        }

        var step = 0
        var produced = 0
        while (step < 1500) {
            val currentZdt = when (freq) {
                "DAILY" -> baseZdt.plusDays(step.toLong() * interval)
                "WEEKLY" -> baseZdt.plusWeeks(step.toLong() * interval)
                "MONTHLY" -> baseZdt.plusMonths(step.toLong() * interval)
                "YEARLY" -> baseZdt.plusYears(step.toLong() * interval)
                else -> break
            }
            val currentInstant = currentZdt.toInstant()
            val currentMs = currentInstant.toEpochMilli()
            if (untilInstant != null && currentInstant.isAfter(untilInstant)) break
            if (currentMs > maxSearchEndMs) break

            produced += 1
            if (countLimit != null && produced > countLimit) break

            val dateKey = currentZdt.toLocalDate().toString()
            if (currentMs >= windowStartMs - 86_400_000L && !exdateKeys.contains(dateKey)) {
                results.add(currentMs to dateKey)
            }
            step += 1
        }
        return results
    }

    private fun resolveAnchor(ev: EventEntity, startInstant: Instant, zone: ZoneId): Pair<Long, String> {
        return if (ev.isAllDay) {
            val date = runCatching { LocalDate.parse(ev.startAt.take(10)) }
                .getOrElse { startInstant.atZone(zone).toLocalDate() }
            val anchorMs = ZonedDateTime.of(date, LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
            anchorMs to date.toString()
        } else {
            val zdt = startInstant.atZone(zone)
            startInstant.toEpochMilli() to zdt.toLocalDate().toString()
        }
    }

    private fun parseRRuleUntil(raw: String): Instant? {
        val clean = raw.trim()
        return runCatching { Instant.parse(clean) }.getOrNull()
            ?: runCatching {
                val y = clean.substring(0, 4).toInt()
                val m = clean.substring(4, 6).toInt()
                val d = clean.substring(6, 8).toInt()
                ZonedDateTime.of(LocalDate.of(y, m, d), LocalTime.of(23, 59, 59), ZoneId.of("UTC")).toInstant()
            }.getOrNull()
    }
}
