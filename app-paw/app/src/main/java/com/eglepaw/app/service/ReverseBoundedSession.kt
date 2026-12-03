package com.eglepaw.app.service

import org.java_websocket.framing.CloseFrame

/**
 * Lifecycle policy for an opt-in bounded reverse-connection session (droidrun issue
 * #168). Unlike the default persistent policy (START_STICKY, never-give-up retries),
 * a bounded session:
 *  - is not restarted after the process is killed (START_NOT_STICKY),
 *  - stops after a clean server-side close,
 *  - caps reconnect attempts within a single overall budget.
 *
 * Pure logic only, so it stays unit-testable on the JVM.
 */
internal object ReverseBoundedSessionPolicy {
    /** Total wall-clock budget for reconnect attempts of one bounded session. */
    const val SESSION_BUDGET_MS = 2 * 60 * 1000L

    fun deadlineElapsedMs(nowMs: Long, budgetMs: Long = SESSION_BUDGET_MS): Long = nowMs + budgetMs

    fun remainingBudgetMs(deadlineElapsedMs: Long, nowMs: Long): Long = deadlineElapsedMs - nowMs

    /**
     * The delay for the next bounded reconnect attempt, or null when the session must
     * stop instead. Bounded sessions never fall back to the persistent mode's
     * slow-retry cadence; the delay is capped so no attempt is scheduled past the
     * deadline.
     */
    fun nextBoundedReconnectDelay(
        rawDelayMs: Long?,
        remainingBudgetMs: Long,
    ): Long? {
        if (remainingBudgetMs <= 0L) return null
        if (rawDelayMs == null) return null
        return minOf(rawDelayMs, remainingBudgetMs)
    }

    /**
     * A clean server-side close ends the session without reconnecting. Anything else
     * (abnormal close, client-side close, error) keeps the bounded retry path.
     */
    fun endsAfterServerClose(closeCode: Int, remote: Boolean): Boolean =
        remote && (closeCode == CloseFrame.NORMAL || closeCode == CloseFrame.GOING_AWAY)
}
