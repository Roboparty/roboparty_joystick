// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.ColorFlashPhase
import com.gamepad.controller.data.auth.ColorFlashPosition
import com.gamepad.controller.data.auth.ColorFlashSchedule
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.presentation.components.settings.CodePairingStage
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import com.gamepad.controller.presentation.pairing.PairingPageState

/**
 * 桌面独立亮灯窗口的纯状态模型：直接来自共享配对页面状态 + 虚拟机器人当前配对提示，
 * 不另写时序逻辑（亮度/相位完全复用 [ColorFlashSchedule]）。
 *
 * - 灯色方式：按当前 [VirtualRobotProfile.pairingColors] 与页面闪灯开始时间/时序闪 4 色；
 * - 6 位码方式：显示 [VirtualRobotProfile.pairingCode]；
 * - 配对成功/取消/切换方式/离开页面时返回 null（窗口关闭或更新为另一方式）。
 */
data class VirtualPairingLampState(
    val robotId: String,
    val displayName: String,
    val method: String,
    val colors: List<String>,
    val code: String,
    val timing: PairTiming,
    val flashStartedAtMs: Long,
    val nowMs: Long
) {
    val isColor: Boolean get() = method != "code"

    fun position(): ColorFlashPosition =
        ColorFlashSchedule.phaseAt(timing, nowMs - flashStartedAtMs)

    /** 只在 ON 相位返回当前点亮颜色，其余（准备/间隔/完成）熄灯。 */
    val litColor: String?
        get() {
            if (!isColor) return null
            val position = position()
            if (position.phase != ColorFlashPhase.ON) return null
            return colors.getOrNull(position.index)
        }

    val litColorLabel: String?
        get() = litColor?.let(PairingColors::label)

    /** 灯窗文案：只在亮起阶段存在；未亮/间隔阶段为空（不显示“灭/灯板未亮”）。 */
    val litCaption: String?
        get() = litColorLabel?.let { "当前亮灯：$it" }
}

object VirtualPairingLampPolicy {
    fun build(
        page: PairingPageState,
        profile: VirtualRobotProfile?,
        nowMs: Long
    ): VirtualPairingLampState? {
        val target = page.target ?: return null
        if (!target.virtual) return null
        val prompt = profile ?: return null
        return when (page.mode) {
            PairingPageMode.COLOR -> {
                val color = page.color
                if (color.stage !in ACTIVE_COLOR_STAGES) return null
                VirtualPairingLampState(
                    robotId = prompt.id,
                    displayName = VirtualTargets.displayName(prompt.name),
                    method = "color",
                    colors = prompt.pairingColors,
                    code = prompt.pairingCode,
                    timing = color.flashTiming,
                    flashStartedAtMs = color.flashStartedAtMs ?: color.session?.let { nowMs } ?: nowMs,
                    nowMs = nowMs
                )
            }
            PairingPageMode.CODE -> {
                val code = page.code
                if (code.stage !in ACTIVE_CODE_STAGES) return null
                VirtualPairingLampState(
                    robotId = prompt.id,
                    displayName = VirtualTargets.displayName(prompt.name),
                    method = "code",
                    colors = prompt.pairingColors,
                    code = prompt.pairingCode,
                    timing = code.session?.timing ?: PairTiming(),
                    flashStartedAtMs = nowMs,
                    nowMs = nowMs
                )
            }
            else -> null
        }
    }

    private val ACTIVE_COLOR_STAGES = setOf(
        ColorPairingStage.STARTING,
        ColorPairingStage.SELECTING,
        ColorPairingStage.SUBMITTING,
        ColorPairingStage.REPLAYING,
        ColorPairingStage.CANCELING
    )

    private val ACTIVE_CODE_STAGES = setOf(
        CodePairingStage.STARTING,
        CodePairingStage.ENTERING,
        CodePairingStage.SUBMITTING,
        CodePairingStage.CANCELING
    )
}
