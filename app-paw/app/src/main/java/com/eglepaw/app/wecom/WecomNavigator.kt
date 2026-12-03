package com.eglepaw.app.wecom

import com.eglepaw.app.service.GestureController

/**
 * Deterministic navigation state machine (iron rule: judge the page before
 * acting; verify after every step; fail fast with an error code).
 *
 * Error-code contract mirrors back-paw:
 *  - null                → success
 *  - "WECOM_NOT_FOREGROUND" / "CANNOT_BACK_TO_HOME" / "SEARCH_ENTRY_NOT_FOUND"
 *  - "SEARCH_TAB_NOT_FOUND" / "RECEIVER_NOT_FOUND" / "NAVIGATE_CHAT_FAILED"
 */
class WecomNavigator(
    private val actions: WecomActions,
    private val selectors: WecomSelectors,
) {

    /** Bring WeCom to the foreground; falls back to launcher-icon hunting. */
    fun ensureWecom(maxRounds: Int = 3): Boolean {
        for (round in 0 until maxRounds) {
            if (isWecomForeground()) return true
            actions.startApp(WecomSelectors.WECOM_PACKAGE)
            if (waitForeground(8)) return true
            actions.home()
            WecomPace.sleep(1000)
            // Launcher icon fallback: swipe through desktop pages, tap "企业微信".
            for (page in 0 until 4) {
                val icon = actions.readRows().firstOrNull { it.display == "企业微信" }
                if (icon != null) {
                    WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
                    actions.tap(icon.cx, icon.cy)
                    if (waitForeground(6)) return true
                    actions.home()
                    WecomPace.sleep(1000)
                }
                WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
                val w = actions.screenW()
                val h = actions.screenH()
                if (w > 0 && h > 0) {
                    // Horizontal page flip across the launcher desktop (拟人轻扫).
                    humanSwipe(w - 130, h / 2, 130, h / 2, flick = true)
                }
                WecomPace.sleep(1500)
            }
        }
        return false
    }

    private fun isWecomForeground(): Boolean =
        actions.foregroundPackage() == WecomSelectors.WECOM_PACKAGE

    private fun waitForeground(timeoutSec: Int): Boolean {
        // 500ms 粒度轮询: 应用起来后尽快察觉; 总超时仍为 timeoutSec 秒
        repeat(timeoutSec * 2) {
            if (isWecomForeground()) return true
            WecomPace.sleep(500)
        }
        return isWecomForeground()
    }

    /** Deterministic reset to the message home page. */
    fun gotoMessage(): Boolean {
        if (!ensureWecom()) return false
        repeat(5) {
            val v = verdict()
            when (v.page) {
                WecomPage.HOME_MSG -> return true
                WecomPage.HOME_OTHER -> {
                    WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
                    tapAnchor("tabMessages")
                }
                else -> {
                    if (!isWecomForeground() && !ensureWecom()) return false
                    WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
                    actions.back()
                }
            }
            WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
        }
        return verdict().page == WecomPage.HOME_MSG
    }

    /**
     * Enter the chat page of [receiver] (remark name / group name, exact match).
     * Fast path taps the conversation row when visible; otherwise falls back to
     * the search flow. Returns null on success, error code otherwise.
     */
    fun gotoChat(receiver: String, isGroup: Boolean): String? {
        // 优化: 已站在目标会话页(顶栏名与 receiver 全等) → 跳过"退回首页再进入"的往返, 直接就位。
        // 发送后键盘收起动画会让页面判定短暂失真(瞬态 OTHER), 故最多 ~1.6s 就位确认而非只采样一次;
        // 一旦明确判定在其他页面(首页/别的会话/搜索)立即停止等待, 走原有切换路径。
        for (attempt in 0 until 4) {
            val here = verdict()
            if (here.page == WecomPage.CHAT && here.target == receiver) {
                WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
                return null
            }
            if (here.page != WecomPage.OTHER) break
            // OTHER 只可能来自"键盘收起动画失真"(必在企微前台);
            // 不在企微前台(如桌面)时等待无意义, 直接跳出
            if (!isWecomForeground()) break
            WecomPace.sleep(400)
        }
        // 需要真正切换会话 → 切换前先有拟人间歇(连续操作不机器连击)。
        WecomPace.think(WecomHumanizer.ThinkProfile.SWITCH_CHAT)
        if (!gotoMessage()) return "CANNOT_BACK_TO_HOME"

        // 老手行为: 约 1/5 概率先轻扫浏览一下列表再点(不影响确定性, 找不到走搜索兜底)。
        maybeBrowseList()

        // Fast path: conversation visible in the recent list.
        val w = actions.screenW()
        val h = actions.screenH()
        val recent = actions.readRows().firstOrNull {
            it.display == receiver &&
                it.cy in (h * 0.16).toInt()..(h * 0.88).toInt() &&
                it.cx < w / 2 + w / 4
        }
        if (recent != null) {
            WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
            actions.tap(recent.cx, recent.cy)
            WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
            if (settleInChat(receiver)) return null
            // Fast path landed somewhere unexpected — reset before searching.
            if (!gotoMessage()) return "CANNOT_BACK_TO_HOME"
        }

        // Search path.
        val searchEntry = selectors.find(actions.readRows(), "searchEntry", w, h)
            ?: return "SEARCH_ENTRY_NOT_FOUND"
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        actions.tap(searchEntry.cx, searchEntry.cy)
        if (!waitFor(WecomPage.SEARCH, 4000)) return "SEARCH_ENTRY_NOT_FOUND"

        val input = selectors.find(actions.readRows(), "searchInput", w, h)
            ?: return "SEARCH_ENTRY_NOT_FOUND"
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        actions.tap(input.cx, input.cy)
        WecomPace.sleep(800)
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        if (!actions.input(receiver)) return "SEARCH_INPUT_FAILED"
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)

        val tabName = if (isGroup) "searchTabGroups" else "searchTabContacts"
        val tab = selectors.find(actions.readRows(), tabName, w, h)
        if (tab == null) return "SEARCH_TAB_NOT_FOUND"
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        actions.tap(tab.cx, tab.cy)
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)

        // Exact result match — prefer rejecting over sending to the wrong target.
        val hit = actions.readRows().firstOrNull {
            it.display == receiver &&
                it.cy in (h * 0.12).toInt()..(h * 0.9).toInt() &&
                !(it.text == "联系人" || it.text == "群聊")
        } ?: run {
            if (selectors.find(actions.readRows(), "noSearchResult", w, h) != null) {
                return "RECEIVER_NOT_FOUND"
            }
            return "RECEIVER_NOT_FOUND"
        }
        WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
        actions.tap(hit.cx, hit.cy)
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
        return if (settleInChat(receiver)) null else "NAVIGATE_CHAT_FAILED"
    }

    /** Handle the "sometimes lands on contact detail" branch, then confirm CHAT. */
    private fun settleInChat(receiver: String): Boolean {
        repeat(2) {
            val v = verdict()
            if (v.page == WecomPage.CHAT) return true
            if (v.page == WecomPage.CONTACT_DETAIL) {
                val btn = selectors.find(actions.readRows(), "sendMsgButton", actions.screenW(), actions.screenH())
                if (btn != null) {
                    WecomPace.think(WecomHumanizer.ThinkProfile.BEFORE_TAP)
                    actions.tap(btn.cx, btn.cy)
                    WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
                } else {
                    actions.back()
                    WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
                }
            } else {
                WecomPace.sleep(600)
            }
        }
        val v = verdict()
        return v.page == WecomPage.CHAT
    }

    /**
     * 老手习惯: 约 1/5 概率在会话列表上先做一次小幅拖动浏览(100~160px),
     * 模拟"扫一眼列表"再定位目标; 目标被扫出屏幕则自然落入搜索兜底。
     */
    private fun maybeBrowseList() {
        if (kotlin.random.Random.nextDouble() >= 0.2) return
        val w = actions.screenW()
        val h = actions.screenH()
        if (w <= 0 || h <= 0) return
        val scrollPx = 100 + kotlin.random.Random.nextInt(61)
        val midX = w / 2
        val y0 = (h * 0.62).toInt()
        humanSwipe(midX, y0, midX, y0 - scrollPx, flick = false)
        WecomPace.think(WecomHumanizer.ThinkProfile.PAGE_SCAN)
    }

    /** 弧线变速滑动(拟人), 经 [WecomHumanizer.swipePlan] 生成参数。 */
    private fun humanSwipe(startX: Int, startY: Int, endX: Int, endY: Int, flick: Boolean) {
        val plan = WecomHumanizer.swipePlan(
            random = kotlin.random.Random,
            startX = startX, startY = startY, endX = endX, endY = endY, flick = flick,
        )
        GestureController.swipeWaypoints(plan.points, plan.segmentMs)
    }

    fun waitFor(page: WecomPage, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (verdict().page == page) return true
            WecomPace.sleep(300)
        }
        return verdict().page == page
    }

    private fun verdict(): WecomVerdict = WecomPageDetector.detect(
        actions.readRows(),
        selectors,
        actions.foregroundPackage(),
        actions.screenW(),
        actions.screenH(),
    )

    private fun tapAnchor(name: String): Boolean {
        val row = selectors.find(actions.readRows(), name, actions.screenW(), actions.screenH())
        return if (row != null) actions.tap(row.cx, row.cy) else false
    }
}
