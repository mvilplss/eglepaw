package com.eglepaw.app.wecom

import io.mockk.every
import io.mockk.mockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for page detection and chat parsing on synthetic row fixtures —
 * no device or android framework needed.
 */
class WecomAutomationTest {

    private val W = 1080
    private val H = 2340

    private fun row(
        text: String = "",
        cls: String = "android.widget.TextView",
        clickable: Boolean = false,
        editable: Boolean = false,
        left: Int = 0,
        top: Int = 0,
        right: Int = 200,
        bottom: Int = 60,
    ) = WecomRow(
        text = text,
        className = cls,
        clickable = clickable,
        editable = editable,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
    )

    // ---------- PageDetector ----------

    private fun homeRows(): List<WecomRow> {
        val rows = mutableListOf<WecomRow>()
        // bottom tab bar
        rows.add(row("消息", left = 30, top = 2260, right = 190, bottom = 2320))
        rows.add(row("通讯录", left = 900, top = 2260, right = 1060, bottom = 2320))
        // conversation list
        rows.add(row("客户-测试-01", left = 200, top = 500, right = 800, bottom = 620))
        rows.add(row("你好，最近方便聊聊吗", left = 200, top = 630, right = 900, bottom = 700))
        return rows
    }

    @Test
    fun `detects message home by bottom tab bar`() {
        val selectors = testSelectors()
        val v = WecomPageDetector.detect(homeRows(), selectors, WecomSelectors.WECOM_PACKAGE, W, H)
        assertEquals(WecomPage.HOME_MSG, v.page)
    }

    @Test
    fun `detects other app when package mismatch`() {
        val v = WecomPageDetector.detect(homeRows(), testSelectors(), "com.miui.home", W, H)
        assertEquals(WecomPage.OTHER, v.page)
    }

    @Test
    fun `detects search page by top editable`() {
        val rows = listOf(
            row(editable = true, left = 300, top = 120, right = 900, bottom = 240),
            row("客户", left = 100, top = 500, right = 700, bottom = 620),
        )
        val v = WecomPageDetector.detect(rows, testSelectors(), WecomSelectors.WECOM_PACKAGE, W, H)
        assertEquals(WecomPage.SEARCH, v.page)
    }

    @Test
    fun `detects chat page by bottom editable input`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("客户-测试-01", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("你好", left = 100, top = 1200, right = 400, bottom = 1300))
        rows.add(row("收到", left = 700, top = 1500, right = 1000, bottom = 1600))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))
        val v = WecomPageDetector.detect(rows, testSelectors(), WecomSelectors.WECOM_PACKAGE, W, H)
        assertEquals(WecomPage.CHAT, v.page)
        assertEquals("客户-测试-01", v.target)
    }

    @Test
    fun `detects chat page when focused input has empty text after send`() {
        // 发送后输入框聚焦+空文本(提示词不在 text 里), 区域锚点必须兜底, 否则误判 OTHER。
        val rows = mutableListOf<WecomRow>()
        rows.add(row("客户-测试-01", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("你好", left = 100, top = 1200, right = 400, bottom = 1300))
        rows.add(row("", editable = true, left = 100, top = 2180, right = 900, bottom = 2260))
        val v = WecomPageDetector.detect(rows, testSelectors(), WecomSelectors.WECOM_PACKAGE, W, H)
        assertEquals(WecomPage.CHAT, v.page)
        assertEquals("客户-测试-01", v.target)
    }

    @Test
    fun `detects contact detail by send-message button without editables`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("客户详情", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("手机号", left = 100, top = 900, right = 600, bottom = 1000))
        rows.add(row("发消息", clickable = true, left = 100, top = 2140, right = 460, bottom = 2260))
        val v = WecomPageDetector.detect(rows, testSelectors(), WecomSelectors.WECOM_PACKAGE, W, H)
        assertEquals(WecomPage.CONTACT_DETAIL, v.page)
    }

    // ---------- ChatParser ----------

    @Test
    fun `parses in and out bubbles by side`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("客户-测试-01", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("下午 3:40", left = 460, top = 300, right = 620, bottom = 360))
        rows.add(row("你好，请问在吗", left = 100, top = 500, right = 500, bottom = 620))
        rows.add(row("在的，请讲", left = 640, top = 900, right = 1020, bottom = 1020))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals(2, messages.size)
        assertEquals("in", messages[0].direction)
        assertEquals("你好，请问在吗", messages[0].content)
        assertEquals("marker", messages[0].timePrecision)
        assertTrue(messages[0].sentAt != null)
        assertEquals("out", messages[1].direction)
        assertEquals("text", messages[1].msgType)
    }

    @Test
    fun `attributes group sender from nickname above bubble`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("项目群(3)", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("张三", left = 100, top = 400, right = 220, bottom = 450))
        rows.add(row("明天上线", left = 100, top = 460, right = 500, bottom = 570))
        rows.add(row("李四", left = 100, top = 700, right = 220, bottom = 750))
        rows.add(row("好的", left = 100, top = 760, right = 350, bottom = 860))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = true)
        assertEquals(2, messages.size)
        assertEquals("张三", messages[0].sender)
        assertEquals("李四", messages[1].sender)
    }

    @Test
    fun `marks messages without any time marker as none precision`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("聊天", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("无时间戳消息", left = 640, top = 900, right = 1020, bottom = 1020))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals(1, messages.size)
        assertEquals("none", messages[0].timePrecision)
    }

    @Test
    fun `excludes clickable quick reply strip above input`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("客户-测试-01", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("你好，请问在吗", left = 100, top = 500, right = 500, bottom = 620))
        rows.add(row("在的，请讲", left = 640, top = 900, right = 1020, bottom = 1020))
        // 输入框上方的快捷回复按钮条: 同一水平线并排的可点击按钮
        rows.add(row("收到", clickable = true, left = 100, top = 2040, right = 360, bottom = 2110))
        rows.add(row("好的", clickable = true, left = 380, top = 2040, right = 640, bottom = 2110))
        rows.add(row("稍等", clickable = true, left = 660, top = 2040, right = 920, bottom = 2110))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals(2, messages.size)
        assertEquals("你好，请问在吗", messages[0].content)
        assertEquals("在的，请讲", messages[1].content)
    }

    @Test
    fun `excludes non-clickable chip strip above input`() {
        // 按钮文字可能落在可点击容器的子节点上(行本身不可点击): ≥3 行并排同样剔除
        val rows = mutableListOf<WecomRow>()
        rows.add(row("你好", left = 100, top = 500, right = 500, bottom = 620))
        rows.add(row("收到", left = 100, top = 2040, right = 360, bottom = 2110))
        rows.add(row("好的", left = 380, top = 2040, right = 640, bottom = 2110))
        rows.add(row("稍等", left = 660, top = 2040, right = 920, bottom = 2110))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals(1, messages.size)
        assertEquals("你好", messages[0].content)
    }

    @Test
    fun `keeps two same-top bubbles in bottom zone that are not a strip`() {
        // 守卫: 底部区域仅两行同顶且不可点击 → 不是按钮条, 不能误删
        val rows = mutableListOf<WecomRow>()
        rows.add(row("上午的消息", left = 100, top = 1500, right = 400, bottom = 1610))
        rows.add(row("下午的回复", left = 640, top = 1900, right = 940, bottom = 2010))
        rows.add(row("晚上再聊", left = 100, top = 1900, right = 400, bottom = 2010))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals(3, messages.size)
    }

    @Test
    fun `classifies link and image placeholders`() {
        val rows = mutableListOf<WecomRow>()
        rows.add(row("聊天", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row("详情见 https://example.com/a", left = 100, top = 400, right = 700, bottom = 520))
        rows.add(row("[图片]", left = 100, top = 700, right = 400, bottom = 800))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertEquals("link", messages[0].msgType)
        assertEquals("image", messages[1].msgType)
    }

    @Test
    fun `pure-clock marker before current time anchors today`() {
        val now = java.time.LocalTime.now().minusMinutes(5)
        val marker = String.format("昨天 %02d:%02d", now.hour, now.minute)
        val rows = mutableListOf<WecomRow>()
        rows.add(row("聊天", left = 300, top = 60, right = 780, bottom = 160))
        rows.add(row(marker, left = 400, top = 300, right = 680, bottom = 360))
        rows.add(row("嗨", left = 100, top = 500, right = 400, bottom = 600))
        rows.add(row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280))

        val messages = WecomChatParser.parse(rows, W, H, isGroup = false)
        assertTrue(messages[0].sentAt!!.contains(java.time.LocalDate.now().minusDays(1).toString()))
    }

    // ---------- ScanUnread heuristic ----------

    @Test
    fun `finds unread conversations from numeric badges`() {
        val actions = fakeActions(
            listOf(
                row("消息", left = 30, top = 2260, right = 190, bottom = 2320),
                row("通讯录", left = 900, top = 2260, right = 1060, bottom = 2320),
                row("客户-测试-01", left = 200, top = 500, right = 800, bottom = 620),
                row("2", cls = "android.widget.TextView", left = 940, top = 540, right = 990, bottom = 590),
                row("客户-测试-02", left = 200, top = 800, right = 800, bottom = 920),
            )
        )
        val conversations = WecomScanUnreadOp.findUnreadConversations(actions)
        assertEquals(listOf("客户-测试-01"), conversations)
    }

    // ---------- Navigator: already-in-chat short-circuit ----------

    private fun chatRows(title: String): List<WecomRow> = listOf(
        row(title, left = 300, top = 60, right = 780, bottom = 160),
        row("你好", left = 100, top = 1200, right = 400, bottom = 1300),
        row("发消息", editable = true, left = 100, top = 2150, right = 900, bottom = 2280),
    )

    private fun homeRowsWith(receiver: String): List<WecomRow> = listOf(
        row("消息", left = 30, top = 2260, right = 190, bottom = 2320),
        row("通讯录", left = 900, top = 2260, right = 1060, bottom = 2320),
        row(receiver, left = 200, top = 500, right = 800, bottom = 620),
    )

    /** Records back/tap; `back` moves the fake state from chat page to bare home page. */
    private inner class RecordingActions(initial: List<WecomRow>) : WecomActions {
        var current: List<WecomRow> = initial
        var backCount = 0
        var tapCount = 0

        override fun readRows(): List<WecomRow> = current
        override fun screenW(): Int = W
        override fun screenH(): Int = H
        override fun tap(x: Int, y: Int): Boolean {
            tapCount++
            return true
        }
        override fun back(): Boolean {
            backCount++
            current = listOf(
                row("消息", left = 30, top = 2260, right = 190, bottom = 2320),
                row("通讯录", left = 900, top = 2260, right = 1060, bottom = 2320),
            )
            return true
        }
        override fun home(): Boolean = true
        override fun input(text: String, clear: Boolean): Boolean = true
        override fun startApp(pkg: String): Boolean = true
        override fun foregroundPackage(): String? = WecomSelectors.WECOM_PACKAGE
        override fun screenshotBase64(): String? = null
    }

    @Test
    fun `gotoChat short-circuits when target chat already open`() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        WecomPace.pacingEnabled = false
        val actions = RecordingActions(chatRows("客户-测试-01"))
        val nav = WecomNavigator(actions, testSelectors())
        assertEquals(null, nav.gotoChat("客户-测试-01", isGroup = false))
        assertEquals(0, actions.backCount)
        assertEquals(0, actions.tapCount)
    }

    @Test
    fun `gotoChat does not short-circuit on a different chat and resets home`() {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        WecomPace.pacingEnabled = false
        val actions = RecordingActions(chatRows("别的会话"))
        val nav = WecomNavigator(actions, testSelectors())
        // 目标行不在 fake 的首页列表, 测试锚点也无 searchEntry → 搜索兜底报 SEARCH_ENTRY_NOT_FOUND;
        // 关键断言: 必须先 back 退出原会话(未短路)。
        val error = nav.gotoChat("客户-测试-01", isGroup = false)
        assertEquals("SEARCH_ENTRY_NOT_FOUND", error)
        assertTrue(actions.backCount >= 1)
    }

    @After
    fun restorePacing() {
        WecomPace.pacingEnabled = true
    }

    // ---------- helpers ----------

    private fun fakeActions(rows: List<WecomRow>): WecomActions = object : WecomActions {
        override fun readRows(): List<WecomRow> = rows
        override fun screenW(): Int = W
        override fun screenH(): Int = H
        override fun tap(x: Int, y: Int): Boolean = true
        override fun back(): Boolean = true
        override fun home(): Boolean = true
        override fun input(text: String, clear: Boolean): Boolean = true
        override fun startApp(pkg: String): Boolean = true
        override fun foregroundPackage(): String? = WecomSelectors.WECOM_PACKAGE
        override fun screenshotBase64(): String? = null
    }

    private fun testSelectors(): WecomSelectors {
        val json = org.json.JSONObject(
            """
            {"version": 1, "anchors": {
                "tabMessages": {"text": "消息"},
                "tabContacts": {"text": "通讯录"},
                "chatInput": {"textContains": "发消息", "editable": true},
                "chatInputFocused": {"editable": true, "region": {"top": 0.75, "bottom": 1.0}, "pick": "last"},
                "sendMsgButton": {"text": "发消息", "clickable": true}
            }}
            """.trimIndent()
        )
        return WecomSelectors.parse(json)
    }
}
