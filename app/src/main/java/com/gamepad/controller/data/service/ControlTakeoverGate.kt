// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.domain.model.TakeoverStatus

/**
 * 客户端自动申请控制租约的门禁（纯逻辑，便于单测）。
 *
 * - 被上一台占用且已发出接管确认请求时，等待 takeover_result，不再自动重发。
 * - 上一台拒绝/确认超时/请求被取代后，停止自动重试，等待用户手动点击重试。
 * - 上一台确认释放或主动释放/断连后，立即允许重新获取控制权。
 * - 用户手动取消操控后，不再自动抢回控制权，直到用户手动请求操控。
 */
class ControlTakeoverGate {

    private var pendingRequestId: String? = null
    private var suppressed = false

    val pendingId: String? get() = pendingRequestId

    fun allowAutoAcquire(): Boolean = pendingRequestId == null && !suppressed

    fun isPending(requestId: String?): Boolean =
        requestId != null && requestId.isNotBlank() && requestId == pendingRequestId

    /** 已配对设备发起 acquire 但被占用：有接管请求时等待上一台确认。 */
    fun onBusyWithTakeover(requestId: String?) {
        pendingRequestId = requestId?.takeIf { it.isNotBlank() }
        suppressed = true
    }

    /** 被占用但无法向上一台发接管请求（兼容旧服务端/非 WS 控制端）：允许退避重试。 */
    fun onBusyWithoutTakeover() {
        pendingRequestId = null
        suppressed = false
    }

    /** 返回是否应立即重新 acquire。 */
    fun onTakeoverResult(status: TakeoverStatus): Boolean {
        pendingRequestId = null
        return when (status) {
            TakeoverStatus.ACCEPTED, TakeoverStatus.RELEASED -> {
                suppressed = false
                true
            }
            TakeoverStatus.REJECTED, TakeoverStatus.EXPIRED,
            TakeoverStatus.SUPERSEDED, TakeoverStatus.CANCELLED,
            TakeoverStatus.WAITING -> {
                suppressed = true
                false
            }
        }
    }

    fun onManualRelease() {
        pendingRequestId = null
        suppressed = true
    }

    fun onManualRetry() {
        pendingRequestId = null
        suppressed = false
    }

    fun onHeld() {
        pendingRequestId = null
        suppressed = false
    }

    fun onTimeout() {
        pendingRequestId = null
    }

    fun reset() {
        pendingRequestId = null
        suppressed = false
    }
}
