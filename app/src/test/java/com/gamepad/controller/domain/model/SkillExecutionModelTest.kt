// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState

class SkillExecutionModelTest {

    private fun state(
        state: String = "inference",
        active: String = "",
        selected: String = "",
        executable: List<String> = listOf("wave/motion/wave", "dance0/motion/dance0"),
        stale: Boolean = false,
        progress: Float = 0f,
        canReturn: Boolean = true
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setActiveSkill(active)
        .setSelectedSkill(selected)
        .setPlaybackProgress(progress)
        .addAllExecutableSkills(executable)
        .setStale(stale)
        .setCanReturn(canReturn)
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

    private fun event(
        operation: String = "play_selected",
        outcome: String = "failed",
        finalResult: Boolean = true,
        code: Int = 2,
        message: String = "busy"
    ): SkillEvent = SkillEvent.newBuilder()
        .setOperation(operation)
        .setOutcome(outcome)
        .setFinalResult(finalResult)
        .setCode(code)
        .setMessage(message)
        .setState("inference")
        .setTimestampMs(1234)
        .build()

    @Test
    fun staleStateLocksExecuteAndAbortShowsHintAndRecovers() {
        val stale = state(stale = true)
        assertTrue(SkillExecutionPolicy.isStale(stale))
        val hint = SkillExecutionPolicy.staleMessage(stale)!!
        assertTrue(hint.contains("过期"))
        assertTrue(hint.contains("桥不可用"))
        assertFalse(SkillExecutionPolicy.canExecute(stale, "wave/motion/wave"))
        assertTrue(
            SkillExecutionPolicy.disabledReason(stale, "wave/motion/wave")!!
                .contains("桥不可用")
        )

        val staleActive = state(active = "wave/motion/wave", stale = true)
        assertFalse(SkillExecutionPolicy.canAbort(staleActive))
        assertTrue(
            SkillExecutionPolicy.abortDisabledReason(staleActive)!!
                .contains("桥不可用")
        )

        // Clearing stale from the next fresh snapshot restores both paths.
        val freshActive = state(active = "wave/motion/wave", stale = false)
        assertNull(SkillExecutionPolicy.staleMessage(freshActive))
        assertFalse(SkillExecutionPolicy.isStale(freshActive))
        assertTrue(SkillExecutionPolicy.canAbort(freshActive))
        val fresh = state(stale = false)
        assertTrue(SkillExecutionPolicy.canExecute(fresh, "wave/motion/wave"))
        assertFalse(SkillExecutionPolicy.canExecute(fresh, "dance1/motion/dance1"))
    }

    @Test
    fun abortRequiresCanReturnWhenActiveSkillExistsAndKeepsNoActivePriority() {
        val activeNoReturn = state(active = "wave/motion/wave", canReturn = false)
        assertTrue(SkillExecutionPolicy.isLocked(activeNoReturn))
        assertFalse(SkillExecutionPolicy.canAbort(activeNoReturn))
        assertEquals(
            "当前状态不允许返回初始策略",
            SkillExecutionPolicy.abortDisabledReason(activeNoReturn)
        )

        val activeReturnable = state(active = "wave/motion/wave", canReturn = true)
        assertTrue(SkillExecutionPolicy.canAbort(activeReturnable))
        assertNull(SkillExecutionPolicy.abortDisabledReason(activeReturnable))

        // No active skill still reports the no-active reason, even if can_return is false.
        val idleNoReturn = state(active = "", canReturn = false)
        assertFalse(SkillExecutionPolicy.canAbort(idleNoReturn))
        assertEquals("当前没有活动动作", SkillExecutionPolicy.abortDisabledReason(idleNoReturn))

        // Stale remains the higher-priority lock over can_return.
        val staleNoReturn = state(active = "wave/motion/wave", stale = true, canReturn = false)
        assertTrue(
            SkillExecutionPolicy.abortDisabledReason(staleNoReturn)!!.contains("桥不可用")
        )
    }

    @Test
    fun skillEventsMapFailureTimeoutCancelledAndIgnoreNonSkillOrNonFinal() {
        val failed = SkillEventMapper.map(
            event(operation = "play_selected", outcome = "failed", code = 2, message = "busy")
        )!!
        assertTrue(failed.message.contains("执行动作"))
        assertTrue(failed.message.contains("失败"))
        assertTrue(failed.message.contains("错误码 2"))
        assertTrue(failed.message.contains("正忙"))
        assertTrue(failed.message.contains("busy"))
        assertEquals(2, failed.code)

        val timeout = SkillEventMapper.map(
            event(operation = "select_policy", outcome = "timeout", code = 6,
                message = "timed out")
        )!!
        assertTrue(timeout.message.contains("预选技能"))
        assertTrue(timeout.message.contains("超时"))
        assertTrue(timeout.message.contains("错误码 6"))
        assertEquals(6, timeout.code)

        val cancelled = SkillEventMapper.map(
            event(operation = "return_to_initial", outcome = "cancelled", code = 5,
                message = "operator cancelled")
        )!!
        assertTrue(cancelled.message.contains("返回初始策略"))
        assertTrue(cancelled.message.contains("已取消"))
        assertTrue(cancelled.message.contains("错误码 5"))
        assertEquals(5, cancelled.code)

        assertNull(SkillEventMapper.map(event(outcome = "started", code = 0, message = "")))
        assertNull(SkillEventMapper.map(event(outcome = "succeeded", code = 0)))
        assertNull(SkillEventMapper.map(event(finalResult = false, outcome = "failed")))
        assertNull(SkillEventMapper.map(event(operation = "reset_joints")))
        assertNull(SkillEventMapper.map(event(operation = "clear_errors")))
    }

    @Test
    fun eventFailureNeverOverridesStateSnapshotLockAndReconnectRestoresFromSnapshots() {
        // Event says failed, but snapshot still shows an active motion: the
        // snapshot decides lock/progress/stale; the event is only a hint.
        val playing = state(active = "wave/motion/wave", progress = 0.5f)
        val notice = SkillEventMapper.map(event(outcome = "failed", code = 2))!!
        assertTrue(notice.message.isNotBlank())
        assertTrue(SkillExecutionPolicy.isLocked(playing))
        assertFalse(SkillExecutionPolicy.isStale(playing))
        assertEquals("wave/motion/wave", playing.activeSkill)

        // Disconnect clears flows (null); reconnect replays fresh catalog/state,
        // dropping the old lock/stale instead of remembering them locally.
        assertFalse(SkillExecutionPolicy.isLocked(null))
        assertNull(SkillExecutionPolicy.staleMessage(null))
        val reconnected = state(active = "", selected = "dance0/motion/dance0")
        assertFalse(SkillExecutionPolicy.isLocked(reconnected))
        assertTrue(SkillExecutionPolicy.canExecute(reconnected, "dance0/motion/dance0"))
        val reconnectedStale = state(active = "wave/motion/wave", stale = true)
        assertTrue(SkillExecutionPolicy.isStale(reconnectedStale))
        assertFalse(SkillExecutionPolicy.canAbort(reconnectedStale))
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
