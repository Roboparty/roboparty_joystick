// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android WiFi 自动化执行器（App 进程内单例，保持连接直到切换/失败/进程退出）。
 *
 * 平台限制（Android 10+ / targetSdk 34，非系统、非 root 应用）：
 * - 连接使用 `WifiNetworkSpecifier` + `ConnectivityManager.requestNetwork`，系统会弹出
 *   一次确认框要求用户确认（或选择匹配热点），无法完全绕过；确认后通过
 *   [ConnectivityManager.bindProcessToNetwork] 让本 App 走该网络。
 * - 仅支持开放网络与 WPA/WPA2/WPA3-PSK 密码（当前通过 setWpa2Passphrase 下发；
 *   WPA3-only 热点可能需要改为 setWpa3Passphrase）；不支持企业网/WEP。
 * - `wifi disconnect` 只能释放本 App 持有的 NetworkRequest（并解绑进程默认网络）；
 *   非系统应用无法断开系统设置中保存的普通 WiFi。
 * - 扫描使用 `WifiManager.startScan()` 触发，再在后台线程轮询 `WifiManager.scanResults`
 *   的 `ScanResult.timestamp` 判断是否有新结果（不依赖 `SCAN_RESULTS_AVAILABLE_ACTION`
 *   广播回调跑在主线程）；需要精确位置权限与开启定位服务，Android 13+ 还需附近 WiFi/
 *   设备权限。系统可能对扫描限流。
 */
@Singleton
class WifiConnector @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private data class ActiveRequest(
        val id: Long,
        val ssid: String,
        val callback: ConnectivityManager.NetworkCallback,
        var network: Network? = null,
        var state: String = "connecting"
    )

    private val lock = Any()
    private var nextRequestId = 0L
    private var active: ActiveRequest? = null
    private var lastRequestSsid: String? = null
    private var lastRequestState: String = "idle"

    fun connect(request: WifiConnectRequest): WifiConnectOutcome {
        val cm = connectivityManager()
            ?: return WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, "ConnectivityManager 不可用")
        val wifiManager = wifiManager()
            ?: return WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, "WifiManager 不可用")
        if (!hasWifiPermission()) {
            return WifiConnectOutcome.Failed(
                WifiFailureReason.PERMISSION_DENIED,
                "缺少精确位置权限或附近 WiFi/设备权限；请先在 App 网络设置中授权"
            )
        }
        if (!isWifiEnabled(wifiManager)) {
            return WifiConnectOutcome.Failed(WifiFailureReason.WIFI_DISABLED)
        }
        val specifier = try {
            WifiNetworkSpecifier.Builder()
                .setSsid(request.ssid)
                .apply {
                    request.password?.let { setWpa2Passphrase(it) }
                }
                .build()
        } catch (e: IllegalArgumentException) {
            return WifiConnectOutcome.Failed(
                WifiFailureReason.REQUEST_REJECTED,
                "系统不接受该 SSID/密码格式：${e.message.orEmpty()}"
            )
        } catch (e: IllegalStateException) {
            return WifiConnectOutcome.Failed(
                WifiFailureReason.REQUEST_REJECTED,
                "系统不接受该 WiFi 请求：${e.message.orEmpty()}"
            )
        }
        val networkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val previous = synchronized(lock) {
            val prev = active
            active = null
            prev
        }
        previous?.let { release(cm, it) }

        val result = CompletableFuture<WifiConnectOutcome>()
        val requestId: Long
        synchronized(lock) {
            nextRequestId += 1
            requestId = nextRequestId
            lastRequestSsid = request.ssid
            lastRequestState = "connecting"
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val accepted = synchronized(lock) {
                    val current = active
                    if (current == null || current.id != requestId) {
                        false
                    } else {
                        current.network = network
                        current.state = "connected"
                        lastRequestSsid = current.ssid
                        lastRequestState = "connected"
                        true
                    }
                }
                if (!accepted) return
                try {
                    cm.bindProcessToNetwork(network)
                } catch (e: Exception) {
                    Log.w(TAG, "bindProcessToNetwork failed: ${e.message}")
                }
                result.complete(WifiConnectOutcome.Connected(request.ssid))
            }

            override fun onUnavailable() {
                val accepted = synchronized(lock) {
                    val current = active
                    if (current == null || current.id != requestId) {
                        false
                    } else {
                        active = null
                        lastRequestSsid = current.ssid
                        lastRequestState = "unavailable"
                        true
                    }
                }
                if (!accepted) return
                unregisterQuietly(cm, this)
                result.complete(
                    WifiConnectOutcome.Failed(
                        WifiFailureReason.UNAVAILABLE,
                        "系统未确认或未找到该 WiFi（可检查 SSID/密码或系统确认框）"
                    )
                )
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    val current = active
                    if (current != null && current.id == requestId && current.network == network) {
                        current.network = null
                        current.state = "disconnected"
                        lastRequestState = "disconnected"
                    }
                }
            }
        }

        synchronized(lock) {
            active = ActiveRequest(requestId, request.ssid, callback)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cm.bindProcessToNetwork(null)
            }
            cm.requestNetwork(networkRequest, callback)
            Log.i(TAG, "wifi connect requested ssid=\"${request.ssid}\" timeout=${request.timeoutSeconds}s")
        } catch (e: SecurityException) {
            clearActive(requestId)
            unregisterQuietly(cm, callback)
            return WifiConnectOutcome.Failed(
                WifiFailureReason.PERMISSION_DENIED,
                "系统拒绝 WiFi 请求权限：${e.message.orEmpty()}"
            )
        } catch (e: Exception) {
            clearActive(requestId)
            unregisterQuietly(cm, callback)
            return WifiConnectOutcome.Failed(
                WifiFailureReason.REQUEST_REJECTED,
                "系统拒绝 WiFi 连接请求：${e.message.orEmpty()}"
            )
        }

        return try {
            result.get(request.timeoutSeconds.toLong(), TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            val timedOut = synchronized(lock) {
                val current = active
                if (current != null && current.id == requestId) {
                    active = null
                    lastRequestSsid = current.ssid
                    lastRequestState = "timeout"
                    true
                } else {
                    false
                }
            }
            if (timedOut) {
                unregisterQuietly(cm, callback)
                try {
                    cm.bindProcessToNetwork(null)
                } catch (_: Exception) {
                }
                WifiConnectOutcome.Failed(
                    WifiFailureReason.TIMEOUT,
                    "等待系统确认/连接超时（timeout=${request.timeoutSeconds}s；" +
                        "如弹出系统 WiFi 确认框请先确认）"
                )
            } else {
                result.getNow(
                    WifiConnectOutcome.Failed(WifiFailureReason.TIMEOUT, "连接结果超时")
                )
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            clearActive(requestId)
            unregisterQuietly(cm, callback)
            WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, "连接被中断")
        } catch (e: Exception) {
            clearActive(requestId)
            unregisterQuietly(cm, callback)
            WifiConnectOutcome.Failed(WifiFailureReason.INTERNAL, e.message ?: "连接失败")
        }
    }

    fun scan(timeoutSeconds: Int): WifiScanOutcome {
        val wifiManager = wifiManager()
            ?: return WifiScanOutcome.Failed(WifiFailureReason.INTERNAL, "WifiManager 不可用")
        if (!hasScanPermission()) {
            return WifiScanOutcome.Failed(
                WifiFailureReason.PERMISSION_DENIED,
                "缺少精确位置权限或附近 WiFi/设备权限；请先在 App 网络设置中授权"
            )
        }
        if (!isLocationEnabled()) {
            return WifiScanOutcome.Failed(WifiFailureReason.LOCATION_DISABLED)
        }
        if (!isWifiEnabled(wifiManager)) {
            return WifiScanOutcome.Failed(WifiFailureReason.WIFI_DISABLED)
        }

        val beforeTimestamps = try {
            readScanResults(wifiManager).map { it.timestamp }
        } catch (e: SecurityException) {
            return WifiScanOutcome.Failed(
                WifiFailureReason.PERMISSION_DENIED,
                "读取扫描结果缺少权限：${e.message.orEmpty()}"
            )
        }
        val beforeMax = beforeTimestamps.maxOrNull() ?: 0L

        val started = try {
            @Suppress("DEPRECATION")
            wifiManager.startScan()
        } catch (e: SecurityException) {
            return WifiScanOutcome.Failed(
                WifiFailureReason.PERMISSION_DENIED,
                "系统拒绝扫描权限：${e.message.orEmpty()}"
            )
        } catch (e: Exception) {
            return WifiScanOutcome.Failed(
                WifiFailureReason.SCAN_FAILED,
                "发起 WiFi 扫描失败：${e.message.orEmpty()}"
            )
        }

        val deadline = SystemClock.elapsedRealtime() + timeoutSeconds * 1000L
        if (!started) {
            // 无法发起新扫描（常见于系统扫描限流）：按既有语义回退旧缓存。
            val raw = try {
                readScanResults(wifiManager)
            } catch (e: SecurityException) {
                return WifiScanOutcome.Failed(
                    WifiFailureReason.PERMISSION_DENIED,
                    "读取扫描结果缺少权限：${e.message.orEmpty()}"
                )
            }
            val networks = toNetworks(raw)
            if (networks.isEmpty()) {
                return WifiScanOutcome.Failed(
                    WifiFailureReason.SCAN_FAILED,
                    "系统拒绝发起扫描（可能被限流）且无缓存结果"
                )
            }
            Log.i(TAG, "wifi scan done fresh=false count=${networks.size}")
            return WifiScanOutcome.Scanned(networks, fresh = false)
        }

        // 扫描完成通知在部分 ROM/绑定广播限制下不可靠，直接在 IO 线程轮询
        // ScanResult.timestamp 是否更新，避免依赖主线程广播回调。
        while (true) {
            val raw = try {
                readScanResults(wifiManager)
            } catch (e: SecurityException) {
                return WifiScanOutcome.Failed(
                    WifiFailureReason.PERMISSION_DENIED,
                    "读取扫描结果缺少权限：${e.message.orEmpty()}"
                )
            }
            if (WifiScanFormatter.hasFreshResults(beforeMax, raw.map { it.timestamp })) {
                val networks = toNetworks(raw)
                Log.i(TAG, "wifi scan done fresh=true count=${networks.size}")
                return WifiScanOutcome.Scanned(networks, fresh = true)
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) {
                return WifiScanOutcome.Failed(
                    WifiFailureReason.SCAN_TIMEOUT,
                    "等待 WiFi 扫描完成超时（timeout=${timeoutSeconds}s；可能被系统扫描限流）"
                )
            }
            try {
                Thread.sleep(minOf(SCAN_POLL_INTERVAL_MS, remaining))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return WifiScanOutcome.Failed(
                    WifiFailureReason.SCAN_TIMEOUT,
                    "等待 WiFi 扫描被中断（timeout=${timeoutSeconds}s）"
                )
            }
        }
    }

    fun status(): WifiStatusSnapshot {
        val wifiManager = wifiManager()
        val enabled = try {
            wifiManager?.isWifiEnabled == true
        } catch (_: Exception) {
            false
        }
        val permission = hasStatusPermission()
        var systemSsid: String? = null
        var systemState = if (enabled) "unknown" else "disabled"
        if (enabled && permission && wifiManager != null) {
            try {
                @Suppress("DEPRECATION")
                val info = wifiManager.connectionInfo
                val rawSsid = info?.ssid
                    ?.removeSurrounding("\"")
                    ?.takeIf { it.isNotBlank() && !it.startsWith("<unknown") }
                systemSsid = rawSsid
                val supplicant = info?.supplicantState
                systemState = when {
                    supplicant == SupplicantState.COMPLETED && info.networkId != -1 -> "connected"
                    supplicant == SupplicantState.ASSOCIATING ||
                        supplicant == SupplicantState.ASSOCIATED ||
                        supplicant == SupplicantState.AUTHENTICATING ||
                        supplicant == SupplicantState.FOUR_WAY_HANDSHAKE ||
                        supplicant == SupplicantState.GROUP_HANDSHAKE -> "connecting"
                    else -> "disconnected"
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "read wifi connectionInfo denied: ${e.message}")
            }
        }
        val (requestSsid, requestState) = synchronized(lock) {
            val current = active
            if (current != null) {
                current.ssid to current.state
            } else {
                lastRequestSsid to lastRequestState
            }
        }
        return WifiStatusSnapshot(
            wifiEnabled = enabled,
            permissionGranted = permission,
            systemSsid = systemSsid,
            systemState = systemState,
            requestSsid = requestSsid,
            requestState = requestState
        )
    }

    fun disconnect(): WifiDisconnectOutcome {
        val cm = connectivityManager()
            ?: return WifiDisconnectOutcome.Failed(WifiFailureReason.INTERNAL, "ConnectivityManager 不可用")
        val slot = synchronized(lock) {
            val current = active
            active = null
            if (current != null) {
                lastRequestSsid = null
                lastRequestState = "idle"
            }
            current
        }
        if (slot == null) {
            return WifiDisconnectOutcome.Failed(
                WifiFailureReason.DISCONNECT_UNSUPPORTED,
                "未持有本 App 发起的 WiFi 连接；Android 10+ 非系统应用无法断开系统已保存的 WiFi，" +
                    "请用 wifi connect 建立 App 连接或到系统设置手动断开"
            )
        }
        val wasConnected = slot.state == "connected" && slot.network != null
        unregisterQuietly(cm, slot.callback)
        try {
            cm.bindProcessToNetwork(null)
        } catch (e: Exception) {
            Log.w(TAG, "bindProcessToNetwork(null) failed: ${e.message}")
        }
        Log.i(TAG, "wifi app request released ssid=\"${slot.ssid}\" wasConnected=$wasConnected")
        return WifiDisconnectOutcome.Released(slot.ssid, wasConnected)
    }

    private fun readScanResults(wifiManager: WifiManager): List<android.net.wifi.ScanResult> {
        @Suppress("DEPRECATION")
        return wifiManager.scanResults ?: emptyList()
    }

    private fun toNetworks(raw: List<android.net.wifi.ScanResult>): List<WifiNetworkInfo> =
        WifiScanFormatter.prepare(
            raw.map { result ->
                // ScanResult.level 本身就是 dBm 的 RSSI；level 字段展示 0..4 信号格。
                val rssi = result.level
                WifiNetworkInfo(
                    ssid = result.SSID.orEmpty(),
                    bssid = result.BSSID.orEmpty(),
                    rssi = rssi,
                    level = WifiManager.calculateSignalLevel(rssi, 5),
                    security = WifiNetworkSecurity.classify(result.capabilities.orEmpty()),
                    frequency = result.frequency
                )
            }
        )

    private fun clearActive(requestId: Long) {
        synchronized(lock) {
            val current = active
            if (current != null && current.id == requestId) {
                active = null
                lastRequestSsid = current.ssid
                lastRequestState = "failed"
            }
        }
    }

    private fun release(cm: ConnectivityManager, slot: ActiveRequest) {
        unregisterQuietly(cm, slot.callback)
        try {
            cm.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
    }

    private fun unregisterQuietly(cm: ConnectivityManager, callback: ConnectivityManager.NetworkCallback) {
        try {
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    private fun connectivityManager(): ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    private fun wifiManager(): WifiManager? =
        context.applicationContext.getSystemService(WifiManager::class.java)

    private fun isWifiEnabled(manager: WifiManager): Boolean =
        try {
            manager.isWifiEnabled
        } catch (_: Exception) {
            false
        }

    private fun isLocationEnabled(): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return true
        return try {
            manager.isLocationEnabled
        } catch (_: Exception) {
            true
        }
    }

    private fun hasFineLocation(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNearbyWifi(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasWifiPermission(): Boolean = hasFineLocation() && hasNearbyWifi()

    private fun hasScanPermission(): Boolean = hasFineLocation() && hasNearbyWifi()

    private fun hasStatusPermission(): Boolean = hasFineLocation() && hasNearbyWifi()

    private companion object {
        const val TAG = "WifiConnector"
        const val SCAN_POLL_INTERVAL_MS = 200L
    }
}
