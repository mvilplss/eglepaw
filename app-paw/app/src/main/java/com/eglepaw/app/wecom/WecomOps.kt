package com.eglepaw.app.wecom

import org.json.JSONArray
import org.json.JSONObject

/** Terminal error-code contract shared with back-paw. */
object WecomErrors {
    // NOT_SENT — safe to retry automatically or manually.
    const val WECOM_NOT_FOREGROUND = "WECOM_NOT_FOREGROUND"
    const val CANNOT_BACK_TO_HOME = "CANNOT_BACK_TO_HOME"
    const val SEARCH_ENTRY_NOT_FOUND = "SEARCH_ENTRY_NOT_FOUND"
    const val SEARCH_INPUT_FAILED = "SEARCH_INPUT_FAILED"
    const val SEARCH_TAB_NOT_FOUND = "SEARCH_TAB_NOT_FOUND"
    const val RECEIVER_NOT_FOUND = "RECEIVER_NOT_FOUND"
    const val NAVIGATE_CHAT_FAILED = "NAVIGATE_CHAT_FAILED"
    const val CHAT_INPUT_NOT_FOUND = "CHAT_INPUT_NOT_FOUND"
    const val CHAT_LOST_BEFORE_READ = "CHAT_LOST_BEFORE_READ"

    // UNVERIFIED — the action may have executed; never auto-retry, human verdict.
    const val INPUT_SET_TEXT_FAILED = "INPUT_SET_TEXT_FAILED"
    const val SEND_BUTTON_NOT_FOUND = "SEND_BUTTON_NOT_FOUND"
    const val SEND_TAP_FAILED = "SEND_TAP_FAILED"
    const val BUBBLE_VERIFY_TIMEOUT = "BUBBLE_VERIFY_TIMEOUT"
}

/** send_text: navigate in → focus input → type → tap send → verify bubble → evidence. */
object WecomSendTextOp {

    fun execute(
        navigator: WecomNavigator,
        actions: WecomActions,
        selectors: WecomSelectors,
        receiver: String,
        isGroup: Boolean,
        content: String,
    ): WecomOpResult {
        val startedAt = System.currentTimeMillis()

        val navError = navigator.gotoChat(receiver, isGroup)
        if (navError != null) {
            return result(startedAt, WecomOpStatus.NOT_SENT, navError, actions)
        }

        val w = actions.screenW()
        val h = actions.screenH()

        // Focus the chat input, then type via the IME channel.
        val input = selectors.find(actions.readRows(), "chatInput", w, h)
            ?: selectors.find(actions.readRows(), "chatInputFocused", w, h)
            ?: return result(startedAt, WecomOpStatus.NOT_SENT, WecomErrors.CHAT_INPUT_NOT_FOUND, actions)
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        actions.tap(input.cx, input.cy)
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
        if (!actions.input(content)) {
            return result(startedAt, WecomOpStatus.UNVERIFIED, WecomErrors.INPUT_SET_TEXT_FAILED, actions)
        }
        // 打完字"检查一眼"再找发送键。
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)

        // Locate the send button that appears once text is present.
        var sendButton: WecomRow? = null
        val deadline = System.currentTimeMillis() + 2500
        while (System.currentTimeMillis() < deadline) {
            sendButton = selectors.find(actions.readRows(), "sendButton", w, h)
            if (sendButton != null) break
            WecomPace.sleep(300)
        }
        val button = sendButton
            ?: return result(startedAt, WecomOpStatus.UNVERIFIED, WecomErrors.SEND_BUTTON_NOT_FOUND, actions)
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        if (!actions.tap(button.cx, button.cy)) {
            return result(startedAt, WecomOpStatus.UNVERIFIED, WecomErrors.SEND_TAP_FAILED, actions)
        }

        // Bubble verify: the exact content must appear on the right half above the input.
        var verified = false
        val verifyDeadline = System.currentTimeMillis() + 4000
        while (System.currentTimeMillis() < verifyDeadline) {
            val found = actions.readRows().any { row ->
                row.text == content && row.cx > w / 2 && row.cy < h * 0.85
            }
            if (found) {
                verified = true
                break
            }
            WecomPace.sleep(300)
        }
        return if (verified) {
            // 发完看一眼气泡(停顿后截证据, 画面也更接近真人停留状态)。
            WecomPace.think(WecomHumanizer.ThinkProfile.AFTER_SEND)
            result(startedAt, WecomOpStatus.SENT, null, actions)
        } else {
            result(startedAt, WecomOpStatus.UNVERIFIED, WecomErrors.BUBBLE_VERIFY_TIMEOUT, actions)
        }
    }
}

/** chat_read: navigate in → double-parse until stable → return messages. */
object WecomChatReadOp {

    fun execute(
        navigator: WecomNavigator,
        actions: WecomActions,
        selectors: WecomSelectors,
        receiver: String,
        isGroup: Boolean,
    ): WecomOpResult {
        val startedAt = System.currentTimeMillis()
        val navError = navigator.gotoChat(receiver, isGroup)
        if (navError != null) {
            return WecomOpResult(
                taskId = "",
                opType = "chat_read",
                status = WecomOpStatus.NOT_SENT,
                error = navError,
                screenshotBase64 = actions.screenshotBase64(),
                timeCostMs = System.currentTimeMillis() - startedAt,
            )
        }
        val v = WecomPageDetector.detect(
            actions.readRows(), selectors,
            actions.foregroundPackage(), actions.screenW(), actions.screenH(),
        )
        if (v.page != WecomPage.CHAT) {
            return WecomOpResult(
                taskId = "",
                opType = "chat_read",
                status = WecomOpStatus.NOT_SENT,
                error = WecomErrors.CHAT_LOST_BEFORE_READ,
                screenshotBase64 = actions.screenshotBase64(),
                timeCostMs = System.currentTimeMillis() - startedAt,
            )
        }

        // Double-parse: the list loads asynchronously; require two identical reads.
        var messages: List<WecomMessage> = parseOnce(actions, isGroup)
        for (attempt in 0 until 3) {
            WecomPace.sleep(400)
            val second = parseOnce(actions, isGroup)
            val stable = messages == second
            messages = second
            if (stable) break
        }

        return WecomOpResult(
            taskId = "",
            opType = "chat_read",
            status = WecomOpStatus.SENT,
            screenshotBase64 = actions.screenshotBase64(),
            messages = messages,
            extra = mapOf("conversation" to receiver),
            timeCostMs = System.currentTimeMillis() - startedAt,
        )
    }

    private fun parseOnce(actions: WecomActions, isGroup: Boolean): List<WecomMessage> =
        WecomChatParser.parse(actions.readRows(), actions.screenW(), actions.screenH(), isGroup)
}

/** scan_unread: read unread badges on the home list, then visit each conversation. */
object WecomScanUnreadOp {

    fun execute(
        navigator: WecomNavigator,
        actions: WecomActions,
        selectors: WecomSelectors,
    ): WecomOpResult {
        val startedAt = System.currentTimeMillis()
        if (!navigator.gotoMessage()) {
            return WecomOpResult(
                taskId = "",
                opType = "scan_unread",
                status = WecomOpStatus.NOT_SENT,
                error = WecomErrors.CANNOT_BACK_TO_HOME,
                screenshotBase64 = actions.screenshotBase64(),
                timeCostMs = System.currentTimeMillis() - startedAt,
            )
        }

        val conversations = findUnreadConversations(actions)
        val collected = mutableListOf<WecomMessage>()
        for (conversation in conversations) {
            val read = WecomChatReadOp.execute(navigator, actions, selectors, conversation, isGroup = true)
            collected += read.messages
            WecomPace.think(WecomHumanizer.ThinkProfile.SWITCH_CHAT)
        }

        return WecomOpResult(
            taskId = "",
            opType = "scan_unread",
            status = WecomOpStatus.SENT,
            screenshotBase64 = actions.screenshotBase64(),
            messages = collected,
            extra = mapOf("conversations" to conversations.joinToString(",")),
            timeCostMs = System.currentTimeMillis() - startedAt,
        )
    }

    /**
     * Unread badge heuristic: tiny numeric rows in the list band; the
     * conversation title is the nearest text row whose vertical band contains
     * the badge.
     */
    fun findUnreadConversations(actions: WecomActions): List<String> {
        val w = actions.screenW()
        val h = actions.screenH()
        val rows = actions.readRows()
        val badges = rows.filter { row ->
            row.text.isNotEmpty() && row.text.all(Char::isDigit) &&
                row.width in 20..90 && row.height in 20..90 &&
                row.cy in (h * 0.12).toInt()..(h * 0.88).toInt() &&
                row.cx > w * 0.55
        }
        if (badges.isEmpty()) return emptyList()
        val titles = badges.mapNotNull { badge ->
            rows.filter { candidate ->
                candidate.text.length >= 2 &&
                    candidate.cy in (badge.top - 120)..(badge.bottom + 120) &&
                    candidate.cx < w * 0.8 &&
                    !(candidate.text.all(Char::isDigit) && candidate.width in 20..90)
            }.minByOrNull { Math.abs(it.cy - badge.cy) }?.text
        }.filterNotNull().distinct()
        return titles
    }
}

private fun result(
    startedAt: Long,
    status: WecomOpStatus,
    error: String?,
    actions: WecomActions,
): WecomOpResult = WecomOpResult(
    taskId = "",
    opType = "send_text",
    status = status,
    error = error,
    screenshotBase64 = actions.screenshotBase64(),
    timeCostMs = System.currentTimeMillis() - startedAt,
)

/** Serializes a message list for the result event payload. */
fun messagesToJson(messages: List<WecomMessage>): JSONArray {
    val arr = JSONArray()
    for (m in messages) {
        val obj = JSONObject()
            .put("direction", m.direction)
            .put("sender", m.sender)
            .put("content", m.content)
            .put("msgType", m.msgType)
            .put("timePrecision", m.timePrecision)
        m.sentAt?.let { obj.put("sentAt", it) }
        arr.put(obj)
    }
    return arr
}
