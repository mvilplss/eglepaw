package com.eglepaw.app.wecom

/**
 * Plain-data snapshot of one accessibility node, stripped of android types so
 * page detection and chat parsing stay pure-Kotlin and JVM-unit-testable.
 *
 * Coordinates are absolute screen pixels captured at read time.
 */
data class WecomRow(
    val text: String = "",
    val desc: String = "",
    val className: String = "",
    val viewId: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val cx: Int get() = (left + right) / 2
    val cy: Int get() = (top + bottom) / 2
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val display: String get() = if (text.isNotEmpty()) text else desc
}

/** WeCom page classification, mirroring the wxpaw2/manual page IDs. */
enum class WecomPage {
    HOME_MSG,
    HOME_OTHER,
    CHAT,
    SEARCH,
    CONTACT_DETAIL,
    OTHER,
}

data class WecomVerdict(
    val page: WecomPage,
    val target: String? = null,
)

/** One parsed chat bubble. */
data class WecomMessage(
    val direction: String,
    val sender: String,
    val content: String,
    val msgType: String,
    val sentAt: String?,
    val timePrecision: String,
)

/** Terminal status of an op execution, mirroring back-paw's three-state closure. */
enum class WecomOpStatus { SENT, NOT_SENT, UNVERIFIED }

/** Result payload carried on the `wecom.op_result` event. */
data class WecomOpResult(
    val taskId: String,
    val opType: String,
    val status: WecomOpStatus,
    val error: String? = null,
    val screenshotBase64: String? = null,
    val messages: List<WecomMessage> = emptyList(),
    val extra: Map<String, String> = emptyMap(),
    val timeCostMs: Long = 0,
)
