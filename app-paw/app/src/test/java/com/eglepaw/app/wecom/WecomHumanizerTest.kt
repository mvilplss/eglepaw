package com.eglepaw.app.wecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** JVM tests for the humanizer v2 pure functions — no device or android framework. */
class WecomHumanizerTest {

    // ---------- logNormal ----------

    @Test
    fun `logNormal stays within bounds across many samples`() {
        val r = Random(42)
        repeat(500) {
            val v = WecomHumanizer.logNormal(r, medianMs = 100.0, sigma = 0.6, minMs = 50, maxMs = 400)
            assertTrue(v in 50..400)
        }
    }

    // ---------- tapPlan ----------

    @Test
    fun `tapPlan offsets, duration and slide stay in human range`() {
        val r = Random(7)
        repeat(500) {
            val p = WecomHumanizer.tapPlan(r)
            assertTrue(p.offsetX in -12..12)
            assertTrue(p.offsetY in -12..12)
            assertTrue(p.durationMs in 55..140)
            assertTrue(p.slideDx in -3..3)
            assertTrue(p.slideDy in -2..2)
        }
    }

    @Test
    fun `tapPlan is not degenerate (offsets and durations actually vary)`() {
        val r = Random(99)
        val offsets = mutableSetOf<Int>()
        val durations = mutableSetOf<Long>()
        repeat(100) {
            val p = WecomHumanizer.tapPlan(r)
            offsets.add(p.offsetX)
            durations.add(p.durationMs)
        }
        assertTrue(offsets.size > 5)
        assertTrue(durations.size > 5)
    }

    // ---------- swipePlan ----------

    @Test
    fun `swipePlan keeps endpoints and has 5 segments`() {
        val p = WecomHumanizer.swipePlan(Random(1), startX = 950, startY = 1170, endX = 130, endY = 1170, flick = true)
        assertEquals(950 to 1170, p.points.first())
        assertEquals(130 to 1170, p.points.last())
        assertEquals(6, p.points.size)
        assertEquals(5, p.segmentMs.size)
        assertTrue(p.segmentMs.all { it >= 15 })
    }

    @Test
    fun `swipePlan is curved and time-bounded`() {
        val r = Random(3)
        repeat(100) {
            val p = WecomHumanizer.swipePlan(r, startX = 950, startY = 100, endX = 130, endY = 100, flick = true)
            // 弧线: 中间路径点必须偏离首尾连线(垂直方向非零)
            val bent = p.points.drop(1).dropLast(1).any { (_, y) -> y != 100 }
            assertTrue(bent)
            val total = p.segmentMs.sum()
            assertTrue("total=$total", total in 120..280)
        }
        repeat(100) {
            val p = WecomHumanizer.swipePlan(r, startX = 0, startY = 600, endX = 0, endY = 1600, flick = false)
            val total = p.segmentMs.sum()
            assertTrue("total=$total", total in 330..700)
        }
    }

    @Test
    fun `swipePlan segment durations follow ease-in-out (middle segments faster on average)`() {
        val r = Random(11)
        var firstAvg = 0.0
        var midAvg = 0.0
        repeat(200) {
            val p = WecomHumanizer.swipePlan(r, startX = 0, startY = 0, endX = 0, endY = 1000, flick = false)
            firstAvg += (p.segmentMs[0] + p.segmentMs[4]) / 2.0
            midAvg += (p.segmentMs[1] + p.segmentMs[2] + p.segmentMs[3]) / 3.0
        }
        assertTrue("first=$firstAvg mid=$midAvg", midAvg < firstAvg)
    }

    // ---------- typingPlan ----------

    @Test
    fun `typingPlan reassembles to the original text`() {
        val r = Random(5)
        val samples = listOf(
            "你好，最近方便聊聊吗",
            "好的 收到 明天上午10点碰一下",
            "hello world 123 ok",
            "A",
            "方案v2已更新，请查收附件thx",
        )
        for (text in samples) {
            repeat(50) {
                val plan = WecomHumanizer.typingPlan(r, text)
                assertEquals(text, plan.joinToString("") { it.text })
            }
        }
    }

    @Test
    fun `typingPlan groups cjk by 1-3 chars and spaces by 1`() {
        val r = Random(8)
        repeat(200) {
            val plan = WecomHumanizer.typingPlan(r, "今天下午三点开会")
            for (chunk in plan) {
                if (chunk.text.all { it in '\u4E00'..'\u9FFF' }) {
                    assertTrue(chunk.text.length in 1..3)
                } else {
                    // 标点/空白等残余片段不做组宽约束, 但必须非空
                    assertTrue(chunk.text.isNotEmpty())
                }
            }
        }
    }

    @Test
    fun `typingPlan delays stay in bounds`() {
        val r = Random(13)
        repeat(500) {
            val plan = WecomHumanizer.typingPlan(r, "测试一下打字节奏ok")
            for (chunk in plan) {
                assertTrue(chunk.delayAfterMs in 50..950)
            }
        }
    }

    @Test
    fun `typingPlan empty text yields empty plan`() {
        assertEquals(emptyList<WecomHumanizer.TypingChunk>(), WecomHumanizer.typingPlan(Random(1), ""))
    }

    @Test
    fun `typingPlan has rhythm variance (not a metronome)`() {
        val r = Random(21)
        val delays = mutableSetOf<Long>()
        repeat(100) {
            for (chunk in WecomHumanizer.typingPlan(r, "多测几组看看停顿分布")) {
                delays.add(chunk.delayAfterMs)
            }
        }
        assertTrue(delays.size > 10)
    }

    // ---------- thinkMs ----------

    @Test
    fun `thinkMs respects profile bounds across many samples`() {
        val r = Random(33)
        val bounds = mapOf(
            WecomHumanizer.ThinkProfile.PAGE_SCAN to 500L..1800L,
            WecomHumanizer.ThinkProfile.BEFORE_TAP to 150L..600L,
            WecomHumanizer.ThinkProfile.AFTER_SEND to 800L..2500L,
            WecomHumanizer.ThinkProfile.SWITCH_CHAT to 1500L..6000L,
        )
        for ((profile, range) in bounds) {
            repeat(300) {
                val v = WecomHumanizer.thinkMs(r, profile)
                assertTrue("${profile}=$v", v in range)
            }
        }
    }

    @Test
    fun `thinkMs differs across profiles (层次感)`() {
        val r = Random(77)
        fun median(profile: WecomHumanizer.ThinkProfile): Long {
            val samples = (0 until 201).map { WecomHumanizer.thinkMs(r, profile) }.sorted()
            return samples[100]
        }
        val scan = median(WecomHumanizer.ThinkProfile.PAGE_SCAN)
        val tap = median(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        val send = median(WecomHumanizer.ThinkProfile.AFTER_SEND)
        val switch = median(WecomHumanizer.ThinkProfile.SWITCH_CHAT)
        assertTrue(tap < scan)
        assertTrue(scan < send)
        assertTrue(abs(send - switch) > 500 || switch > send)
    }
}
