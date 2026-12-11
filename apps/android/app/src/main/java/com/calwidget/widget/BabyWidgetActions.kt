package com.calwidget.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.sync.SyncWorker

val FeedMlParamKey = ActionParameters.Key<Int>("feed_ml")
val DiaperKindParamKey = ActionParameters.Key<String>("diaper_kind")

private suspend fun refreshBabyWidgetNow(appContext: Context, glanceId: GlanceId) {
    updateAppWidgetState(appContext, PreferencesGlanceStateDefinition, glanceId) { prefs ->
        prefs.toMutablePreferences().apply {
            this[BABY_WIDGET_REV_KEY] = System.currentTimeMillis()
        }
    }
    BabyCareGlanceWidget().update(appContext, glanceId)
    BabyCareGlanceWidget().updateAll(appContext)
}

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
        val saved = repo.addBabyLog(
            category = "feed",
            babyId = profile?.id,
            amountMl = ml,
            syncRemote = false,
        )
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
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
        val saved = if (activeSleep != null) {
            repo.endActiveSleep(activeSleep, syncRemote = false)
        } else {
            repo.addBabyLog(
                category = "sleep",
                babyId = profile?.id,
                syncRemote = false,
            )
        }
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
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
        val saved = repo.addBabyLog(
            category = "diaper",
            babyId = profile?.id,
            diaperKind = kind,
            syncRemote = false,
        )
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class QuickBathWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val profile = CalDatabase.getInstance(appContext).babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        val saved = repo.addBabyLog(
            category = "bath",
            babyId = profile?.id,
            syncRemote = false,
        )
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class QuickFoodWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val profile = CalDatabase.getInstance(appContext).babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        val saved = repo.addBabyLog(
            category = "food",
            babyId = profile?.id,
            foodText = "이유식",
            syncRemote = false,
        )
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class QuickMedicineWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val repo = SupabaseSyncRepository(appContext)
        repo.ensureDefaultBabyProfile()
        val profile = CalDatabase.getInstance(appContext).babyProfileDao().getActiveProfilesSnapshot().firstOrNull()
        val saved = repo.addBabyLog(
            category = "medicine",
            babyId = profile?.id,
            memo = "해열제",
            syncRemote = false,
        )
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(saved)
        SyncWorker.enqueueImmediate(appContext)
        CalGlanceWidget().updateAll(appContext)
    }
}

class UndoLatestBabyLogWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appContext = context.applicationContext
        val db = CalDatabase.getInstance(appContext)
        val latest = db.babyLogDao().getActiveLogsSnapshot(limit = 1).firstOrNull() ?: return
        val repo = SupabaseSyncRepository(appContext)
        val deleted = repo.softDeleteBabyLog(latest, syncRemote = false)
        refreshBabyWidgetNow(appContext, glanceId)
        repo.pushBabyLogRemote(deleted)
        SyncWorker.enqueueImmediate(appContext)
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
        refreshBabyWidgetNow(appContext, glanceId)
        SyncWorker.enqueueImmediate(appContext)
    }
}
