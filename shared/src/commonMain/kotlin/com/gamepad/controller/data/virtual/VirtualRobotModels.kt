// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.virtual

import kotlinx.serialization.Serializable

/** 一台本机虚拟机器人；配对提示持久化，默认自动创建且不过期。 */
@Serializable
data class VirtualRobotProfile(
    val id: String,
    val name: String,
    val model: String = VirtualTargets.MODEL,
    val createdAtMs: Long = 0L,
    /** 当前配对方式："color" 或 "code"。 */
    val pairingMethod: String = VirtualMethods.COLOR,
    val pairingCode: String = "",
    val pairingColors: List<String> = emptyList(),
    val pairingSessionId: String = "",
    val pairingAttempts: Int = 0
)

object VirtualMethods {
    const val COLOR = "color"
    const val CODE = "code"
}

data class VirtualPairingSession(
    val sessionId: String,
    val method: String,
    val ttl: Int,
    val expiresAt: Long,
    val prompt: VirtualRobotProfile
)

sealed interface VirtualVerifyResult {
    data class Ok(val profile: VirtualRobotProfile) : VirtualVerifyResult
    data class Failure(
        val code: String,
        val remainingAttempts: Int?
    ) : VirtualVerifyResult
}

/** 虚拟机器人侧的可观测调试状态，用于开发者页开关与 `virtual status`。 */
data class VirtualRobotDebugState(
    val robotId: String,
    val connected: Boolean = false,
    val lease: String = "IDLE",
    val bodyState: String = "-",
    val lastInput: String = "-",
    val frameCount: Long = 0L,
    val lastStopReceipt: String = "-",
    /** 以下为可控模拟摘要（仅显式调试命令改变，默认 normal/none/-）。 */
    val policy: String = "-",
    val telemetry: String = "none",
    val skill: String = "-",
    val protection: String = "none",
    val stateFault: String = "none",
    val stopMode: String = "normal",
    val link: String = "up",
    val takeover: String = "none"
)
