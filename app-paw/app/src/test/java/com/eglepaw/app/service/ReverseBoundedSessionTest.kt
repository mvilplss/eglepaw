package com.eglepaw.app.service

import org.java_websocket.framing.CloseFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReverseBoundedSessionTest {
    @Test
    fun deadlineSpansTheConfiguredBudget() {
        assertEquals(120_000L, ReverseBoundedSessionPolicy.deadlineElapsedMs(1_000L) - 1_000L)
        assertEquals(30_000L, ReverseBoundedSessionPolicy.deadlineElapsedMs(1_000L, 30_000L) - 1_000L)
    }

    @Test
    fun remainingBudgetCountsDownToZero() {
        val deadline = 10_000L
        assertEquals(4_000L, ReverseBoundedSessionPolicy.remainingBudgetMs(deadline, 6_000L))
        assertEquals(0L, ReverseBoundedSessionPolicy.remainingBudgetMs(deadline, 10_000L))
        assertEquals(-1L, ReverseBoundedSessionPolicy.remainingBudgetMs(deadline, 10_001L))
    }

    @Test
    fun boundedReconnectStopsOnceTheBudgetIsSpent() {
        assertNull(ReverseBoundedSessionPolicy.nextBoundedReconnectDelay(5_000L, 0L))
        assertNull(ReverseBoundedSessionPolicy.nextBoundedReconnectDelay(5_000L, -1L))
        // Bounded sessions never fall back to the persistent slow-retry cadence.
        assertNull(ReverseBoundedSessionPolicy.nextBoundedReconnectDelay(null, 10_000L))
    }

    @Test
    fun boundedReconnectCapsTheDelayAtTheRemainingBudget() {
        assertEquals(10_000L, ReverseBoundedSessionPolicy.nextBoundedReconnectDelay(30_000L, 10_000L))
        assertEquals(5_000L, ReverseBoundedSessionPolicy.nextBoundedReconnectDelay(5_000L, 10_000L))
    }

    @Test
    fun cleanServerClosesEndTheSession() {
        assertTrue(ReverseBoundedSessionPolicy.endsAfterServerClose(CloseFrame.NORMAL, remote = true))
        assertTrue(ReverseBoundedSessionPolicy.endsAfterServerClose(CloseFrame.GOING_AWAY, remote = true))
        // Local closes and abnormal codes keep the bounded retry path.
        assertFalse(ReverseBoundedSessionPolicy.endsAfterServerClose(CloseFrame.NORMAL, remote = false))
        assertFalse(ReverseBoundedSessionPolicy.endsAfterServerClose(CloseFrame.ABNORMAL_CLOSE, remote = true))
        assertFalse(ReverseBoundedSessionPolicy.endsAfterServerClose(1011, remote = true))
    }
}
