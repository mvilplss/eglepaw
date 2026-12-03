package com.eglepaw.app.wecom

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.accessibility.AccessibilityWindowInfo
import android.content.Intent
import android.graphics.Rect
import com.eglepaw.app.model.ElementNode
import com.eglepaw.app.service.EglepawAccessibilityService
import com.eglepaw.app.service.GestureController
import kotlin.concurrent.thread

/**
 * Device primitives used by the WeCom ops. The interface keeps navigator/ops
 * decoupled from android internals; [AndroidWecomActions] binds them to the
 * live accessibility service.
 */
interface WecomActions {
    /** Snapshot of currently visible rows. */
    fun readRows(): List<WecomRow>

    fun screenW(): Int
    fun screenH(): Int

    /** Tap with gaussian jitter to avoid identical-pixel automation fingerprints. */
    fun tap(x: Int, y: Int): Boolean

    fun back(): Boolean
    fun home(): Boolean

    /** IME-channel text input against the focused editable. */
    fun input(text: String, clear: Boolean = true): Boolean

    fun startApp(pkg: String): Boolean

    fun foregroundPackage(): String?

    /** PNG base64, overlay hidden; null on failure. */
    fun screenshotBase64(): String?
}

private const val GLOBAL_ACTION_BACK = AccessibilityService.GLOBAL_ACTION_BACK
private const val GLOBAL_ACTION_HOME = AccessibilityService.GLOBAL_ACTION_HOME

/** Gaussian tap offset σ=6px truncated at ±15px, mirroring the wxpaw2 humanizer. */
private val jitterRandom = java.util.Random()

class AndroidWecomActions(private val context: Context) : WecomActions {

    private val service: EglepawAccessibilityService? get() = EglepawAccessibilityService.getInstance()

    override fun readRows(): List<WecomRow> {
        val svc = service ?: return emptyList()
        val roots: List<ElementNode> = svc.getVisibleElements()
        val rows = mutableListOf<WecomRow>()
        val seen = HashSet<ElementNode>()
        for (root in roots) {
            flatten(root, rows, seen)
        }
        return rows
    }

    private fun flatten(node: ElementNode, out: MutableList<WecomRow>, seen: MutableSet<ElementNode>) {
        if (!seen.add(node)) return
        val rect: Rect = node.rect
        val info = node.nodeInfo
        out.add(
            WecomRow(
                text = info.text?.toString() ?: "",
                desc = info.contentDescription?.toString() ?: "",
                className = node.className ?: "",
                viewId = info.viewIdResourceName ?: "",
                clickable = info.isClickable,
                editable = info.isEditable,
                left = rect.left,
                top = rect.top,
                right = rect.right,
                bottom = rect.bottom,
            )
        )
        for (child in node.children) flatten(child, out, seen)
    }

    override fun screenW(): Int = service?.getScreenBounds()?.width() ?: 0

    override fun screenH(): Int = service?.getScreenBounds()?.height() ?: 0

    override fun tap(x: Int, y: Int): Boolean {
        val plan = WecomHumanizer.tapPlan()
        return GestureController.tapStroke(
            x + plan.offsetX, y + plan.offsetY,
            plan.durationMs, plan.slideDx, plan.slideDy,
        )
    }

    override fun back(): Boolean = GestureController.performGlobalAction(GLOBAL_ACTION_BACK)

    override fun home(): Boolean = GestureController.performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * 拟人打字: IME 可用时按 [WecomHumanizer.typingPlan] 分块 commitText
     * (还原拼音整词上屏节奏); 任一分块失败或 IME 不可用 → 回退原子 ACTION_SET_TEXT。
     */
    override fun input(text: String, clear: Boolean): Boolean {
        val ime = com.eglepaw.app.input.EglepawKeyboardIME.getInstance()
        val chunks = WecomHumanizer.typingPlan(text = text)
        if (ime != null && ime.hasInputConnection() && chunks.isNotEmpty()) {
            if (clear && !ime.clearText()) {
                return service?.inputText(text, true) ?: false
            }
            for (chunk in chunks) {
                if (!ime.inputText(chunk.text, clear = false)) {
                    // 分块中断 → 整段原子重设, 保证输入框内容一致
                    return service?.inputText(text, true) ?: false
                }
                WecomPace.sleep(chunk.delayAfterMs)
            }
            return true
        }
        return service?.inputText(text, clear) ?: false
    }

    override fun startApp(pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun foregroundPackage(): String? {
        val svc = service ?: return null
        // 发送后键盘通常仍开着, rootInActiveWindow 会是输入法窗口;
        // 只取最上层应用窗口(TYPE_APPLICATION)的包名, 避免把 IME 误判为前台应用。
        val appWindow = svc.windows
            ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.maxByOrNull { it.layer }
        val root = appWindow?.root
        val pkg = root?.packageName?.toString()
        root?.recycle()
        appWindow?.recycle()
        return pkg ?: svc.getPhoneState().packageName
    }

    override fun screenshotBase64(): String? = try {
        service?.takeScreenshotBase64(true)?.get(8, java.util.concurrent.TimeUnit.SECONDS)
    } catch (_: Exception) {
        null
    }
}

/** Pacing shared by all ops: 场景化拟人停顿(think) + 基础随机等待。 */
object WecomPace {
    /** 测试钩子: 关闭后所有等待立即返回(JVM 单测导航逻辑用), 生产代码勿动。 */
    @Volatile
    var pacingEnabled: Boolean = true

    /** 场景化拟人停顿(对数正态分布, 见 [WecomHumanizer.ThinkProfile])。 */
    fun think(profile: WecomHumanizer.ThinkProfile) {
        if (pacingEnabled) sleep(WecomHumanizer.thinkMs(random = kotlin.random.Random, profile = profile))
    }

    fun pause(minMs: Long, maxMs: Long) {
        if (pacingEnabled) sleep(kotlin.random.Random.nextLong(minMs, maxMs + 1))
    }

    fun waitSec(sec: Double) {
        if (!pacingEnabled) return
        val jittered = (sec * 1000 * (0.8 + jitterRandom.nextDouble() * 0.55)).toLong()
        sleep(jittered)
    }

    fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: Exception) {
        }
    }
}
