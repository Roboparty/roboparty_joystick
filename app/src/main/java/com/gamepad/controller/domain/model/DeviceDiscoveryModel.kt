// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.network.WifiConnectOutcome
import com.gamepad.controller.data.network.WifiFailureReason
import com.gamepad.controller.data.network.WifiNetworkInfo

/** 当前真实支持的连接方式：只有 AP 直连（蓝牙未实现，不展示入口）。 */
enum class DiscoveryLink { AP }

/**
 * 扫描到的一个 Wi-Fi 热点候选（真实扫描结果）。
 *
 * 扫描阶段无法确认该热点是否属于机器人：在连接并通过身份校验前只作为候选热点
 * 展示，不冒充已验证机器人名称/记录。
 */
data class DiscoveredAp(
    val ssid: String,
    val rssi: Int,
    val level: Int,
    val security: String,
    val remembered: Boolean = false
) {
    /** 能力清单：只声明 AP，UI 据此隐藏未实现的蓝牙入口。 */
    val supportedLinks: Set<DiscoveryLink> get() = setOf(DiscoveryLink.AP)

    val signalLabel: String
        get() = when {
            rssi >= -55 -> "强"
            rssi >= -70 -> "中"
            else -> "弱"
        }

    val signalBars: Int
        get() = when {
            rssi >= -55 -> 3
            rssi >= -70 -> 2
            else -> 1
        }
}

enum class DiscoveryScreen { LIST, AP_PASSWORD }

enum class DiscoveryScanPhase { IDLE, SCANNING, DONE, EMPTY, ERROR }

object DiscoveryCopy {
    const val PASSWORD_ERROR = "密码错误，请重新输入"
    /** Android WiFi 请求在密码错误/系统确认超时后都只回 timeout，无法再细分。 */
    const val PASSWORD_TIMEOUT_ERROR = "密码错误或连接超时，请重新输入"
    const val CONNECTED_BLOCKED = "当前已连接机器人，请先断开连接"
    const val SAVED_PASSWORD_INVALID = "已保存的密码无效，请重新输入"
    const val WIFI_UNSUPPORTED = "当前设备不支持 Wi-Fi 热点直连"

    // T-02/T-03a 文案：扫描结果只代表候选 Wi-Fi 热点，不冒充已验证机器人。
    const val TITLE = "附近的 Wi-Fi 热点"
    const val AP_TITLE = "连接机器人"
    const val AP_SUBTITLE = "输入机器人热点 Wi-Fi 密码"
    const val TARGET_HOTSPOT_LABEL = "目标热点"
    const val CANDIDATE_NOTICE =
        "扫描结果仅为附近 Wi-Fi 热点候选，连接并通过身份校验后才会确认机器人。"
    const val SCANNING_DESCRIPTION = "正在扫描附近的 Wi-Fi 热点，请稍候…"
    const val EMPTY_TITLE = "暂未发现候选热点"
    const val EMPTY_DESCRIPTION = "请确认机器人已开机并开启热点，再点击下方「重新搜索」"
    const val ERROR_TITLE = "搜索附近热点失败"

    fun scanStatus(phase: DiscoveryScanPhase, count: Int): String = when (phase) {
        DiscoveryScanPhase.IDLE, DiscoveryScanPhase.SCANNING -> "正在扫描附近 Wi-Fi 热点…"
        DiscoveryScanPhase.DONE -> "发现 $count 个候选热点"
        DiscoveryScanPhase.EMPTY -> "未发现候选热点"
        DiscoveryScanPhase.ERROR -> "搜索失败"
    }

    fun candidateMeta(signalLabel: String): String = "信号$signalLabel · 候选热点"
}

fun scanErrorMessage(reason: WifiFailureReason, detail: String = ""): String = when (reason) {
    WifiFailureReason.PERMISSION_DENIED ->
        "缺少 Wi-Fi 权限，请允许定位和附近设备权限后重新搜索"
    WifiFailureReason.LOCATION_DISABLED ->
        "系统定位服务未开启，请开启定位后重新搜索"
    WifiFailureReason.WIFI_DISABLED ->
        "系统 Wi-Fi 已关闭，请先开启 Wi-Fi"
    WifiFailureReason.SCAN_FAILED ->
        "系统拒绝发起 Wi-Fi 扫描，请稍后重试"
    WifiFailureReason.SCAN_TIMEOUT ->
        "等待 Wi-Fi 扫描超时，请稍后重试"
    else -> detail.takeIf { it.isNotBlank() } ?: "搜索附近热点失败，请重试"
}

fun connectErrorMessage(reason: WifiFailureReason): String = when (reason) {
    WifiFailureReason.UNAVAILABLE, WifiFailureReason.REQUEST_REJECTED ->
        DiscoveryCopy.PASSWORD_ERROR
    WifiFailureReason.TIMEOUT ->
        "连接超时，请确认系统 Wi-Fi 确认框后重试"
    WifiFailureReason.WIFI_DISABLED ->
        "系统 Wi-Fi 已关闭，请先开启 Wi-Fi"
    WifiFailureReason.PERMISSION_DENIED ->
        "缺少 Wi-Fi 权限，请先授权后重试"
    WifiFailureReason.LOCATION_DISABLED ->
        "系统定位服务未开启，请开启定位后重试"
    WifiFailureReason.INTERNAL ->
        "Wi-Fi 服务暂不可用，请重试"
    else -> reason.message
}

/** 发现/AP 密码页的纯 UI 状态。密码只留在内存中，不打印/不入日志。 */
data class DiscoveryUiState(
    val screen: DiscoveryScreen = DiscoveryScreen.LIST,
    val scanPhase: DiscoveryScanPhase = DiscoveryScanPhase.IDLE,
    val apSupported: Boolean = true,
    val devices: List<DiscoveredAp> = emptyList(),
    val scanMessage: String? = null,
    val expandedSsid: String? = null,
    val selectedLink: DiscoveryLink = DiscoveryLink.AP,
    val connectingSsid: String? = null,
    val connectErrorSsid: String? = null,
    val connectError: String? = null,
    val passwordTargetSsid: String? = null,
    val password: String = "",
    val passwordVisible: Boolean = false,
    val rememberPassword: Boolean = true,
    val passwordError: String? = null,
    val passwordFocusRequest: Int = 0,
    val passwordConnecting: Boolean = false
) {
    val scanning: Boolean
        get() = scanPhase == DiscoveryScanPhase.SCANNING

    val selectedDevice: DiscoveredAp?
        get() = devices.firstOrNull { it.ssid == expandedSsid }

    val busyConnecting: Boolean
        get() = connectingSsid != null || passwordConnecting
}

/** 纯模型向编排层（ViewModel）发出的副作用，便于在 JVM 单测中断言真实分支。 */
sealed interface DiscoveryEffect {
    data class LaunchApConnect(
        val ssid: String,
        val password: String,
        val fromSavedPassword: Boolean,
        val remember: Boolean
    ) : DiscoveryEffect

    data class PersistPassword(val ssid: String, val password: String) : DiscoveryEffect
    data class ForgetPassword(val ssid: String) : DiscoveryEffect
    data object FocusPassword : DiscoveryEffect
    data object ProceedAfterLinkEstablished : DiscoveryEffect
}

data class DiscoveryTransition(
    val state: DiscoveryUiState,
    val effects: List<DiscoveryEffect> = emptyList()
)

sealed interface DiscoveryEvent {
    data class Reset(val apSupported: Boolean = true) : DiscoveryEvent
    data object StartScan : DiscoveryEvent
    data class ScanFinished(
        val networks: List<WifiNetworkInfo>,
        val savedSsids: Set<String> = emptySet()
    ) : DiscoveryEvent
    data class ScanFailed(
        val reason: WifiFailureReason,
        val detail: String = ""
    ) : DiscoveryEvent
    data class CardClick(val ssid: String) : DiscoveryEvent
    data class SelectLink(val link: DiscoveryLink) : DiscoveryEvent
    data class ConnectClick(
        val ssid: String,
        val savedPassword: String?,
        val robotConnected: Boolean
    ) : DiscoveryEvent
    data class RetryConnect(
        val savedPassword: String?,
        val robotConnected: Boolean
    ) : DiscoveryEvent
    data class ApConnectResult(
        val ssid: String,
        val outcome: WifiConnectOutcome
    ) : DiscoveryEvent
    data class PasswordChanged(val value: String) : DiscoveryEvent
    data object TogglePasswordVisibility : DiscoveryEvent
    data class RememberPasswordChanged(val checked: Boolean) : DiscoveryEvent
    data object SubmitPassword : DiscoveryEvent
    data object CancelPassword : DiscoveryEvent
}

/**
 * T-02 搜索页 + T-03a AP 密码页纯状态机。
 *
 * 扫描/连接的真实 Android 调用由 ViewModel 执行；这里只决定状态流转、错误文案、
 * 密码记忆分支与焦点请求，保证无真机也能覆盖关键规则。
 */
object DeviceDiscoveryReducer {

    private val FOCUS_ON_FAILURE = setOf(
        WifiFailureReason.UNAVAILABLE,
        WifiFailureReason.REQUEST_REJECTED,
        WifiFailureReason.TIMEOUT
    )

    fun reduce(state: DiscoveryUiState, event: DiscoveryEvent): DiscoveryTransition = when (event) {
        is DiscoveryEvent.Reset -> DiscoveryTransition(DiscoveryUiState(apSupported = event.apSupported))
        DiscoveryEvent.StartScan -> startScan(state)
        is DiscoveryEvent.ScanFinished -> scanFinished(state, event)
        is DiscoveryEvent.ScanFailed -> scanFailed(state, event)
        is DiscoveryEvent.CardClick -> cardClick(state, event.ssid)
        is DiscoveryEvent.SelectLink -> selectLink(state, event.link)
        is DiscoveryEvent.ConnectClick -> connectClick(
            state,
            event.ssid,
            event.savedPassword,
            event.robotConnected
        )
        is DiscoveryEvent.RetryConnect -> retryConnect(state, event.savedPassword, event.robotConnected)
        is DiscoveryEvent.ApConnectResult -> apConnectResult(state, event.ssid, event.outcome)
        is DiscoveryEvent.PasswordChanged -> passwordChanged(state, event.value)
        DiscoveryEvent.TogglePasswordVisibility -> toggleVisibility(state)
        is DiscoveryEvent.RememberPasswordChanged -> rememberChanged(state, event.checked)
        DiscoveryEvent.SubmitPassword -> submitPassword(state)
        DiscoveryEvent.CancelPassword -> cancelPassword(state)
    }

    private fun startScan(state: DiscoveryUiState): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        if (!state.apSupported) {
            return DiscoveryTransition(
                state.copy(
                    screen = DiscoveryScreen.LIST,
                    scanPhase = DiscoveryScanPhase.ERROR,
                    devices = emptyList(),
                    scanMessage = DiscoveryCopy.WIFI_UNSUPPORTED,
                    expandedSsid = null,
                    connectErrorSsid = null,
                    connectError = null
                )
            )
        }
        return DiscoveryTransition(
            state.copy(
                screen = DiscoveryScreen.LIST,
                scanPhase = DiscoveryScanPhase.SCANNING,
                devices = emptyList(),
                scanMessage = null,
                expandedSsid = null,
                connectErrorSsid = null,
                connectError = null
            )
        )
    }

    private fun scanFinished(
        state: DiscoveryUiState,
        event: DiscoveryEvent.ScanFinished
    ): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        val devices = event.networks
            .filter { it.ssid.isNotBlank() }
            .sortedWith(compareByDescending<WifiNetworkInfo> { it.rssi }.thenBy { it.ssid })
            .distinctBy { it.ssid }
            .map { network ->
                DiscoveredAp(
                    ssid = network.ssid,
                    rssi = network.rssi,
                    level = network.level,
                    security = network.security,
                    remembered = network.ssid in event.savedSsids
                )
            }
        if (devices.isEmpty()) {
            return DiscoveryTransition(
                state.copy(
                    scanPhase = DiscoveryScanPhase.EMPTY,
                    devices = emptyList(),
                    scanMessage = null,
                    expandedSsid = null,
                    connectErrorSsid = null,
                    connectError = null
                )
            )
        }
        val keepExpanded = state.expandedSsid?.takeIf { ssid -> devices.any { it.ssid == ssid } }
        return DiscoveryTransition(
            state.copy(
                screen = DiscoveryScreen.LIST,
                scanPhase = DiscoveryScanPhase.DONE,
                devices = devices,
                scanMessage = null,
                expandedSsid = keepExpanded ?: devices.first().ssid,
                selectedLink = DiscoveryLink.AP,
                connectErrorSsid = null,
                connectError = null
            )
        )
    }

    private fun scanFailed(
        state: DiscoveryUiState,
        event: DiscoveryEvent.ScanFailed
    ): DiscoveryTransition {
        if (state.busyConnecting) return DiscoveryTransition(state)
        return DiscoveryTransition(
            state.copy(
                screen = DiscoveryScreen.LIST,
                scanPhase = DiscoveryScanPhase.ERROR,
                devices = emptyList(),
                scanMessage = scanErrorMessage(event.reason, event.detail),
                expandedSsid = null,
                connectErrorSsid = null,
                connectError = null
            )
        )
    }

    private fun cardClick(state: DiscoveryUiState, ssid: String): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        if (state.devices.none { it.ssid == ssid }) return DiscoveryTransition(state)
        val nextExpanded = if (state.expandedSsid == ssid) null else ssid
        val clearError = state.connectErrorSsid != null && state.connectErrorSsid != nextExpanded
        return DiscoveryTransition(
            state.copy(
                expandedSsid = nextExpanded,
                selectedLink = DiscoveryLink.AP,
                connectErrorSsid = if (clearError) null else state.connectErrorSsid,
                connectError = if (clearError) null else state.connectError
            )
        )
    }

    private fun selectLink(state: DiscoveryUiState, link: DiscoveryLink): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        if (link != DiscoveryLink.AP) return DiscoveryTransition(state)
        return DiscoveryTransition(state.copy(selectedLink = link))
    }

    private fun connectClick(
        state: DiscoveryUiState,
        ssid: String,
        savedPassword: String?,
        robotConnected: Boolean
    ): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        if (state.devices.none { it.ssid == ssid }) return DiscoveryTransition(state)
        if (robotConnected) {
            return DiscoveryTransition(
                state.copy(
                    expandedSsid = ssid,
                    connectErrorSsid = ssid,
                    connectError = DiscoveryCopy.CONNECTED_BLOCKED
                )
            )
        }
        val saved = savedPassword?.takeIf { it.isNotBlank() }
        if (saved != null) {
            return DiscoveryTransition(
                state.copy(
                    screen = DiscoveryScreen.LIST,
                    expandedSsid = ssid,
                    selectedLink = DiscoveryLink.AP,
                    connectingSsid = ssid,
                    connectErrorSsid = null,
                    connectError = null
                ),
                listOf(
                    DiscoveryEffect.LaunchApConnect(
                        ssid = ssid,
                        password = saved,
                        fromSavedPassword = true,
                        remember = true
                    )
                )
            )
        }
        return DiscoveryTransition(openPasswordPage(state, ssid))
    }

    private fun retryConnect(
        state: DiscoveryUiState,
        savedPassword: String?,
        robotConnected: Boolean
    ): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.LIST || state.busyConnecting) {
            return DiscoveryTransition(state)
        }
        val ssid = state.connectErrorSsid ?: state.expandedSsid ?: return DiscoveryTransition(state)
        if (state.devices.none { it.ssid == ssid }) return DiscoveryTransition(state)
        if (robotConnected) {
            return DiscoveryTransition(
                state.copy(connectErrorSsid = ssid, connectError = DiscoveryCopy.CONNECTED_BLOCKED)
            )
        }
        val saved = savedPassword?.takeIf { it.isNotBlank() }
        if (saved != null) {
            return DiscoveryTransition(
                state.copy(
                    expandedSsid = ssid,
                    connectingSsid = ssid,
                    connectErrorSsid = null,
                    connectError = null
                ),
                listOf(
                    DiscoveryEffect.LaunchApConnect(
                        ssid = ssid,
                        password = saved,
                        fromSavedPassword = true,
                        remember = true
                    )
                )
            )
        }
        return DiscoveryTransition(openPasswordPage(state, ssid))
    }

    private fun openPasswordPage(state: DiscoveryUiState, ssid: String): DiscoveryUiState =
        state.copy(
            screen = DiscoveryScreen.AP_PASSWORD,
            passwordTargetSsid = ssid,
            password = "",
            passwordVisible = false,
            rememberPassword = true,
            passwordError = null,
            passwordFocusRequest = 0,
            passwordConnecting = false,
            connectingSsid = null,
            connectErrorSsid = null,
            connectError = null
        )

    private fun apConnectResult(
        state: DiscoveryUiState,
        ssid: String,
        outcome: WifiConnectOutcome
    ): DiscoveryTransition {
        val expectedSsid = if (state.screen == DiscoveryScreen.AP_PASSWORD) {
            state.passwordTargetSsid
        } else {
            state.connectingSsid
        }
        if (expectedSsid != ssid) return DiscoveryTransition(state)

        return when (outcome) {
            is WifiConnectOutcome.Connected -> connectSucceeded(state, ssid)
            is WifiConnectOutcome.Failed -> connectFailed(state, ssid, outcome.reason)
        }
    }

    private fun connectSucceeded(state: DiscoveryUiState, ssid: String): DiscoveryTransition {
        val reset = DiscoveryUiState(apSupported = state.apSupported)
        if (state.screen == DiscoveryScreen.AP_PASSWORD && state.passwordTargetSsid == ssid) {
            val password = state.password.trim()
            val effects = buildList {
                if (state.rememberPassword) {
                    add(DiscoveryEffect.PersistPassword(ssid, password))
                } else {
                    add(DiscoveryEffect.ForgetPassword(ssid))
                }
                add(DiscoveryEffect.ProceedAfterLinkEstablished)
            }
            return DiscoveryTransition(reset, effects)
        }
        // 已记住密码的卡片直连成功：不修改记忆，直接进入链路建立后的连接流程。
        return DiscoveryTransition(reset, listOf(DiscoveryEffect.ProceedAfterLinkEstablished))
    }

    private fun connectFailed(
        state: DiscoveryUiState,
        ssid: String,
        reason: WifiFailureReason
    ): DiscoveryTransition {
        if (state.screen == DiscoveryScreen.AP_PASSWORD && state.passwordTargetSsid == ssid) {
            val focus = reason in FOCUS_ON_FAILURE
            val message = if (reason == WifiFailureReason.TIMEOUT) {
                DiscoveryCopy.PASSWORD_TIMEOUT_ERROR
            } else {
                connectErrorMessage(reason)
            }
            val next = state.copy(
                passwordConnecting = false,
                connectingSsid = null,
                passwordError = message,
                passwordFocusRequest = state.passwordFocusRequest + if (focus) 1 else 0
            )
            return DiscoveryTransition(
                next,
                if (focus) listOf(DiscoveryEffect.FocusPassword) else emptyList()
            )
        }
        val credentialFailure = reason == WifiFailureReason.UNAVAILABLE ||
            reason == WifiFailureReason.REQUEST_REJECTED
        val message = if (credentialFailure) {
            DiscoveryCopy.SAVED_PASSWORD_INVALID
        } else {
            connectErrorMessage(reason)
        }
        val devices = if (credentialFailure) {
            state.devices.map { if (it.ssid == ssid) it.copy(remembered = false) else it }
        } else {
            state.devices
        }
        return DiscoveryTransition(
            state.copy(
                screen = DiscoveryScreen.LIST,
                devices = devices,
                expandedSsid = ssid,
                connectingSsid = null,
                connectErrorSsid = ssid,
                connectError = message
            ),
            if (credentialFailure) listOf(DiscoveryEffect.ForgetPassword(ssid)) else emptyList()
        )
    }

    private fun passwordChanged(state: DiscoveryUiState, value: String): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.AP_PASSWORD || state.passwordConnecting) {
            return DiscoveryTransition(state)
        }
        return DiscoveryTransition(state.copy(password = value))
    }

    private fun toggleVisibility(state: DiscoveryUiState): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.AP_PASSWORD || state.passwordConnecting) {
            return DiscoveryTransition(state)
        }
        return DiscoveryTransition(state.copy(passwordVisible = !state.passwordVisible))
    }

    private fun rememberChanged(state: DiscoveryUiState, checked: Boolean): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.AP_PASSWORD || state.passwordConnecting) {
            return DiscoveryTransition(state)
        }
        return DiscoveryTransition(state.copy(rememberPassword = checked))
    }

    private fun submitPassword(state: DiscoveryUiState): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.AP_PASSWORD || state.passwordConnecting) {
            return DiscoveryTransition(state)
        }
        val target = state.passwordTargetSsid ?: return DiscoveryTransition(state)
        val entered = state.password.trim()
        if (entered.isEmpty()) {
            return DiscoveryTransition(
                state.copy(
                    passwordError = DiscoveryCopy.PASSWORD_ERROR,
                    passwordFocusRequest = state.passwordFocusRequest + 1
                ),
                listOf(DiscoveryEffect.FocusPassword)
            )
        }
        return DiscoveryTransition(
            state.copy(
                passwordConnecting = true,
                connectingSsid = target,
                passwordError = null
            ),
            listOf(
                DiscoveryEffect.LaunchApConnect(
                    ssid = target,
                    password = entered,
                    fromSavedPassword = false,
                    remember = state.rememberPassword
                )
            )
        )
    }

    private fun cancelPassword(state: DiscoveryUiState): DiscoveryTransition {
        if (state.screen != DiscoveryScreen.AP_PASSWORD || state.passwordConnecting) {
            return DiscoveryTransition(state)
        }
        return DiscoveryTransition(
            state.copy(
                screen = DiscoveryScreen.LIST,
                passwordTargetSsid = null,
                password = "",
                passwordVisible = false,
                rememberPassword = true,
                passwordError = null,
                passwordFocusRequest = 0,
                passwordConnecting = false,
                connectingSsid = null,
                connectErrorSsid = null,
                connectError = null
            )
        )
    }
}
