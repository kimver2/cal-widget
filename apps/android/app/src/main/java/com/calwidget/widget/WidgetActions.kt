package com.calwidget.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.sync.SyncWorker

val EventIdParamKey = ActionParameters.Key<String>("event_id")

class ToggleEventCompleteAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val eventId = parameters[EventIdParamKey] ?: return
        val repo = SupabaseSyncRepository(context.applicationContext)
        repo.toggleEventCompleted(eventId)
        SyncWorker.enqueueImmediate(context.applicationContext)
        CalGlanceWidget().updateAll(context.applicationContext)
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        SyncWorker.enqueueImmediate(context.applicationContext)
        CalGlanceWidget().updateAll(context.applicationContext)
    }
}
