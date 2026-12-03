package com.eglepaw.app.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverseConnectionSettingsPolicyTest {
    @Test
    fun unchangedPersistenceDoesNotReconnect() {
        assertFalse(
            ReverseConnectionSettingsPolicy.shouldReconnectAfterTokenPersistence(
                enabled = true,
                currentToken = "token",
                candidateToken = "token",
            ),
        )
    }

    @Test
    fun changedCredentialsReconnectOnlyWhileEnabled() {
        assertTrue(
            ReverseConnectionSettingsPolicy.shouldReconnectAfterTokenPersistence(
                enabled = true,
                currentToken = "old-token",
                candidateToken = "new-token",
            ),
        )
        assertFalse(
            ReverseConnectionSettingsPolicy.shouldReconnectAfterTokenPersistence(
                enabled = false,
                currentToken = "old-token",
                candidateToken = "new-token",
            ),
        )
    }
}
