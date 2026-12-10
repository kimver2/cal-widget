package com.calwidget.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class EventReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "일정 알림" }
        val location = intent.getStringExtra(EXTRA_LOCATION).orEmpty()
        val reminderMinutes = intent.getIntExtra(EXTRA_REMINDER_MINUTES, 0)
        val occurrenceMs = intent.getLongExtra(EXTRA_OCCURRENCE_MS, 0L)
        val isAllDay = intent.getBooleanExtra(EXTRA_IS_ALL_DAY, false)
        val dateKey = intent.getStringExtra(EXTRA_DATE_KEY)
        val firedKey = intent.getStringExtra(EXTRA_FIRED_KEY).orEmpty()
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, (System.currentTimeMillis() % Int.MAX_VALUE).toInt())
        val openTab = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        val bodyOverride = intent.getStringExtra(EXTRA_BODY_OVERRIDE)

        if (firedKey.isNotEmpty() && EventReminderScheduler.isAlreadyFired(context, firedKey)) {
            return
        }
        if (firedKey.isNotEmpty()) {
            EventReminderScheduler.markFired(context, firedKey)
        }

        val timeText = if (isAllDay) {
            "종일 일정"
        } else {
            runCatching {
                Instant.ofEpochMilli(occurrenceMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalTime()
                    .format(DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN))
            }.getOrDefault("")
        }
        val leadText = when {
            reminderMinutes <= 0 -> "지금 시작"
            reminderMinutes >= 1440 && reminderMinutes % 1440 == 0 -> "${reminderMinutes / 1440}일 전"
            reminderMinutes >= 60 && reminderMinutes % 60 == 0 -> "${reminderMinutes / 60}시간 전"
            else -> "${reminderMinutes}분 전"
        }
        val body = bodyOverride?.takeIf { it.isNotBlank() } ?: buildString {
            if (timeText.isNotEmpty()) {
                append("$timeText ($leadText)")
            } else {
                append(leadText)
            }
            if (location.isNotBlank()) {
                append(" · $location")
            }
        }

        EventReminderScheduler.showNotification(
            context = context,
            notifId = notifId,
            title = title,
            body = body,
            dateKey = dateKey,
            openTab = openTab,
        )
    }

    companion object {
        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_REMINDER_MINUTES = "reminder_minutes"
        const val EXTRA_OCCURRENCE_MS = "occurrence_ms"
        const val EXTRA_IS_ALL_DAY = "is_all_day"
        const val EXTRA_DATE_KEY = "date_key"
        const val EXTRA_FIRED_KEY = "fired_key"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_BODY_OVERRIDE = "body_override"
    }
}
