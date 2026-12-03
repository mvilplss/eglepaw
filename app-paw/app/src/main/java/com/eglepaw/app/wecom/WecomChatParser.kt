package com.eglepaw.app.wecom

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.regex.Pattern

/**
 * Parses chat bubbles from a row snapshot of the WeCom conversation page.
 *
 * Layout rules (validated on real devices, see wxpaw2 wework-manual):
 *  - left half bubbles (cx < w/2) are incoming, right half outgoing
 *  - centered short clock/date rows are time markers anchoring sent-at
 *  - group messages show the sender nickname just above the bubble
 *
 * Pure function — JVM unit tests feed synthetic row fixtures.
 */
object WecomChatParser {

    private val CLOCK = Pattern.compile("(上午|下午|晚上|凌晨|早上|中午)?\\s*(\\d{1,2}):(\\d{2})")
    private val REL_DAY = Pattern.compile("前天|昨天")
    private val WEEKDAY = Pattern.compile("[星期礼拜周]\\s*([一二三四五六日天])")
    private val MD_CN = Pattern.compile("(\\d{1,2})月(\\d{1,2})日")
    private val MD_SLASH = Pattern.compile("(?:(\\d{4})/)?(\\d{1,2})/(\\d{1,2})")
    private val WEEKDAY_MAP = mapOf(
        "一" to DayOfWeek.MONDAY,
        "二" to DayOfWeek.TUESDAY,
        "三" to DayOfWeek.WEDNESDAY,
        "四" to DayOfWeek.THURSDAY,
        "五" to DayOfWeek.FRIDAY,
        "六" to DayOfWeek.SATURDAY,
        "日" to DayOfWeek.SUNDAY,
        "天" to DayOfWeek.SUNDAY,
    )

    private val NOISE_TEXTS = setOf("发消息或按住", "＠微信", "发消息", "按住说话")

    /** Bottom control zone (quick-reply chips etc.) starts at this fraction of screen height. */
    private const val BOTTOM_ZONE_FRACTION = 0.7

    /** Rows whose tops differ by at most this many px count as horizontally aligned. */
    private const val STRIP_ALIGN_PX = 24

    /**
     * @param isGroup when true, attribute incoming bubbles to the nickname row above
     */
    fun parse(
        rows: List<WecomRow>,
        screenW: Int,
        screenH: Int,
        isGroup: Boolean,
    ): List<WecomMessage> {
        val inputRow = rows.filter { it.editable && it.cy > screenH * BOTTOM_ZONE_FRACTION }.minByOrNull { it.cy }
        var bottomLimit = inputRow?.top ?: (screenH * 0.85).toInt()
        // Quick-reply chip strip above the input is controls, not chat content:
        // shrink the band's bottom to the strip's top so its texts never parse as bubbles.
        controlStripTop(rows, screenH, bottomLimit)?.let { bottomLimit = it }
        val topLimit = (screenH * 0.08).toInt()

        val band = rows.filter { it.top >= topLimit && it.bottom <= bottomLimit && it.text.isNotBlank() }
            .sortedBy { it.top }
        if (band.isEmpty()) return emptyList()

        val labelRows = if (isGroup) findSenderLabelRows(band, screenW) else emptySet()
        val messages = mutableListOf<WecomMessage>()
        var currentSentAt: LocalDateTime? = null
        var lastIncomingSender = ""

        for (row in band) {
            val text = row.text
            if (row in labelRows) continue
            if (row.display in NOISE_TEXTS && row.editable) continue
            if (isTimeMarker(row, text, screenW)) {
                parseTimeMarker(text)?.let { currentSentAt = it }
                continue
            }
            val incoming = row.cx < screenW / 2
            var sender = ""
            if (incoming && isGroup) {
                sender = senderAbove(band, row, labelRows) ?: lastIncomingSender
                if (sender.isNotBlank()) lastIncomingSender = sender
            }
            val precision = if (currentSentAt != null) "marker" else "none"
            messages.add(
                WecomMessage(
                    direction = if (incoming) "in" else "out",
                    sender = sender,
                    content = text,
                    msgType = classify(text),
                    sentAt = currentSentAt?.toString(),
                    timePrecision = precision,
                )
            )
        }
        return messages
    }

    /**
     * A chip strip above the input: rows sitting side-by-side on one horizontal
     * line in the bottom control zone (>=3 rows, or >=2 when any is clickable —
     * chip texts may live on children of the clickable container). Bubbles stack
     * vertically and never align side-by-side, so they are never mistaken for a strip.
     *
     * @return the strip's top y to cut the message band at, or null when absent
     */
    private fun controlStripTop(rows: List<WecomRow>, screenH: Int, bottomLimit: Int): Int? {
        val zone = rows.filter {
            it.cy > screenH * BOTTOM_ZONE_FRACTION && it.bottom <= bottomLimit && it.text.isNotBlank()
        }
        val aligned = zone.filter { row ->
            zone.any { other ->
                other !== row && Math.abs(other.top - row.top) <= STRIP_ALIGN_PX &&
                    (other.left >= row.right || other.right <= row.left)
            }
        }
        if (aligned.isEmpty()) return null
        val isStrip = if (aligned.any { it.clickable }) aligned.size >= 2 else aligned.size >= 3
        return if (isStrip) aligned.minOf { it.top } else null
    }

    /**
     * A short left-side row sitting 2..120px directly above another left-side
     * row is treated as a group-sender nickname label, not a bubble.
     */
    private fun findSenderLabelRows(band: List<WecomRow>, screenW: Int): Set<WecomRow> {
        val labels = mutableSetOf<WecomRow>()
        for (i in band.indices) {
            val row = band[i]
            if (row.cx >= screenW / 2) continue
            if (row.text.isEmpty() || row.text.length > 24) continue
            if (CLOCK.matcher(row.text).find()) continue
            val hasBubbleBelow = band.any { other ->
                other !== row && other.cx < screenW / 2 &&
                    other.top - row.bottom in 2..120
            }
            if (hasBubbleBelow) labels.add(row)
        }
        return labels
    }

    /** Short centered clock/date-looking rows are time markers. */
    private fun isTimeMarker(row: WecomRow, text: String, screenW: Int): Boolean {
        if (text.length > 16) return false
        if (Math.abs(row.cx - screenW / 2) > screenW * 0.17) return false
        return CLOCK.matcher(text).find() ||
            MD_SLASH.matcher(text).matches() ||
            MD_CN.matcher(text).find() ||
            REL_DAY.matcher(text).find() ||
            WEEKDAY.matcher(text).find()
    }

    /** Nickname hint for a group bubble: the label row directly above it. */
    private fun senderAbove(
        band: List<WecomRow>,
        bubble: WecomRow,
        labelRows: Set<WecomRow>,
    ): String? {
        return labelRows.filter {
            it !== bubble &&
                it.cy < bubble.top &&
                bubble.top - it.bottom in 2..120 &&
                it.cx < bubble.right
        }.maxByOrNull { it.bottom }?.text
    }

    private fun classify(text: String): String {
        if (text.contains("[图片]") || text.contains("[视频]") || text.contains("[动画表情]")) return "image"
        if (text.contains("http://") || text.contains("https://")) return "link"
        return "text"
    }

    /** Port of the wxpaw2 time-marker parser. Returns null when unparseable. */
    private fun parseTimeMarker(text: String): LocalDateTime? {
        val rel = REL_DAY.matcher(text)
        if (rel.find()) {
            val days = if (rel.group() == "前天") 2 else 1
            val t = parseClock(text) ?: LocalTime.MIDNIGHT
            return LocalDateTime.now().minusDays(days.toLong()).with(t)
        }
        val wd = WEEKDAY.matcher(text)
        if (wd.find()) {
            val dow = WEEKDAY_MAP[wd.group(1)]
            if (dow != null) {
                var d = LocalDate.now()
                for (i in 1..7) {
                    val candidate = LocalDate.now().minusDays(i.toLong())
                    if (candidate.dayOfWeek == dow) {
                        d = candidate
                        break
                    }
                }
                val t = parseClock(text) ?: LocalTime.MIDNIGHT
                return LocalDateTime.of(d, t)
            }
        }
        val cn = MD_CN.matcher(text)
        val sl = MD_SLASH.matcher(text)
        var ymd: IntArray? = null
        if (cn.find()) {
            ymd = intArrayOf(-1, cn.group(1).toInt(), cn.group(2).toInt())
        } else if (sl.find()) {
            ymd = intArrayOf(
                sl.group(1)?.toInt() ?: -1,
                sl.group(2).toInt(),
                sl.group(3).toInt(),
            )
        }
        if (ymd != null && ymd[1] in 1..12 && ymd[2] in 1..31) {
            return try {
                var d = LocalDate.of(
                    if (ymd[0] > 0) ymd[0] else LocalDate.now().year,
                    ymd[1],
                    ymd[2],
                )
                if (ymd[0] <= 0 && d.isAfter(LocalDate.now())) d = d.minusYears(1)
                val t = parseClock(text) ?: LocalTime.MIDNIGHT
                LocalDateTime.of(d, t)
            } catch (_: Exception) {
                null
            }
        }
        val t = parseClock(text) ?: return null
        val now = LocalDateTime.now()
        val result = now.with(t)
        return if (result.isAfter(now.plusMinutes(1))) result.minusDays(1) else result
    }

    private fun parseClock(text: String): LocalTime? {
        val m = CLOCK.matcher(text)
        if (!m.find()) return null
        var hour = m.group(2).toInt()
        val period = m.group(1)
        if ((period == "下午" || period == "晚上" || period == "中午") && hour < 12) hour += 12
        return try {
            LocalTime.of(hour, m.group(3).toInt())
        } catch (_: Exception) {
            null
        }
    }
}
