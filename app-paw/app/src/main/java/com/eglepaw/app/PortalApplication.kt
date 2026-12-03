package com.eglepaw.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.eglepaw.app.config.ConfigManager
import com.eglepaw.app.keepalive.KeepAliveController
import com.eglepaw.app.service.ReverseConnectionService
import com.eglepaw.app.service.http402BlockedPresentationState
import com.eglepaw.app.service.shouldAutoStartPersistentReverseConnection
import com.eglepaw.app.sms.SmsBridgeReporter
import com.eglepaw.app.sms.SmsStore
import com.eglepaw.app.state.AppForegroundTransitionTracker
import com.eglepaw.app.state.AppVisibilityTracker
import com.eglepaw.app.state.ConnectionStateManager

class PortalApplication : Application() {
    private val foregroundTransitionTracker =
        AppForegroundTransitionTracker(
            onForeground = ::onAppForegrounded,
            onBackground = ::onAppBackgrounded,
        )

    @Volatile
    private var pendingReverseAutoConnect = false

    override fun onCreate() {
        super.onCreate()
        val configManager = ConfigManager.getInstance(this)
        configManager.onSmsReset = { SmsStore.getInstance(this).resetKeepingRecentAsync() }
        SmsBridgeReporter.install(this)
        val http402Snapshot = configManager.reverseJoinHttp402Snapshot()
        http402BlockedPresentationState(
            blocked = http402Snapshot.blocked,
            explicitlyDisconnected = http402Snapshot.explicitlyDisconnected,
        )?.let(ConnectionStateManager::setState)
        maybeAutoStartPersistentReverseConnection(configManager)
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityStarted(activity: Activity) {
                    foregroundTransitionTracker.onActivityStarted()
                }

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) {
                    foregroundTransitionTracker.onActivityStopped()
                }

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    private fun onAppForegrounded() {
        AppVisibilityTracker.setForeground(true)
        if (pendingReverseAutoConnect) {
            maybeAutoStartPersistentReverseConnection(ConfigManager.getInstance(this))
        }
        KeepAliveController.retryStartupIfEnabledAndInactive(this)?.let { reason ->
            Log.w(
                TAG,
                "Deferred keep-awake startup still blocked after app entered foreground: $reason",
            )
        }
    }

    private fun maybeAutoStartPersistentReverseConnection(configManager: ConfigManager) {
        if (
            !shouldAutoStartPersistentReverseConnection(
                autoConnectEnabled = configManager.reverseAutoConnectEnabled,
                hasCloudCredentials = configManager.hasCloudCredentials,
                serviceRunning = ReverseConnectionService.getInstance() != null,
                http402Blocked = configManager.reverseJoinHttp402Snapshot().blocked,
            )
        ) {
            return
        }
        try {
            // A plain start keeps a stored HTTP 402 block; ACTION_RECONNECT would clear it.
            startForegroundService(Intent(this, ReverseConnectionService::class.java))
            pendingReverseAutoConnect = false
            Log.i(TAG, "Auto-started persistent reverse connection")
        } catch (e: Exception) {
            // Background foreground-service starts are restricted until SYSTEM_ALERT_WINDOW
            // is granted; retry when the app is next foregrounded.
            pendingReverseAutoConnect = true
            Log.w(TAG, "Deferred reverse auto-connect until the app is foregrounded", e)
        }
    }

    private fun onAppBackgrounded() {
        AppVisibilityTracker.setForeground(false)
    }

    companion object {
        private const val TAG = "PortalApplication"
    }
}
