package com.eglepaw.app.input

import org.junit.Assert.assertEquals
import org.junit.Test

class EglepawKeyboardIMETest {
    @Test
    fun restartingInput_advancesGeneration() {
        val ime = EglepawKeyboardIME()
        val before = generationOf(ime)

        invokeStartInput(ime, restarting = true)

        assertEquals(before + 1, generationOf(ime))
    }

    private fun invokeStartInput(ime: EglepawKeyboardIME, restarting: Boolean) {
        try {
            ime.onStartInput(null, restarting)
        } catch (error: RuntimeException) {
            if (!error.message.orEmpty().contains("not mocked")) {
                throw error
            }
        }
    }

    private fun generationOf(ime: EglepawKeyboardIME): Long {
        val field = EglepawKeyboardIME::class.java.getDeclaredField("inputGeneration")
        field.isAccessible = true
        return field.getLong(ime)
    }
}
