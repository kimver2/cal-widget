package com.calwidget.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.calwidget.data.BabyCareAnalytics
import com.calwidget.data.local.CalDatabase

data class BabyReminderSettings(
    val feedEnabled: Boolean = true,
    val feedIntervalMins: Int = 240,
    val napEnabled: Boolean = true,
    val wakeWindowMins: Int? = null,
)

object BabyReminderScheduler {
    private const val PREFS_NAME = "calwidget_baby_reminders"
    private const val KEY_FEED_ENABLED = "feed_enabled"
    private const val KEY_FEED_INTERVAL_MINS = "feed_interval_mins"
    private const val KEY_NAP_ENABLED = "nap_enabled"
    private const val KEY_WAKE_WINDOW_MINS = "wake_window_mins"

    private const val REQ_CODE_FEED = 700001
    private const val REQ_CODE_NAP = 700002

    fun getSettings(context: Context): BabyReminderSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wakeRaw = prefs.getInt(KEY_WAKE_WINDOW_MINS, -1)
        return BabyReminderSettings(
            feedEnabled = prefs.getBoolean(KEY_FEED_ENABLED, true),
            feedIntervalMins = prefs.getInt(KEY_FEED_INTERVAL_MINS, 240),
            napEnabled = prefs.getBoolean(KEY_NAP_ENABLED, true),
            wakeWindowMins = if (wakeRaw > 0) wakeRaw else null,
        )
    }

    fun saveSettings(context: Context, settings: BabyReminderSettings) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_FEED_ENABLED, settings.feedEnabled)
            .putInt(KEY_FEED_INTERVAL_MINS, settings.feedIntervalMins)
            .putBoolean(KEY_NAP_ENABLED, settings.napEnabled)
            .putInt(KEY_WAKE_WINDOW_MINS, settings.wakeWindowMins ?: -1)
            .apply()
    }

    private fun cancelAlarm(context: Context, reqCode: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, EventReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun scheduleAlarm(
        context: Context,
        reqCode: Int,
        triggerAtMs: Long,
        title: String,
        body: String,
        firedKey: String,
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, EventReminderReceiver::class.java).apply {
            putExtra(EventReminderReceiver.EXTRA_TITLE, title)
            putExtra(EventReminderReceiver.EXTRA_BODY_OVERRIDE, body)
            putExtra(EventReminderReceiver.EXTRA_FIRED_KEY, firedKey)
            putExtra(EventReminderReceiver.EXTRA_NOTIF_ID, reqCode)
            putExtra(EventReminderReceiver.EXTRA_OPEN_TAB, 1)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (EventReminderScheduler.canScheduleExactAlarms(context)) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    suspend fun reschedule(context: Context) {
        val appContext = context.applicationContext
        cancelAlarm(appContext, REQ_CODE_FEED)
        cancelAlarm(appContext, REQ_CODE_NAP)

        val settings = getSettings(appContext)
        if (!settings.feedEnabled && !settings.napEnabled) return

        val db = CalDatabase.getInstance(appContext)
        val profile = runCatching { db.babyProfileDao().getActiveProfilesSnapshot().firstOrNull() }.getOrNull()
        val logs = runCatching { db.babyLogDao().getActiveLogsSnapshot(limit = 60) }.getOrDefault(emptyList())
        val babyName = profile?.name?.takeIf { it.isNotBlank() } ?: "우리 아기"

        val nowMs = System.currentTimeMillis()
        val pred = BabyCareAnalytics.computePredictions(
            logs = logs,
            birthDateStr = profile?.birthDate,
            nowMs = nowMs,
            customFeedIntervalMins = settings.feedIntervalMins,
            customWakeWindowMins = settings.wakeWindowMins,
        )

        val feedTarget = pred.nextFeedAtMs
        if (settings.feedEnabled && feedTarget != null && feedTarget > nowMs) {
            val hrs = (pred.feedIntervalMins / 60.0)
            val hrsLabel = if (hrs % 1.0 == 0.0) "${hrs.toInt()}시간" else "${hrs}시간"
            scheduleAlarm(
                context = appContext,
                reqCode = REQ_CODE_FEED,
                triggerAtMs = feedTarget,
                title = "🍼 $babyName 수유 시간",
                body = "설정한 수유 간격($hrsLabel)이 되었습니다.",
                firedKey = "baby_feed::$feedTarget",
            )
        }

        val napTarget = pred.nextNapAtMs
        if (settings.napEnabled && !pred.isSleeping && napTarget != null && napTarget > nowMs) {
            scheduleAlarm(
                context = appContext,
                reqCode = REQ_CODE_NAP,
                triggerAtMs = napTarget,
                title = "😴 $babyName 낮잠 예상 시간",
                body = "깨어있는 시간(Wake Window)이 지나 잠투정이 올 수 있어요.",
                firedKey = "baby_nap::$napTarget",
            )
        }
    }
}
