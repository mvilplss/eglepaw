package com.eglepaw.app.wecom

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Selector pack: named anchors describing WeCom controls, loaded from JSON.
 *
 * The pack is *data only* — op flows live in code. The built-in pack ships as
 * an APK asset; `WecomRuntime.pushPack` can hot-swap a newer pack persisted in
 * filesDir so selector drift after a WeCom update is fixable without an APK
 * release.
 */
class WecomSelectors private constructor(
    val version: Int,
    private val anchors: Map<String, JSONObject>,
) {

    companion object {
        const val WECOM_PACKAGE = "com.tencent.wework"
        private const val ASSET_PATH = "wecom_selectors.json"
        private const val PACK_FILE = "wecom_selectors.json"

        fun load(context: Context): WecomSelectors {
            val pushed = File(context.filesDir, PACK_FILE)
            val json = readJson(pushed) ?: readAsset(context) ?: JSONObject()
            return parse(json)
        }

        private fun readJson(file: File): JSONObject? = try {
            if (file.isFile) JSONObject(file.readText()) else null
        } catch (_: Exception) {
            null
        }

        private fun readAsset(context: Context): JSONObject? = try {
            context.assets.open(ASSET_PATH).bufferedReader().use { JSONObject(it.readText()) }
        } catch (_: Exception) {
            null
        }

        /** Public for pack hot-swap via `wecom/pack/push`. */
        fun parse(json: JSONObject): WecomSelectors {
            val anchors = mutableMapOf<String, JSONObject>()
            val arr = json.optJSONObject("anchors")
            arr?.let { obj ->
                for (key in obj.keys()) {
                    anchors[key] = obj.optJSONObject(key) ?: JSONObject()
                }
            }
            return WecomSelectors(json.optInt("version", 1), anchors)
        }
    }

    fun anchor(name: String): JSONObject = anchors[name] ?: JSONObject()

    /**
     * Match rows against an anchor.
     *
     * Anchor fields (all optional, AND-combined):
     *  - text / textContains / textRegex: display-text matchers
     *  - className: class simple-name contains-match
     *  - editable / clickable: boolean flags
     *  - region: {left,top,right,bottom} as fractions of screen size
     *  - pick: "first" (default) | "last" | "centerMost"
     */
    fun find(
        rows: List<WecomRow>,
        name: String,
        screenW: Int,
        screenH: Int,
    ): WecomRow? {
        val a = anchor(name)
        if (a.length() == 0) return null
        val matched = matchAll(rows, a, screenW, screenH)
        return when (a.optString("pick", "first")) {
            "last" -> matched.lastOrNull()
            "centerMost" -> matched.minByOrNull {
                Math.abs(it.cx - screenW / 2) + Math.abs(it.cy - screenH / 2)
            }
            else -> matched.firstOrNull()
        }
    }

    fun matchAll(
        rows: List<WecomRow>,
        anchorName: String,
        screenW: Int,
        screenH: Int,
    ): List<WecomRow> = matchAll(rows, anchor(anchorName), screenW, screenH)

    private fun matchAll(
        rows: List<WecomRow>,
        a: JSONObject,
        screenW: Int,
        screenH: Int,
    ): List<WecomRow> {
        val text = a.optString("text", "")
        val textContains = a.optString("textContains", "")
        val textRegex = a.optString("textRegex", "")
        val className = a.optString("className", "")
        val regex = if (textRegex.isNotEmpty()) runCatching { textRegex.toRegex() }.getOrNull() else null

        val result = rows.filter { row ->
            val display = row.display
            val textOk = when {
                text.isNotEmpty() -> display == text
                textContains.isNotEmpty() -> display.contains(textContains)
                regex != null -> regex.containsMatchIn(display)
                else -> true
            }
            if (!textOk) return@filter false
            if (className.isNotEmpty() &&
                !row.className.contains(className.substringAfterLast('.'))
            ) {
                return@filter false
            }
            if (a.has("editable") && row.editable != a.getBoolean("editable")) return@filter false
            if (a.has("clickable") && row.clickable != a.getBoolean("clickable")) return@filter false

            val region = a.optJSONObject("region")
            if (region != null) {
                val l = (region.optDouble("left", 0.0) * screenW).toInt()
                val t = (region.optDouble("top", 0.0) * screenH).toInt()
                val r = (region.optDouble("right", 1.0) * screenW).toInt()
                val b = (region.optDouble("bottom", 1.0) * screenH).toInt()
                if (row.cx < l || row.cx > r || row.cy < t || row.cy > b) return@filter false
            }
            true
        }
        return result
    }
}
