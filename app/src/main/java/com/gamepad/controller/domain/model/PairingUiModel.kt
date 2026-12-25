// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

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
