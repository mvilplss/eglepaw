package com.eglepaw.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.eglepaw.app.config.ConfigManager

class LocalWsNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != EglepawAccessibilityService.ACTION_DISABLE_LOCAL_WS_SERVER) {
            return
        }

        val appContext = context.applicationContext
        val configManager = ConfigManager.getInstance(appContext)
        configManager.setWebSocketEnabledWithNotification(false)
        EglepawAccessibilityService.getInstance()?.hideLocalWebSocketConnectionNotification()
        Log.i(
            EglepawAccessibilityService.TAG,
            "Disabled local WebSocket server from notification action",
        )
    }
}
