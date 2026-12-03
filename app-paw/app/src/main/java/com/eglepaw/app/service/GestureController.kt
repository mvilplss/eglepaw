package com.eglepaw.app.service

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log

/**
 * Controller for executing gestures and global actions via AccessibilityService.
 * eliminating the need for ADB 'input' commands.
 */
object GestureController {
    private const val TAG = "GestureController"
    private const val TAP_DURATION_MS = 50L
    private const val MIN_TAP_DURATION_MS = 30L
    private const val MAX_TAP_DURATION_MS = 300L
    private const val DEFAULT_SWIPE_DURATION_MS = 300
    private const val MIN_SWIPE_DURATION_MS = 10
    private const val MAX_SWIPE_DURATION_MS = 5000

    /**
     * Perform a tap at specific coordinates.
     */
    fun tap(x: Int, y: Int): Boolean {
        val service = EglepawAccessibilityService.getInstance() ?: return false

        return try {
            val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
            val stroke = GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            val result = service.dispatchGesture(gesture, null, null)
            Log.d(TAG, "Tap at ($x, $y) dispatched: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Tap error", e)
            false
        }
    }

    /**
     * Perform a swipe from (startX, startY) to (endX, endY).
     */
    fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Int = DEFAULT_SWIPE_DURATION_MS,
    ): Boolean {
        val service = EglepawAccessibilityService.getInstance() ?: return false

        return try {
            val path = Path().apply {
                moveTo(startX.toFloat(), startY.toFloat())
                lineTo(endX.toFloat(), endY.toFloat())
            }
            // Clamp duration to reasonable limits for a swipe
            val dur = durationMs.coerceIn(MIN_SWIPE_DURATION_MS, MAX_SWIPE_DURATION_MS)

            val stroke = GestureDescription.StrokeDescription(path, 0, dur.toLong())
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            val result = service.dispatchGesture(gesture, null, null)
            Log.d(TAG, "Swipe ($startX,$startY)->($endX,$endY) dispatched: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Swipe error", e)
            false
        }
    }

    /**
     * 拟人点击: 可变触压时长 + 按压期间拇指微滑(替代恒定 50ms 的机器指纹)。
     */
    fun tapStroke(x: Int, y: Int, durationMs: Long, slideDx: Int, slideDy: Int): Boolean {
        val service = EglepawAccessibilityService.getInstance() ?: return false

        return try {
            val path = Path().apply {
                moveTo(x.toFloat(), y.toFloat())
                lineTo((x + slideDx).toFloat(), (y + slideDy).toFloat())
            }
            val dur = durationMs.coerceIn(MIN_TAP_DURATION_MS, MAX_TAP_DURATION_MS)
            val stroke = GestureDescription.StrokeDescription(path, 0, dur)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            val result = service.dispatchGesture(gesture, null, null)
            Log.d(TAG, "Human tap at ($x,$y) dur=${dur}ms dispatched: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Human tap error", e)
            false
        }
    }

    /**
     * 拟人滑动: 弧线路径点分段执行, 每段独立时长(续接 stroke 实现先加速后减速)。
     * [segmentMs][i] 为 points[i] → points[i+1] 的时长, 两者长度需匹配(段数 = 点数-1)。
     */
    fun swipeWaypoints(points: List<Pair<Int, Int>>, segmentMs: List<Long>): Boolean {
        val service = EglepawAccessibilityService.getInstance() ?: return false
        if (points.size < 2 || segmentMs.size != points.size - 1) return false

        return try {
            val builder = GestureDescription.Builder()
            var stroke: GestureDescription.StrokeDescription? = null
            for (i in 1 until points.size) {
                val path = Path().apply {
                    moveTo(points[i - 1].first.toFloat(), points[i - 1].second.toFloat())
                    lineTo(points[i].first.toFloat(), points[i].second.toFloat())
                }
                val dur = segmentMs[i - 1].coerceIn(MIN_SWIPE_DURATION_MS.toLong(), MAX_SWIPE_DURATION_MS.toLong())
                val willContinue = i < points.size - 1
                val current = if (stroke == null) {
                    GestureDescription.StrokeDescription(path, 0, dur, willContinue)
                } else {
                    stroke.continueStroke(path, 0, dur, willContinue)
                }
                builder.addStroke(current)
                stroke = current
            }

            val result = service.dispatchGesture(builder.build(), null, null)
            Log.d(TAG, "Human swipe ${points.size}pts dispatched: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Human swipe error", e)
            false
        }
    }

    /**
     * Perform a global action (Home, Back, Recents, etc.)
     *
     * @param action The global action constant (e.g. AccessibilityService.GLOBAL_ACTION_HOME)
     */
    fun performGlobalAction(action: Int): Boolean {
        val service = EglepawAccessibilityService.getInstance() ?: return false

        return try {
            val result = service.performGlobalAction(action)
            Log.d(TAG, "Global Action $action performed: $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "Global action error", e)
            false
        }
    }
}
