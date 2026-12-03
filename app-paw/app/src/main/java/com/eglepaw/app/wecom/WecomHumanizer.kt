package com.eglepaw.app.wecom

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 拟人化 v2 核心(纯函数, JVM 可测): 产出"手机操作老手"画像的动作参数。
 *
 * 老手画像 = 快而准(落点近中心、犹豫少)、有节奏层次(扫视/动指/想词/看气泡)、
 * 打字成组(拼音整词上屏)、滑动走弧线且先加速后减速。
 * 绝不模拟"点错再纠正" — 误触会话等于发错人, 违反"宁拒不发错"。
 *
 * 只生成参数, 不触碰 android API; [AndroidWecomActions]/[WecomNavigator]/ops 负责执行。
 */
object WecomHumanizer {

    // ---------- 基础分布 ----------

    /** Box-Muller 高斯(kotlin.random.Random 无 nextGaussian, 自实现, 均值 0 标准差 1)。 */
    private fun gaussian(random: Random): Double {
        val u1 = random.nextDouble().coerceIn(1e-12, 1.0)
        val u2 = random.nextDouble()
        return sqrt(-2.0 * ln(u1)) * Math.cos(2 * Math.PI * u2)
    }

    /** 对数正态(中位数 medianMs, ln 域标准差 sigma), 截断到 [minMs, maxMs]。 */
    fun logNormal(random: Random, medianMs: Double, sigma: Double, minMs: Long, maxMs: Long): Long {
        val v = exp(ln(medianMs) + gaussian(random) * sigma)
        return v.roundToLong().coerceIn(minMs, maxMs)
    }

    /** 高斯截断整数偏移: sigma 换算为标准差, 截断在 ±clamp。 */
    private fun gaussianOffset(random: Random, sigma: Double, clamp: Int): Int {
        val g = gaussian(random) * sigma
        // 拒绝采样保证落在截断域内(避免 coerce 把尾部质量堆在边界形成尖峰)
        if (g in -clamp.toDouble()..clamp.toDouble()) return Math.round(g).toInt()
        return gaussianOffset(random, sigma, clamp)
    }

    // ---------- 点击 ----------

    /** 一次真实点击的全部参数: 落点偏移、触压时长、按压微滑。 */
    data class TapPlan(
        val offsetX: Int,
        val offsetY: Int,
        val durationMs: Long,
        val slideDx: Int,
        val slideDy: Int,
    )

    /**
     * 老手点击: σ=5px(比 v1 的 6px 更准), ±12px 截断; 触压 55~140ms(中位 85ms,
     * 真人触压呈对数正态, 替代恒定 50ms 的机器指纹); 按压微滑 0~3px(拇指落下轻拖)。
     */
    fun tapPlan(random: Random = Random.Default): TapPlan = TapPlan(
        offsetX = gaussianOffset(random, 5.0, 12),
        offsetY = gaussianOffset(random, 4.5, 12),
        durationMs = logNormal(random, medianMs = 85.0, sigma = 0.35, minMs = 55, maxMs = 140),
        slideDx = random.nextInt(7) - 3,
        slideDy = random.nextInt(5) - 2,
    )

    // ---------- 滑动 ----------

    /** 弧线滑动的路径点(x, y)与各段时长; segmentMs 与 points 一一对应(段 i: i→i+1)。 */
    data class SwipePlan(
        val points: List<Pair<Int, Int>>,
        val segmentMs: List<Long>,
    )

    /**
     * 拟人滑动: 二次贝塞尔弧线(垂直偏移 = 距离的 2%~5%, 方向随机),
     * 分段变速实现先加速后减速(中间段快、首尾段慢)。
     * flick=true 为轻扫翻页(140~220ms), 否则为拖动浏览(350~650ms)。
     */
    fun swipePlan(
        random: Random = Random.Default,
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        flick: Boolean,
    ): SwipePlan {
        val dx = (endX - startX).toDouble()
        val dy = (endY - startY).toDouble()
        val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1.0)
        // 控制点: 中垂线方向偏移 2%~5% 距离
        val bend = dist * (0.02 + random.nextDouble() * 0.03) * (if (random.nextBoolean()) 1 else -1)
        val ctrlX = (startX + dx / 2) + (-dy / dist) * bend
        val ctrlY = (startY + dy / 2) + (dx / dist) * bend

        val segments = 5
        val points = mutableListOf<Pair<Int, Int>>()
        for (i in 0..segments) {
            val t = i.toDouble() / segments
            val mt = 1 - t
            val x = (mt * mt * startX + 2 * mt * t * ctrlX + t * t * endX).roundToInt()
            val y = (mt * mt * startY + 2 * mt * t * ctrlY + t * t * endY).roundToInt()
            points.add(x to y)
        }

        // 变速权重: 首尾慢(起手/收尾), 中间快; ±15% 抖动
        val weights = doubleArrayOf(0.26, 0.17, 0.14, 0.17, 0.26)
            .map { it * (0.85 + random.nextDouble() * 0.30) }
        val weightSum = weights.sum()
        val totalMs = if (flick) {
            logNormal(random, medianMs = 180.0, sigma = 0.2, minMs = 140, maxMs = 220)
        } else {
            logNormal(random, medianMs = 480.0, sigma = 0.25, minMs = 350, maxMs = 650)
        }
        val segmentMs = weights.map { ((it / weightSum) * totalMs).roundToInt().coerceAtLeast(15).toLong() }
        return SwipePlan(points, segmentMs)
    }

    // ---------- 打字 ----------

    /** 打字分块: text 为本组上屏内容, delayAfterMs 为本组之后的停顿。 */
    data class TypingChunk(val text: String, val delayAfterMs: Long)

    private fun Char.isCjk(): Boolean = this in '\u4E00'..'\u9FFF'

    /**
     * 拟人打字计划: CJK 每 1~3 字一组(拼音整词上屏节奏, 双字组最常见),
     * 拉丁按词(含尾随空格); 组间 50~260ms(中位 120ms), 5% 概率插入 420~950ms"想词"停顿。
     * 分块拼接与原文完全一致(可逆)。空文本返回空列表。
     */
    fun typingPlan(random: Random = Random.Default, text: String): List<TypingChunk> {
        if (text.isEmpty()) return emptyList()
        val raw = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isCjk()) {
                // 组大小: 1~3, 2 字概率最高
                val size = when (random.nextInt(10)) {
                    in 0..2 -> 1
                    in 3..7 -> 2
                    else -> 3
                }
                raw.add(text.substring(i, minOf(i + size, text.length)))
                i += size
            } else if (c == ' ') {
                raw.add(" ")
                i++
            } else {
                // 拉丁/数字词: 连续非空白非 CJK 归为一词, 尾随空格随词一起上屏
                var j = i
                while (j < text.length && !text[j].isCjk() && !text[j].isWhitespace()) j++
                if (j < text.length && text[j] == ' ') j++
                raw.add(text.substring(i, j))
                i = j
            }
        }
        return raw.map { piece ->
            val hesitate = random.nextDouble() < 0.05
            val delay = if (hesitate) {
                logNormal(random, medianMs = 650.0, sigma = 0.3, minMs = 420, maxMs = 950)
            } else {
                logNormal(random, medianMs = 120.0, sigma = 0.5, minMs = 50, maxMs = 260)
            }
            TypingChunk(piece, delay)
        }
    }

    // ---------- 行为节奏 ----------

    /** 场景化停顿画像。 */
    enum class ThinkProfile {
        /** 进页扫视(看清当前页再动手)。 */
        PAGE_SCAN,
        /** 动指前的短暂停顿。 */
        BEFORE_TAP,
        /** 发送后看一眼自己的气泡。 */
        AFTER_SEND,
        /** 切换会话(任务间)。 */
        SWITCH_CHAT,
    }

    fun thinkMs(random: Random = Random.Default, profile: ThinkProfile): Long = when (profile) {
        ThinkProfile.PAGE_SCAN -> logNormal(random, medianMs = 1000.0, sigma = 0.4, minMs = 500, maxMs = 1800)
        ThinkProfile.BEFORE_TAP -> logNormal(random, medianMs = 300.0, sigma = 0.4, minMs = 150, maxMs = 600)
        ThinkProfile.AFTER_SEND -> logNormal(random, medianMs = 1500.0, sigma = 0.4, minMs = 800, maxMs = 2500)
        ThinkProfile.SWITCH_CHAT -> logNormal(random, medianMs = 3200.0, sigma = 0.5, minMs = 1500, maxMs = 6000)
    }
}
