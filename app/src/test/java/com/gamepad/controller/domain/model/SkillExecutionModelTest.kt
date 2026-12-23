// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillState

class SkillExecutionModelTest {

    private fun state(
        state: String = "inference",
        active: String = "",
        selected: String = "",
        executable: List<String> = listOf("wave/motion/wave", "dance0/motion/dance0"),
        stale: Boolean = false,
        progress: Float = 0f
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setActiveSkill(active)
        .setSelectedSkill(selected)
        .setPlaybackProgress(progress)
        .addAllExecutableSkills(executable)
        .setStale(stale)
        .build()

    private fun result(
        operation: String,
        accepted: Boolean,
        code: Int,
        message: String
    ): SkillCommandResult = SkillCommandResult.newBuilder()
        .setRequestId("req-1")
        .setSkillId("wave/motion/wave")
        .setOperation(operation)
        .setAccepted(accepted)
        .setCode(code)
        .setMessage(message)
        .build()

    @Test
    fun confirmMessageUsesUnifiedSafetyWording() {
        assertEquals(
            "机器人将执行「挥手」，请确认周围人员与物品已保持安全距离。",
            SkillExecutionPolicy.confirmMessage("挥手")
        )
        assertEquals(
            "机器人将执行「brand_new/motion/brand_new」，请确认周围人员与物品已保持安全距离。",
            SkillExecutionPolicy.confirmMessage("brand_new/motion/brand_new")
        )
    }

    @Test
    fun activeSkillLocksDuringPlaybackAndCompletedHoldLastFrameUntilCleared() {
        val playing = state(active = "wave/motion/wave", progress = 0.4f)
        val completed = state(active = "wave/motion/wave", progress = 1.0f)
        val cleared = state(active = "", selected = "wave/motion/wave")

        assertTrue(SkillExecutionPolicy.isLocked(playing))
        assertTrue(SkillExecutionPolicy.isLocked(completed))
        assertFalse(SkillExecutionPolicy.isLocked(cleared))
        assertFalse(SkillExecutionPolicy.isLocked(null))

        val playingReason = SkillExecutionPolicy.disabledReason(playing, "dance0/motion/dance0")
        val completedReason = SkillExecutionPolicy.disabledReason(completed, "dance0/motion/dance0")
        assertTrue(playingReason!!.contains("返回"))
        assertEquals(playingReason, completedReason)
        assertFalse(SkillExecutionPolicy.canExecute(playing, "dance0/motion/dance0"))
        assertFalse(SkillExecutionPolicy.canExecute(completed, "dance0/motion/dance0"))
        assertTrue(SkillExecutionPolicy.canExecute(cleared, "wave/motion/wave"))
    }

    @Test
    fun disabledReasonsCoverMissingStateStaleInferenceAndExecutable() {
        assertTrue(SkillExecutionPolicy.disabledReason(null, "wave/motion/wave")!!.contains("等待"))
        assertTrue(
            SkillExecutionPolicy.disabledReason(
                state(stale = true), "wave/motion/wave"
            )!!.contains("过期")
        )
        assertTrue(
            SkillExecutionPolicy.disabledReason(
                state(state = "reset"), "wave/motion/wave"
            )!!.contains("推理")
        )
        assertTrue(
            SkillExecutionPolicy.disabledReason(
                state(executable = listOf("dance0/motion/dance0")),
                "wave/motion/wave"
            )!!.contains("不可执行")
        )
        assertFalse(SkillExecutionPolicy.canExecute(state(), "default/latent/foo"))
    }

    @Test
    fun selectedSkillWithoutActiveStillAllowsButtonChainCompatibility() {
        // 按钮链路只预选不播放：selected 非空但 active 为空，普通操控/技能不锁。
        val selectedOnly = state(selected = "dance0/motion/dance0")
        assertFalse(SkillExecutionPolicy.isLocked(selectedOnly))
        assertTrue(SkillExecutionPolicy.canExecute(selectedOnly, "wave/motion/wave"))
    }

    @Test
    fun resultMessageShowsErrorCodeAndRobotReasonOrSuccess() {
        assertEquals(
            "执行请求已受理",
            SkillExecutionPolicy.resultMessage(result("execute", true, 0, "ok"))
        )
        assertEquals(
            "已返回初始策略",
            SkillExecutionPolicy.resultMessage(result("abort", true, 0, "queued"))
        )
        val rejected = SkillExecutionPolicy.resultMessage(
            result("execute", false, 23, "another skill is active: wave/motion/wave")
        )
        assertTrue(rejected.contains("错误码 23"))
        assertTrue(rejected.contains("已有动作执行中或保持末帧"))
        assertTrue(rejected.contains("another skill is active"))

        val blankMessage = SkillExecutionPolicy.resultMessage(result("execute", false, 22, ""))
        assertTrue(blankMessage.contains("错误码 22"))
        assertTrue(blankMessage.contains("桥不可用或状态过期"))
        assertFalse(blankMessage.contains("时长"))
        assertFalse(blankMessage.contains("剩余"))
    }

    @Test
    fun skillUiSubstateBusyTracksPendingOperationsAndSlideConfirmDefaultsOff() {
        assertFalse(SkillUiState().busy)
        assertTrue(SkillUiState(phase = SkillActionPhase.EXECUTING).busy)
        assertTrue(SkillUiState(phase = SkillActionPhase.ABORTING).busy)
        assertTrue(SkillUiState(phase = SkillActionPhase.AWAITING_CLEAR).busy)
        val items = SkillCatalogMapper.map(
            roboparty.v1.Skill.SkillCatalog.newBuilder().addEntries(
                roboparty.v1.Skill.SkillEntry.newBuilder()
                    .setId("wave/motion/wave").setKind("motion").build()
            ).build()
        )
        assertEquals(1, items.size)
        assertFalse(items[0].requireSlideConfirm)
    }
}
