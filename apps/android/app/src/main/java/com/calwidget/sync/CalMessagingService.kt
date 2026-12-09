package com.calwidget.sync

import android.os.Build
import com.calwidget.data.remote.SupabaseSyncRepository
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class CalMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        CoroutineScope(Dispatchers.IO).launch {
            SupabaseSyncRepository(applicationContext)
                .registerFcmToken(token, Build.MODEL)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["type"] == "CAL_SYNC") {
            SyncWorker.enqueueImmediate(applicationContext)
        }
    }
}
