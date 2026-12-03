package com.eglepaw.app.wecom

/**
 * Classifies the current WeCom page from a row snapshot.
 * Pure function of [WecomRow]s — no android imports, unit-testable on JVM.
 */
object WecomPageDetector {

    fun detect(
        rows: List<WecomRow>,
        selectors: WecomSelectors,
        packageName: String?,
        screenW: Int,
        screenH: Int,
    ): WecomVerdict {
        if (packageName != WecomSelectors.WECOM_PACKAGE) {
            return WecomVerdict(WecomPage.OTHER)
        }
        if (rows.isEmpty()) {
            return WecomVerdict(WecomPage.OTHER)
        }

        // Bottom tab bar: "消息" + "通讯录"/"工作台" near the bottom edge → home.
        val tabMessages = selectors.matchAll(rows, "tabMessages", screenW, screenH)
            .filter { it.cy > screenH * 0.88 }
        val tabContacts = selectors.matchAll(rows, "tabContacts", screenW, screenH)
            .filter { it.cy > screenH * 0.88 }
        if (tabMessages.isNotEmpty() && tabContacts.isNotEmpty()) {
            return WecomVerdict(WecomPage.HOME_MSG)
        }

        // Search page: an editable input near the top.
        val searchInput = rows.firstOrNull {
            it.editable && it.cy < screenH * 0.15
        }
        if (searchInput != null) {
            return WecomVerdict(WecomPage.SEARCH)
        }

        // Contact detail: "发消息" as a big clickable button in the bottom half,
        // no editable chat input. Checked before CHAT because the button text
        // overlaps the chat input hint.
        val sendMsgButton = selectors.matchAll(rows, "sendMsgButton", screenW, screenH)
            .filter { it.clickable && it.cy > screenH * 0.75 }
        val anyEditable = rows.any { it.editable }
        if (sendMsgButton.isNotEmpty() && !anyEditable) {
            val title = topBarTitle(rows, screenH)
            return WecomVerdict(WecomPage.CONTACT_DETAIL, title)
        }

        // Chat page: editable input hint near the bottom ("发消息…").
        // 发送后输入框聚焦+空文本, 提示词不在 text 里 → textContains 锚点失配,
        // 用区域锚点(chatInputFocused)兜底, 否则该状态会被误判为 OTHER。
        val chatInput = (
            selectors.matchAll(rows, "chatInput", screenW, screenH) +
                selectors.matchAll(rows, "chatInputFocused", screenW, screenH)
            ).filter { it.editable && it.cy > screenH * 0.7 }
        if (chatInput.isNotEmpty()) {
            val title = topBarTitle(rows, screenH)
            return WecomVerdict(WecomPage.CHAT, title)
        }

        return WecomVerdict(WecomPage.OTHER)
    }

    /** Title bar text: non-editable text rows in the top ~8% of the screen. */
    fun topBarTitle(rows: List<WecomRow>, screenH: Int): String? {
        return rows.filter { !it.editable && it.cy < screenH * 0.08 && it.text.isNotEmpty() }
            .minByOrNull { it.cy }
            ?.text
    }
}
