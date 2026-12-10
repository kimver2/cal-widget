package com.calwidget.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.sync.SyncWorker

val FeedMlParamKey = ActionParameters.Key<Int>("feed_ml")
val DiaperKindParamKey = ActionParameters.Key<String>("diaper_kind")

class QuickFeedWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val ml = parameters[FeedMlParamKey] ?: 120
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val profile = CalDatabase.getInstance(appContext).babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        repo.addBabyLog(
            category = "feed",
            babyId = profile?.id,
            amountMl = ml,
        )
        SyncWorker.enqueueImmediate(appContext)
        BabyCareGlanceWidget().updateAll(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class ToggleSleepWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val db = CalDatabase.getInstance(appContext)
        val profile = db.babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        val activeSleep = db.babyLogDao().getActiveLogsSnapshot(limit = 40)
            .firstOrNull { it.deletedAt == null && it.category == "sleep" && it.endedAt == null }
        if (activeSleep != null) {
            repo.endActiveSleep(activeSleep)
        } else {
            repo.addBabyLog(
                category = "sleep",
                babyId = profile?.id,
            )
        }
        SyncWorker.enqueueImmediate(appContext)
        BabyCareGlanceWidget().updateAll(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class QuickDiaperWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val kind = parameters[DiaperKindParamKey] ?: "pee"
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val profile = CalDatabase.getInstance(appContext).babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        repo.addBabyLog(
            category = "diaper",
            babyId = profile?.id,
            diaperKind = kind,
        )
        SyncWorker.enqueueImmediate(appContext)
        BabyCareGlanceWidget().updateAll(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class RefreshBabyWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        SyncWorker.enqueueImmediate(appContext)
        BabyCareGlanceWidget().updateAll(appContext)
    }
}
