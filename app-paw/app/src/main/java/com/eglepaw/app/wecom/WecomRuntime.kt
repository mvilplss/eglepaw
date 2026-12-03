package com.eglepaw.app.wecom

import android.content.Context
import android.util.Log
import com.eglepaw.app.events.EventHub
import com.eglepaw.app.events.model.EventType
import com.eglepaw.app.events.model.PortalEvent
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * WeCom op runtime: a dedicated single thread that serially executes queued ops
 * (UI automation must not run concurrently), receiving ops ahead of send ops.
 *
 * Results are emitted as `wecom.op_result` events over the existing event
 * stream, so back-paw closes the three-state loop.
 */
object WecomRuntime {

    private const val TAG = "WecomRuntime"
    private const val PACK_FILE = "wecom_selectors.json"
    private const val OP_CHAT_READ = "chat_read"
    private const val OP_SCAN_UNREAD = "scan_unread"
    private const val OP_SEND_TEXT = "send_text"

    class Pending(
        val taskId: String,
        val opType: String,
        val params: JSONObject,
    )

    private val appContext: AtomicReference<Context?> = AtomicReference(null)
    private val receiveQueue = ConcurrentLinkedQueue<Pending>()
    private val sendQueue = ConcurrentLinkedQueue<Pending>()
    private val queueSize = AtomicInteger(0)
    private val started = AtomicReference<Boolean>(false)

    @Volatile
    private var selectors: WecomSelectors? = null

    @Volatile
    private var actions: WecomActions? = null

    /** Initialize once per process; safe to call on every dispatch. */
    fun ensureStarted(context: Context) {
        if (started.compareAndSet(false, true)) {
            appContext.set(context.applicationContext)
            selectors = WecomSelectors.load(context.applicationContext)
            actions = AndroidWecomActions(context.applicationContext)
            val worker = Thread {
                while (true) {
                    val pending = receiveQueue.poll() ?: sendQueue.poll() ?: run {
                        WecomPace.sleep(300)
                        null
                    } ?: continue
                    queueSize.decrementAndGet()
                    runCatching { execute(pending) }
                        .onFailure { Log.e(TAG, "op crashed: ${it.message}", it) }
                }
            }
            // daemon 标志必须在线程启动前设置, 否则 IllegalThreadStateException
            worker.isDaemon = false
            worker.name = "WecomOpRuntime"
            worker.start()
        }
    }

    fun enqueue(
        context: Context,
        taskId: String,
        opType: String,
        params: JSONObject,
    ): Int {
        ensureStarted(context)
        val pending = Pending(taskId, opType, params)
        val size = queueSize.incrementAndGet()
        if (opType == OP_CHAT_READ || opType == OP_SCAN_UNREAD) {
            receiveQueue.add(pending)
        } else {
            sendQueue.add(pending)
        }
        return size
    }

    fun status(): JSONObject {
        val selectorsJson = JSONObject()
        selectors?.let {
            selectorsJson.put("version", it.version)
        }
        return JSONObject()
            .put("runtimeStarted", started.get())
            .put("queued", queueSize.get())
            .put("receiveQueued", receiveQueue.size)
            .put("sendQueued", sendQueue.size)
            .put("wecomForeground", actions?.foregroundPackage() == WecomSelectors.WECOM_PACKAGE)
            .put("selectorPackVersion", selectorsJson.optInt("version", 0))
    }

    /** Hot-swap the selector pack; persisted so it survives restarts. */
    fun pushPack(context: Context, pack: JSONObject): Boolean {
        return try {
            val file = File(context.filesDir, PACK_FILE)
            file.writeText(pack.toString())
            selectors = WecomSelectors.parse(pack)
            true
        } catch (e: Exception) {
            Log.e(TAG, "pushPack failed: ${e.message}")
            false
        }
    }

    private fun execute(pending: Pending) {
        val actions = this.actions ?: return
        val selectors = this.selectors ?: return
        val navigator = WecomNavigator(actions, selectors)

        val result: WecomOpResult = when (pending.opType) {
            OP_SEND_TEXT -> {
                val receiver = pending.params.optString("receiver", "")
                val content = pending.params.optString("content", "")
                val isGroup = "group" == pending.params.optString("receiverType", "contact")
                if (receiver.isEmpty() || content.isEmpty()) {
                    WecomOpResult(pending.taskId, pending.opType, WecomOpStatus.NOT_SENT, "RECEIVER_OR_CONTENT_EMPTY")
                } else {
                    WecomSendTextOp.execute(navigator, actions, selectors, receiver, isGroup, content)
                }
            }
            OP_CHAT_READ -> {
                val receiver = pending.params.optString("receiver", "")
                val isGroup = "group" == pending.params.optString("receiverType", "contact")
                WecomChatReadOp.execute(navigator, actions, selectors, receiver, isGroup)
            }
            OP_SCAN_UNREAD -> WecomScanUnreadOp.execute(navigator, actions, selectors)
            else -> WecomOpResult(pending.taskId, pending.opType, WecomOpStatus.NOT_SENT, "UNKNOWN_OP_TYPE")
        }.copy(taskId = pending.taskId, opType = pending.opType)

        emitResult(result)
    }

    private fun emitResult(result: WecomOpResult) {
        val payload = JSONObject()
            .put("taskId", result.taskId)
            .put("opType", result.opType)
            .put("status", result.status.name)
            .put("timeCostMs", result.timeCostMs)
        result.error?.let { payload.put("error", it) }
        if (result.messages.isNotEmpty()) {
            payload.put("messages", messagesToJson(result.messages))
        }
        for ((key, value) in result.extra) payload.put(key, value)
        result.screenshotBase64?.let { payload.put("screenshotBase64", it) }

        EventHub.emit(PortalEvent(type = EventType.WECOM_OP_RESULT, payload = payload))
        Log.d(TAG, "op result: ${result.taskId} ${result.opType} ${result.status} ${result.error ?: ""}")

        // Post-op reset: 仅在队列已空时退回桌面 —— 空闲时保住"新消息发系统通知"的
        // 接收管道; 队列还有任务则留在原地, 让下一个 op 走 gotoChat 的"已在目标会话"短路。
        runCatching {
            WecomPace.sleep(600)
            if (queueSize.get() == 0) actions?.home()
        }
    }

}
