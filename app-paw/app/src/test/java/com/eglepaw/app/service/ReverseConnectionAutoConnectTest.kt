package com.eglepaw.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverseConnectionAutoConnectTest {
    @Test
    fun autoStartsWhenEnabledWithCredentialsAndNothingBlocksIt() {
        assertTrue(autoConnect())
    }

    @Test
    fun doesNotAutoStartWhenAnyConditionFails() {
        assertFalse(autoConnect(autoConnectEnabled = false))
        assertFalse(autoConnect(credentials = false))
        assertFalse(autoConnect(running = true))
        assertFalse(autoConnect(http402Blocked = true))
    }

    private fun autoConnect(
        autoConnectEnabled: Boolean = true,
        credentials: Boolean = true,
        running: Boolean = false,
        http402Blocked: Boolean = false,
    ): Boolean = shouldAutoStartPersistentReverseConnection(
        autoConnectEnabled = autoConnectEnabled,
        hasCloudCredentials = credentials,
        serviceRunning = running,
        http402Blocked = http402Blocked,
    )
}
