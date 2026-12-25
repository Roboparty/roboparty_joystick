// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets

/**
 * 虚拟机器人档案 → 开发者页/发现列表展示映射（Android 与桌面共用）。
 *
 * - 开发者模式关闭时虚拟候选为空，发现列表立即隐藏虚拟机器人；
 * - 配对绑定是否存在决定「历史已配对」标记与列表点击分支；
 * - 展示名统一自动带「虚拟 · 」前缀，不接受用户自定义覆盖。
 */
object VirtualRobotPresentation {

    fun candidates(
        developerModeEnabled: Boolean,
        profiles: List<VirtualRobotProfile>,
        isPaired: (VirtualRobotProfile) -> Boolean
    ): List<VirtualRobotCandidate> {
        if (!developerModeEnabled) return emptyList()
        return profiles.map { profile ->
            VirtualRobotCandidate(
                id = profile.id,
                name = profile.name,
                paired = isPaired(profile)
            )
        }
    }

    fun developerState(
        developerModeEnabled: Boolean,
        showVirtualDebug: Boolean,
        profiles: List<VirtualRobotProfile>,
        isPaired: (VirtualRobotProfile) -> Boolean,
        connectedHost: String?,
        debugState: (String) -> VirtualRobotDebugState = { VirtualRobotDebugState(robotId = it) }
    ): DeveloperUiState {
        val robots = profiles.map { profile ->
            val host = VirtualTargets.host(profile.id)
            val debug = if (showVirtualDebug) {
                val state = debugState(profile.id)
                VirtualRobotDebugUi(
                    connected = state.connected,
                    lease = state.lease,
                    bodyState = state.bodyState,
                    lastInput = state.lastInput,
                    frameCount = state.frameCount,
                    lastStopReceipt = state.lastStopReceipt
                )
            } else {
                null
            }
            VirtualRobotUiItem(
                id = profile.id,
                name = profile.name,
                displayName = VirtualTargets.displayName(profile.name),
                model = profile.model,
                paired = isPaired(profile),
                connected = connectedHost != null && connectedHost == host,
                pairingMethod = profile.pairingMethod,
                pairingCode = profile.pairingCode,
                pairingColors = profile.pairingColors,
                debug = debug
            )
        }
        return DeveloperUiState(
            enabled = developerModeEnabled,
            showVirtualDebug = showVirtualDebug,
            robots = robots
        )
    }
}
