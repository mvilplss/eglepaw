package com.eglepaw.app.ui.settings

/** The endpoint is baked in at build time; only the API key can change at runtime. */
internal object ReverseConnectionSettingsPolicy {
    fun shouldReconnectAfterTokenPersistence(
        enabled: Boolean,
        currentToken: String,
        candidateToken: String,
    ): Boolean = enabled && candidateToken != currentToken
}
