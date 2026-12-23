// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.network

import java.util.Locale

/** 解析并校验后的 `wifi connect` 请求；密码不会出现在 toString/日志里。 */
data class WifiConnectRequest(
    val ssid: String,
    val password: String?,
    val timeoutSeconds: Int
) {
    override fun toString(): String =
        "WifiConnectRequest(ssid=$ssid, password=${if (password == null) "none" else "***"}, " +
            "timeoutSeconds=$timeoutSeconds)"
}

/** WiFi 命令失败原因：同时提供稳定 code 与中文说明，便于脚本判断和单测映射。 */
enum class WifiFailureReason(val code: String, val message: String) {
    PERMISSION_DENIED(
        "permission_denied",
        "缺少 WiFi 权限（需要精确位置权限；Android 13+ 还需要附近设备/WiFi 权限，且定位服务需开启）"
    ),
    LOCATION_DISABLED(
        "location_disabled",
        "系统定位服务未开启；WiFi 扫描需要开启定位"
    ),
    WIFI_DISABLED(
        "wifi_disabled",
        "系统 WiFi 已关闭；请先开启 WiFi"
    ),
    REQUEST_REJECTED(
        "request_rejected",
        "系统拒绝了 WiFi 连接请求"
    ),
    UNAVAILABLE(
        "unavailable",
        "无法连接指定 WiFi（热点不存在、密码错误或用户拒绝系统确认框）"
    ),
    TIMEOUT(
        "timeout",
        "等待 WiFi 连接超时（如弹出系统 WiFi 确认框，需要用户点击确认）"
    ),
    INTERNAL(
        "internal_error",
        "WiFi 服务不可用或内部错误"
    ),
    SCAN_FAILED(
        "scan_failed",
        "系统拒绝发起 WiFi 扫描（可能被扫描限流）且无可用缓存结果"
    ),
    SCAN_TIMEOUT(
        "scan_timeout",
        "等待 WiFi 扫描完成超时（可能被系统扫描限流）"
    ),
    DISCONNECT_UNSUPPORTED(
        "disconnect_unsupported",
        "未持有本 App 发起的 WiFi 连接；Android 10+ 非系统应用无法断开系统已保存的 WiFi"
    )
}

sealed interface WifiConnectOutcome {
    data class Connected(val ssid: String) : WifiConnectOutcome
    data class Failed(
        val reason: WifiFailureReason,
        val detail: String = ""
    ) : WifiConnectOutcome
}

sealed interface WifiScanOutcome {
    data class Scanned(
        val networks: List<WifiNetworkInfo>,
        val fresh: Boolean
    ) : WifiScanOutcome

    data class Failed(
        val reason: WifiFailureReason,
        val detail: String = ""
    ) : WifiScanOutcome
}

sealed interface WifiDisconnectOutcome {
    data class Released(
        val ssid: String,
        val wasConnected: Boolean
    ) : WifiDisconnectOutcome

    data class Failed(
        val reason: WifiFailureReason,
        val detail: String = ""
    ) : WifiDisconnectOutcome
}

/** 扫描到的一个 WiFi 网络。 */
data class WifiNetworkInfo(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val level: Int,
    val security: String,
    val frequency: Int
)

/** ScanResult.capabilities 到安全类型的纯映射。 */
object WifiNetworkSecurity {
    fun classify(capabilities: String): String {
        val cap = capabilities.uppercase(Locale.ROOT)
        val types = mutableListOf<String>()
        if ("WPA3" in cap || "SAE" in cap) types += "WPA3"
        if ("WPA2" in cap || ("RSN" in cap && "WPA3" !in cap)) types += "WPA2"
        if ("WPA-" in cap) types += "WPA"
        if ("WEP" in cap) types += "WEP"
        return if (types.isEmpty()) "OPEN" else types.joinToString("/")
    }
}

/** 扫描结果纯整理：过滤空 SSID、同名保留最强信号、按 RSSI 降序。 */
object WifiScanFormatter {
    fun prepare(raw: List<WifiNetworkInfo>): List<WifiNetworkInfo> =
        raw.filter { it.ssid.isNotBlank() }
            .groupBy { it.ssid }
            .mapNotNull { (_, candidates) ->
                candidates.maxWithOrNull(
                    compareBy<WifiNetworkInfo> { it.rssi }.thenBy { it.security }
                )
            }
            .sortedWith(compareByDescending<WifiNetworkInfo> { it.rssi }.thenBy { it.ssid })

    /** 扫描是否产出了比扫描前更新的结果（用 ScanResult.timestamp 判断，不依赖系统广播）。 */
    fun hasFreshResults(beforeMaxTimestamp: Long, timestamps: List<Long>): Boolean {
        val after = timestamps.maxOrNull() ?: return false
        return after > 0L && after > beforeMaxTimestamp
    }
}

/** `wifi status` 的快照：系统信息 + 本 App 发起的连接请求状态。 */
data class WifiStatusSnapshot(
    val wifiEnabled: Boolean,
    val permissionGranted: Boolean,
    val systemSsid: String? = null,
    val systemState: String = "unknown",
    val requestSsid: String? = null,
    val requestState: String = "idle"
)

/** `wifi status` 展示规则（纯逻辑，便于单测）。 */
object WifiStatusFormatter {

    fun resolveConnected(snapshot: WifiStatusSnapshot): Boolean =
        snapshot.wifiEnabled &&
            (snapshot.systemState == "connected" || snapshot.requestState == "connected")

    fun resolveSsid(snapshot: WifiStatusSnapshot): String? {
        if (!snapshot.wifiEnabled) return null
        snapshot.requestSsid?.takeIf {
            it.isNotBlank() && snapshot.requestState == "connected"
        }?.let { return it }
        return snapshot.systemSsid?.takeIf {
            it.isNotBlank() && snapshot.systemState == "connected"
        }
    }

    fun resolveState(snapshot: WifiStatusSnapshot): String = when {
        !snapshot.wifiEnabled -> "disabled"
        snapshot.requestState == "connected" -> "connected"
        snapshot.systemState == "connected" -> "connected"
        snapshot.requestState == "connecting" -> "connecting"
        snapshot.systemState.isNotBlank() && snapshot.systemState != "unknown" ->
            snapshot.systemState
        snapshot.permissionGranted -> "disconnected"
        else -> "unknown"
    }

    fun quote(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
        append('"')
    }

    fun format(snapshot: WifiStatusSnapshot): String = buildString {
        append("wifi=").append(if (snapshot.wifiEnabled) "on" else "off")
        append(" connected=").append(if (resolveConnected(snapshot)) 1 else 0)
        append(" state=").append(resolveState(snapshot))
        append(" ssid=").append(quote(resolveSsid(snapshot).orEmpty()))
        append(" permission=").append(if (snapshot.permissionGranted) "ok" else "missing")
        if (!snapshot.requestSsid.isNullOrBlank()) {
            append(" request_state=").append(snapshot.requestState)
            append(" request_ssid=").append(quote(snapshot.requestSsid))
        }
    }
}
