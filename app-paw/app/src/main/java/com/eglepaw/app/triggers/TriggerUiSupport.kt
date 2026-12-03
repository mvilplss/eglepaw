package com.eglepaw.app.triggers

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TriggerUiSupport {
    private val timestampFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    fun sourceLabel(source: TriggerSource): String {
        return when (source) {
            TriggerSource.TIME_DELAY -> "延迟后"
            TriggerSource.TIME_ABSOLUTE -> "指定时间"
            TriggerSource.TIME_DAILY -> "每天重复"
            TriggerSource.TIME_WEEKLY -> "每周选定日重复"
            TriggerSource.NOTIFICATION_POSTED -> "通知出现"
            TriggerSource.NOTIFICATION_REMOVED -> "通知消失"
            TriggerSource.APP_ENTERED -> "应用进入前台"
            TriggerSource.APP_EXITED -> "应用退出前台"
            TriggerSource.BATTERY_LOW -> "电量低"
            TriggerSource.BATTERY_OKAY -> "电量恢复正常"
            TriggerSource.BATTERY_LEVEL_CHANGED -> "电量阈值"
            TriggerSource.POWER_CONNECTED -> "开始充电"
            TriggerSource.POWER_DISCONNECTED -> "停止充电"
            TriggerSource.USER_PRESENT -> "设备解锁"
            TriggerSource.NETWORK_CONNECTED -> "网络已连接"
            TriggerSource.NETWORK_TYPE_CHANGED -> "网络类型变化"
            TriggerSource.SMS_RECEIVED -> "收到短信"
        }
    }

    fun sourceDescription(source: TriggerSource): String {
        return when (source) {
            TriggerSource.TIME_DELAY -> "在所选延迟时间过后运行一次。"
            TriggerSource.TIME_ABSOLUTE -> "在所选日期和时间运行一次。"
            TriggerSource.TIME_DAILY -> "每天在所选时间运行。"
            TriggerSource.TIME_WEEKLY -> "在选定的星期几于所选时间运行。"
            TriggerSource.NOTIFICATION_POSTED -> "出现匹配的通知时运行。"
            TriggerSource.NOTIFICATION_REMOVED -> "匹配的通知被移除或消失时运行。"
            TriggerSource.APP_ENTERED -> "所选应用进入前台时运行。"
            TriggerSource.APP_EXITED -> "所选应用退出前台时运行。"
            TriggerSource.BATTERY_LOW -> "Android 报告电量低时运行。"
            TriggerSource.BATTERY_OKAY -> "Android 报告电量恢复正常时运行。"
            TriggerSource.BATTERY_LEVEL_CHANGED -> "电量越过所选阈值时运行。"
            TriggerSource.POWER_CONNECTED -> "开始充电时运行。"
            TriggerSource.POWER_DISCONNECTED -> "停止充电时运行。"
            TriggerSource.USER_PRESENT -> "设备解锁且用户活跃时运行。"
            TriggerSource.NETWORK_CONNECTED -> "设备获得网络连接时运行。"
            TriggerSource.NETWORK_TYPE_CHANGED -> "连接类型变化时运行，例如从 Wi-Fi 切换到移动网络。"
            TriggerSource.SMS_RECEIVED -> "收到匹配的短信时运行。"
        }
    }

    fun matchModeLabel(mode: TriggerStringMatchMode): String {
        return when (mode) {
            TriggerStringMatchMode.CONTAINS -> "包含"
            TriggerStringMatchMode.REGEX -> "正则表达式"
        }
    }

    fun thresholdComparisonLabel(comparison: TriggerThresholdComparison): String {
        return when (comparison) {
            TriggerThresholdComparison.AT_OR_BELOW -> "低于等于"
            TriggerThresholdComparison.AT_OR_ABOVE -> "高于等于"
        }
    }

    fun networkTypeLabel(type: TriggerNetworkType?): String {
        return when (type) {
            null -> "任意"
            TriggerNetworkType.NONE -> "无网络"
            TriggerNetworkType.WIFI -> "Wi-Fi"
            TriggerNetworkType.CELLULAR -> "移动网络"
            TriggerNetworkType.ETHERNET -> "以太网"
            TriggerNetworkType.OTHER -> "其他"
        }
    }

    fun dispositionLabel(disposition: TriggerRunDisposition): String {
        return when (disposition) {
            TriggerRunDisposition.MATCHED -> "已匹配"
            TriggerRunDisposition.LAUNCHED -> "已启动"
            TriggerRunDisposition.SKIPPED_BUSY -> "跳过（任务忙）"
            TriggerRunDisposition.BUFFERED -> "已缓冲"
            TriggerRunDisposition.DEBOUNCED -> "已去抖"
            TriggerRunDisposition.PERMISSION_MISSING -> "缺少权限"
            TriggerRunDisposition.LAUNCH_FAILED -> "启动失败"
            TriggerRunDisposition.RULE_DISABLED -> "规则已禁用"
            TriggerRunDisposition.TEST_LAUNCHED -> "测试已启动"
        }
    }

    fun summary(rule: TriggerRule, context: Context? = null): String {
        return buildList {
            add(sourceLabel(rule.source))
            rule.packageName?.takeIf { it.isNotBlank() }?.let { pkg ->
                val label = resolveAppLabel(context, pkg)
                add(if (label != null) "应用=$label" else "包名=$pkg")
            }
            rule.titleFilter?.takeIf { it.isNotBlank() }?.let { add("标题=$it") }
            rule.textFilter?.takeIf { it.isNotBlank() }?.let { add("文本=$it") }
            rule.networkType?.let { add("网络=${networkTypeLabel(it)}") }
            rule.thresholdValue?.let {
                add(
                    "阈值 ${thresholdComparisonLabel(rule.thresholdComparison)} $it",
                )
            }
            rule.phoneNumberFilter?.takeIf { it.isNotBlank() }?.let { add("号码=$it") }
            rule.delayMinutes?.let { add("延迟=${it}分钟") }
            if (rule.source == TriggerSource.TIME_ABSOLUTE) {
                rule.absoluteTimeMillis?.let { add("时间=${formatTimestamp(it)}") }
            }
            if (rule.source == TriggerSource.TIME_DAILY || rule.source == TriggerSource.TIME_WEEKLY) {
                val hour = rule.dailyHour ?: 0
                val minute = rule.dailyMinute ?: 0
                add(String.format(Locale.US, "%02d:%02d", hour, minute))
                if (rule.source == TriggerSource.TIME_WEEKLY) {
                    val labels = rule.resolvedWeeklyDaysOfWeek()
                        .mapNotNull { dayOfWeekLabel(it) }
                    if (labels.isNotEmpty()) {
                        add(labels.joinToString("、"))
                    }
                }
            }
        }.joinToString(" · ")
    }

    fun formatTimestamp(timestampMs: Long): String {
        return timestampFormatter.format(Date(timestampMs))
    }

    fun dayOfWeekEntries(): List<Pair<String, Int>> {
        return listOf(
            "周日" to java.util.Calendar.SUNDAY,
            "周一" to java.util.Calendar.MONDAY,
            "周二" to java.util.Calendar.TUESDAY,
            "周三" to java.util.Calendar.WEDNESDAY,
            "周四" to java.util.Calendar.THURSDAY,
            "周五" to java.util.Calendar.FRIDAY,
            "周六" to java.util.Calendar.SATURDAY,
        )
    }

    fun dayOfWeekLabel(dayOfWeek: Int): String? {
        return dayOfWeekEntries().firstOrNull { it.second == dayOfWeek }?.first
    }

    fun resolveAppLabel(context: Context?, packageName: String?): String? {
        if (context == null || packageName.isNullOrBlank()) return null
        return try {
            val pm = context.packageManager
            val appInfo = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, android.content.pm.PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            null
        }
    }
}
