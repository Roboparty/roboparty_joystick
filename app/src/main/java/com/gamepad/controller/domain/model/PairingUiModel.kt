// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 首次配对方式：灯色序列优先，无灯板/不支持时回退 6 位配对码。 */
enum class PairingMethod { COLOR, CODE }

/** 连接流程中的配对/占用页面阶段。 */
enum class PairingPageMode { IDLE, CHECKING, COLOR, CODE, OCCUPIED }

/** 当前连接目标：展示名来自真实热点 SSID / 地址，连接地址是实际可达 host:port。 */
data class PairingTarget(
    val displayName: String,
    val host: String,
    val port: Int,
    val virtual: Boolean = false
)

data class PairingOccupiedInfo(
    val targetName: String,
    val reason: String
)

/** 配对入口与占用判定规则（纯逻辑，不依赖 Android/Compose）。 */
object PairingEntryPolicy {
    const val PAIR_COLOR_FEATURE = "pair-color-v1"

    const val OCCUPIED_CONTROLLING =
        "该机器人正被其他终端控制，无法直接接管。请先在已连接终端释放控制权或断开连接后再试；" +
            "若前终端意外断连，控制权将在超时后自动释放。"
    const val OCCUPIED_PAIRING =
        "该机器人正被其他终端配对，请等待对方完成或取消配对后再试。"

    const val OCCUPIED_LOCAL_PAIRING =
        "当前已有配对任务正在进行，请等待当前任务结束后再试。"

    val OCCUPIED_CODES: Set<String> = setOf(
        "PAIR_BUSY_CONTROLLING",
        "PAIR_SESSION_ACTIVE",
        "CONTROL_BUSY"
    )

    /** 本机配对协调器被其他配对/管理任务占用；不冒称机器人被其他终端占用，也不提供假重试。 */
    val BUSY_CODES: Set<String> = setOf("PAIR_BUSY")

    fun initialMethod(colorSupported: Boolean): PairingMethod =
        if (colorSupported) PairingMethod.COLOR else PairingMethod.CODE

    fun colorSupported(features: List<String>): Boolean =
        features.contains(PAIR_COLOR_FEATURE)

    fun isOccupiedCode(code: String?): Boolean = code in OCCUPIED_CODES

    fun isBusyCode(code: String?): Boolean = code in BUSY_CODES

    fun occupiedInfo(code: String?, targetName: String): PairingOccupiedInfo? = when (code) {
        "PAIR_BUSY_CONTROLLING", "CONTROL_BUSY" ->
            PairingOccupiedInfo(targetName, OCCUPIED_CONTROLLING)
        "PAIR_SESSION_ACTIVE" -> PairingOccupiedInfo(targetName, OCCUPIED_PAIRING)
        else -> null
    }

    fun fallbackToCode(code: String?): Boolean =
        code == "PAIR_METHOD_UNSUPPORTED" || code == "PAIR_COLOR_UNAVAILABLE"
}

/** 已配对直连后，根据真实租约/接管结果决定是否进入 T-04 占用页。 */
sealed interface TrustedConnectBusyDecision {
    data object None : TrustedConnectBusyDecision
    data object Clear : TrustedConnectBusyDecision
    data class Occupied(val target: PairingTarget) : TrustedConnectBusyDecision
}

/**
 * 已信任/已配对设备直连时的占用门禁。
 *
 * 只有连接已建立且服务端确认控制权被其他终端占用（租约 BUSY + 接管等待态）
 * 才路由 T-04；普通物理手柄占用或非本次直连的租约变化不伪造占用页。
 */
class TrustedConnectBusyGate {
    private var pending: PairingTarget? = null

    val pendingTarget: PairingTarget? get() = pending

    fun arm(target: PairingTarget) {
        pending = target
    }

    fun clear() {
        pending = null
    }

    fun onLeaseState(
        leaseState: LeaseState,
        connected: Boolean,
        takeoverOutcome: TakeoverOutcome?
    ): TrustedConnectBusyDecision {
        val target = pending ?: return TrustedConnectBusyDecision.None
        if (!connected) return TrustedConnectBusyDecision.None
        if (leaseState == LeaseState.HELD) {
            pending = null
            return TrustedConnectBusyDecision.Clear
        }
        if (leaseState == LeaseState.BUSY && takeoverOutcome?.status == TakeoverStatus.WAITING) {
            pending = null
            return TrustedConnectBusyDecision.Occupied(target)
        }
        return TrustedConnectBusyDecision.None
    }
}
