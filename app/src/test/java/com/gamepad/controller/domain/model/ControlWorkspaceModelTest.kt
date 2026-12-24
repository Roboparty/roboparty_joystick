// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.InferenceStatus

class ControlWorkspaceModelTest {

    private fun skill(
        state: String = "disabled",
        activePolicy: String = "default",
        availablePolicies: List<String> = listOf("default"),
        resetting: Boolean = false,
        stale: Boolean = false
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setActivePolicy(activePolicy)
        .addAllAvailablePolicies(availablePolicies)
        .setResetting(resetting)
        .setStale(stale)
        .build()

    private fun input(
        state: String = "disabled",
        activePolicy: String = "default",
        availablePolicies: List<String> = listOf("default"),
        connected: Boolean = true,
        lease: LeaseState = LeaseState.HELD,
        safety: Boolean = false,
        inSession: Boolean = true,
        pending: String? = null,
        moving: Boolean = false,
        skillLocked: Boolean = false,
        skillBusy: Boolean = false,
        protectFailed: Boolean = false,
        resetting: Boolean = false,
        view: ControlCameraView = ControlCameraView.THIRD
    ): ControlWorkspaceInput = ControlWorkspaceInput(
        connected = connected,
        skillState = skill(state, activePolicy, availablePolicies, resetting = resetting),
        leaseState = lease,
        safetyModalVisible = safety,
        inSession = inSession,
        requestPendingLabel = pending,
        movingInput = moving,
        skillLocked = skillLocked,
        skillBusy = skillBusy,
        protectFailed = protectFailed,
        view = view
    )

    @Test
    fun modeMappingComesOnlyFromDeployPolicy() {
        assertEquals(ControlMotionKind.WALK, ControlWorkspacePolicy.modeUi(skill(activePolicy = "default")).motion)
        assertEquals("行走", ControlWorkspacePolicy.modeUi(skill(activePolicy = "default")).label)
        assertEquals(ControlMotionKind.RUN, ControlWorkspacePolicy.modeUi(skill(activePolicy = "amp")).motion)
        assertEquals("奔跑", ControlWorkspacePolicy.modeUi(skill(activePolicy = "amp")).label)
        assertEquals(ControlMotionKind.FOLLOW, ControlWorkspacePolicy.modeUi(skill(activePolicy = "soft")).motion)
        assertEquals("跟随", ControlWorkspacePolicy.modeUi(skill(activePolicy = "soft")).label)

        // 未上报/未知策略不伪造模式标签。
        val beyond = ControlWorkspacePolicy.modeUi(
            skill(activePolicy = "beyondmimic", availablePolicies = listOf("beyondmimic"))
        )
        assertNull(beyond.motion)
        assertFalse(beyond.hasMode)
        assertEquals("beyondmimic", beyond.label)
        assertEquals("beyondmimic", beyond.strategyText)

        val blank = ControlWorkspacePolicy.modeUi(
            SkillState.newBuilder().setState("inference").build()
        )
        assertNull(blank.motion)
        assertEquals("策略未上报", blank.label)
        assertEquals("未上报", blank.strategyText)
    }

    @Test
    fun modeOptionsOnlyListDeployReportedKnownPoliciesPlusActive() {
        val ui = ControlWorkspacePolicy.modeUi(
            skill(
                activePolicy = "default",
                availablePolicies = listOf("default", "wave", "dance0", "soft")
            )
        )
        assertEquals(listOf("default", "soft"), ui.options.map { it.policy })
        assertTrue(ui.options.first().selected)
        assertTrue(ui.options.all { it.known })

        val unknownActive = ControlWorkspacePolicy.modeUi(
            skill(activePolicy = "beyondmimic", availablePolicies = listOf("default", "beyondmimic"))
        )
        assertEquals(listOf("default", "beyondmimic"), unknownActive.options.map { it.policy })
        assertFalse(unknownActive.options.first { it.policy == "default" }.selected)
        assertTrue(unknownActive.options.first { it.policy == "beyondmimic" }.selected)
        assertFalse(unknownActive.options.first { it.policy == "beyondmimic" }.known)
    }

    @Test
    fun stepperRolesAndKeycapsFollowRealRobotTransitions() {
        val disabled = ControlWorkspacePolicy.derive(input(state = "disabled"))
        assertEquals(ControlStep.DISABLED, disabled.step)
        assertEquals(ControlStepperRole.ACTIVE, disabled.roles[ControlStep.DISABLED])
        assertEquals(ControlStepperRole.NEXT, disabled.roles[ControlStep.ENABLED])
        assertEquals(ControlStepperRole.LOCKED, disabled.roles[ControlStep.RESET])
        assertEquals(ControlStep.ENABLED, disabled.keycapA)
        assertNull(disabled.keycapB)

        val enabled = ControlWorkspacePolicy.derive(input(state = "enabled"))
        assertEquals(ControlStep.ENABLED, enabled.step)
        assertEquals(ControlStepperRole.ACTIVE, enabled.roles[ControlStep.ENABLED])
        assertEquals(ControlStepperRole.NEXT, enabled.roles[ControlStep.RESET])
        assertEquals(ControlStepperRole.BACK, enabled.roles[ControlStep.DISABLED])
        assertEquals(ControlStep.RESET, enabled.keycapA)
        assertEquals(ControlStep.DISABLED, enabled.keycapB)

        val reset = ControlWorkspacePolicy.derive(input(state = "reset"))
        assertEquals(ControlStep.RESET, reset.step)
        assertEquals(ControlStepperRole.NEXT, reset.roles[ControlStep.INFERENCE])
        assertEquals(ControlStepperRole.BACK, reset.roles[ControlStep.DISABLED])
        // 机器人没有“复位直接回到使能”的命令，该转移保持锁定而不是伪造。
        assertEquals(ControlStepperRole.LOCKED, reset.roles[ControlStep.ENABLED])
        assertNull(ControlWorkspacePolicy.transitionPlan(RobotBodyState.RESET, ControlStep.ENABLED))

        val inference = ControlWorkspacePolicy.derive(input(state = "inference"))
        assertEquals(ControlStep.INFERENCE, inference.step)
        assertEquals(ControlStepperRole.BACK, inference.roles[ControlStep.RESET])
        assertEquals(ControlStepperRole.BACK, inference.roles[ControlStep.DISABLED])
        assertNull(inference.keycapA)
        assertEquals(ControlStep.RESET, inference.keycapB)
    }

    @Test
    fun resettingIsShownAsResetActiveButTransitionsLocked() {
        val resetting = ControlWorkspacePolicy.derive(input(state = "enabled", resetting = true))
        assertEquals(RobotBodyState.RESETTING, resetting.body.state)
        assertEquals(ControlStep.RESET, resetting.step)
        assertEquals(ControlStepperRole.ACTIVE, resetting.roles[ControlStep.RESET])
        ControlStep.entries.filter { it != ControlStep.RESET }.forEach { step ->
            assertEquals(ControlStepperRole.LOCKED, resetting.roles[step])
        }
        assertEquals(ControlStepperRole.LOCKED, resetting.roles[ControlStep.INFERENCE])
        assertFalse(resetting.canRequestState)
    }

    @Test
    fun transitionPlansUseRealControlButtonsAndConfirmations() {
        val enable = ControlWorkspacePolicy.transitionPlan(RobotBodyState.DISABLED, ControlStep.ENABLED)!!
        assertEquals(GamepadButton.X, enable.pulseButton)
        assertNull(enable.confirmKind)
        assertEquals(setOf(RobotBodyState.ENABLED), enable.expectedBody)

        val reset = ControlWorkspacePolicy.transitionPlan(RobotBodyState.ENABLED, ControlStep.RESET)!!
        assertEquals(GamepadButton.A, reset.pulseButton)
        assertEquals(ControlConfirmKind.RESET_CLEAR, reset.confirmKind)
        assertEquals(setOf(RobotBodyState.RESET), reset.expectedBody)
        assertTrue(reset.timeoutMs >= 10_000L)

        val inference = ControlWorkspacePolicy.transitionPlan(RobotBodyState.RESET, ControlStep.INFERENCE)!!
        assertEquals(GamepadButton.B, inference.pulseButton)
        assertNull(inference.confirmKind)

        // 退出推理会让关节回到站立准备姿态，同样必须确认周围无人后再发 B 脉冲。
        val exitInference = ControlWorkspacePolicy.transitionPlan(RobotBodyState.INFERENCE, ControlStep.RESET)!!
        assertEquals(GamepadButton.B, exitInference.pulseButton)
        assertEquals(ControlConfirmKind.RESET_CLEAR, exitInference.confirmKind)

        val disableEnabled = ControlWorkspacePolicy.transitionPlan(RobotBodyState.ENABLED, ControlStep.DISABLED)!!
        assertEquals(GamepadButton.X, disableEnabled.pulseButton)
        assertEquals(ControlConfirmKind.DISABLE_FROM_ENABLED, disableEnabled.confirmKind)

        val disableReset = ControlWorkspacePolicy.transitionPlan(RobotBodyState.RESET, ControlStep.DISABLED)!!
        assertEquals(GamepadButton.X, disableReset.pulseButton)
        assertEquals(ControlConfirmKind.DISABLE_HANG_SUPPORT, disableReset.confirmKind)

        val disableInference = ControlWorkspacePolicy.transitionPlan(RobotBodyState.INFERENCE, ControlStep.DISABLED)!!
        assertEquals(GamepadButton.X, disableInference.pulseButton)
        assertEquals(ControlConfirmKind.DISABLE_HANG_SUPPORT, disableInference.confirmKind)
    }

    @Test
    fun serverStopLatchDrivesStoppedLockedGateMaskAndUnlockEntry() {
        val inference = skill(state = "inference")
        val unlatched = ControlWorkspacePolicy.workspaceInput(
            connected = true,
            skillState = inference,
            leaseState = LeaseState.HELD,
            stopFeedback = StopFeedbackState(),
            controlStopLatched = false
        )
        assertFalse(unlatched.stoppedLocked)
        assertTrue(ControlWorkspacePolicy.derive(unlatched).canDrive)

        val latched = ControlWorkspacePolicy.workspaceInput(
            connected = true,
            skillState = inference,
            leaseState = LeaseState.HELD,
            stopFeedback = StopFeedbackState(),
            controlStopLatched = true
        )
        assertTrue(latched.stoppedLocked)
        val ui = ControlWorkspacePolicy.derive(latched)
        assertTrue(ui.input.stoppedLocked)
        assertFalse(ui.canDrive)
        assertEquals("机器人已停止并锁定操控，请先解除停止", ui.rejectReason)
        assertFalse(ui.canRequestState)
        assertFalse(ui.canReturnHome)
        assertFalse(ui.viewSwitchEnabled)
        assertEquals("已停止 · 操控已锁定", ui.alert)
        assertTrue(ui.stage.frozen)
        assertTrue(ui.stage.anomaly)
        ControlStep.entries.filter { it != ControlStep.INFERENCE }.forEach { step ->
            assertEquals(ControlStepperRole.LOCKED, ui.roles[step])
        }

        val locallyLocked = ControlWorkspacePolicy.workspaceInput(
            connected = true,
            skillState = inference,
            leaseState = LeaseState.HELD,
            stopFeedback = StopFeedbackState(stoppedLocked = true),
            controlStopLatched = false
        )
        assertTrue(locallyLocked.stoppedLocked)
        assertTrue(ControlWorkspacePolicy.derive(locallyLocked).input.stoppedLocked)
    }

    @Test
    fun confirmationCopyMatchesPrototype() {
        assertEquals("确认周围无人", ControlConfirmKind.RESET_CLEAR.title)
        assertTrue(ControlConfirmKind.RESET_CLEAR.body.contains("关节将移动"))
        assertEquals("确认周围无人，进入复位", ControlConfirmKind.RESET_CLEAR.confirmLabel)
        assertEquals("确认失能", ControlConfirmKind.DISABLE_FROM_ENABLED.title)
        assertTrue(ControlConfirmKind.DISABLE_FROM_ENABLED.body.contains("吊绳"))
        assertEquals("确认已挂好吊绳", ControlConfirmKind.DISABLE_HANG_SUPPORT.title)
        assertEquals("已挂好吊绳，确认失能", ControlConfirmKind.DISABLE_HANG_SUPPORT.confirmLabel)
    }

    @Test
    fun confirmationRequiresFreshStateMatchingTarget() {
        val plan = ControlWorkspacePolicy.transitionPlan(RobotBodyState.ENABLED, ControlStep.RESET)!!
        assertFalse(ControlWorkspacePolicy.confirmed(skill("enabled"), plan))
        assertFalse(ControlWorkspacePolicy.confirmed(skill("reset", stale = true), plan))
        assertFalse(ControlWorkspacePolicy.confirmed(null, plan))
        assertTrue(ControlWorkspacePolicy.confirmed(skill("reset"), plan))
    }

    @Test
    fun driveGateRequiresInferenceKnownModeLeaseAndNoBlockers() {
        val inference = input(state = "inference")
        assertTrue(ControlWorkspacePolicy.derive(inference).canDrive)

        // amp / soft 同样可驾驶（动画复用行走）。
        assertTrue(ControlWorkspacePolicy.derive(input(state = "inference", activePolicy = "amp")).canDrive)
        assertTrue(ControlWorkspacePolicy.derive(input(state = "inference", activePolicy = "soft", availablePolicies = listOf("soft"))).canDrive)

        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled")).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", connected = false)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", lease = LeaseState.IDLE)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", safety = true)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", pending = "使能")).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", skillLocked = true)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", skillBusy = true)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", inSession = false)).canDrive)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "inference", activePolicy = "beyondmimic", availablePolicies = listOf("beyondmimic"))).canDrive)

        val disabledUi = ControlWorkspacePolicy.derive(input(state = "disabled"))
        assertTrue(disabledUi.rejectReason!!.contains("推理"))
        val noLease = ControlWorkspacePolicy.derive(input(state = "inference", lease = LeaseState.IDLE))
        assertEquals(ControlLeaseUiPolicy.NO_LEASE_MESSAGE, noLease.rejectReason)
        val safety = ControlWorkspacePolicy.derive(input(state = "inference", safety = true))
        assertEquals("请先完成首次控制安全须知确认", safety.rejectReason)
    }

    @Test
    fun stateRequestGateRequiresLeaseConnectionAndNoOpenTransition() {
        assertTrue(ControlWorkspacePolicy.derive(input(state = "disabled")).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled", connected = false)).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled", lease = LeaseState.IDLE)).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled", safety = true)).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled", pending = "使能")).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "disabled", skillLocked = true)).canRequestState)
        assertFalse(ControlWorkspacePolicy.derive(input(state = "evil")).canRequestState)
    }

    @Test
    fun movingLocksStateTransitionsAndReturnHome() {
        val moving = ControlWorkspacePolicy.derive(input(state = "inference", moving = true))
        assertEquals(ControlStepperRole.LOCKED, moving.roles[ControlStep.RESET])
        assertEquals(ControlStepperRole.LOCKED, moving.roles[ControlStep.DISABLED])
        assertFalse(moving.canReturnHome)
        assertEquals("机器人运动中，请先停止运动", moving.returnHomeRejectReason)
        assertEquals(ControlStepperRole.ACTIVE, moving.roles[ControlStep.INFERENCE])

        val idle = ControlWorkspacePolicy.derive(input(state = "inference"))
        assertTrue(idle.canReturnHome)
        assertFalse(idle.viewSwitchEnabled.not())
        val unknown = ControlWorkspacePolicy.derive(input(state = "evil"))
        assertNull(unknown.step)
        assertFalse(unknown.viewSwitchEnabled)
        assertTrue(unknown.stateUnknown)
        ControlStep.entries.forEach { assertEquals(ControlStepperRole.LOCKED, unknown.roles[it]) }
    }

    @Test
    fun stageAnimationPlaysOnlyInInferenceWithKnownModeAndMoveInput() {
        val movingDefault = ControlWorkspacePolicy.derive(input(state = "inference", moving = true))
        assertTrue(movingDefault.stage.motionActive)
        assertFalse(movingDefault.stage.frozen)
        assertFalse(movingDefault.stage.anomaly)

        assertTrue(ControlWorkspacePolicy.derive(input(state = "inference", moving = true, activePolicy = "amp")).stage.motionActive)
        assertTrue(ControlWorkspacePolicy.derive(input(state = "inference", moving = true, activePolicy = "soft", availablePolicies = listOf("soft"))).stage.motionActive)

        // 推理待机（无输入）、失能/使能/复位都冻结。
        listOf("disabled", "enabled", "reset", "inference").forEach { state ->
            val ui = ControlWorkspacePolicy.derive(input(state = state, moving = false))
            assertFalse(ui.stage.motionActive)
            assertTrue(ui.stage.frozen)
        }
        // 未知策略 / 未持权 / 异常冻结且异常标记正确。
        val unknownMode = ControlWorkspacePolicy.derive(
            input(state = "inference", moving = true, activePolicy = "beyondmimic", availablePolicies = listOf("beyondmimic"))
        )
        assertFalse(unknownMode.stage.motionActive)
        assertTrue(unknownMode.stage.frozen)

        val disconnected = ControlWorkspacePolicy.derive(input(state = "inference", moving = true, connected = false))
        assertTrue(disconnected.stage.frozen)
        assertTrue(disconnected.stage.anomaly)

        val stale = ControlWorkspaceInput(
            connected = true,
            skillState = skill(state = "inference", stale = true),
            leaseState = LeaseState.HELD,
            movingInput = true
        )
        val staleUi = ControlWorkspacePolicy.derive(stale)
        assertTrue(staleUi.stage.frozen)
        assertTrue(staleUi.stage.anomaly)
        assertTrue(staleUi.stateUnknown)
        // 普通状态过期默认静默后台同步，不立即弹错误遮罩。
        assertFalse(staleUi.stateErrorVisible)
        assertTrue(staleUi.staleSyncing)
        assertNull(staleUi.alert)

        val staleError = ControlWorkspacePolicy.derive(stale.copy(staleSyncError = true))
        assertTrue(staleError.stateErrorVisible)
        assertFalse(staleError.staleSyncing)
        assertEquals("状态过期 · 请重新同步", staleError.alert)
    }

    @Test
    fun inputMovingDetectionUsesUnitCircleDeadzoneThresholds() {
        assertFalse(ControlWorkspacePolicy.isMovingInput(ControlSnapshot()))
        assertFalse(ControlWorkspacePolicy.isMovingInput(ControlSnapshot(axes = AxesState.ZERO)))
        assertTrue(
            ControlWorkspacePolicy.isMovingInput(
                ControlSnapshot(axes = AxesState(lx = 0.2f, ly = 0.1f))
            )
        )
        assertTrue(
            ControlWorkspacePolicy.isMovingInput(
                ControlSnapshot(axes = AxesState(lt = 0.1f))
            )
        )
        assertTrue(
            ControlWorkspacePolicy.isMovingInput(
                ControlSnapshot(buttons = setOf(GamepadButton.RT))
            )
        )
    }

    private fun inference(
        state: InferenceStatus.State,
        policy: String = "beyondmimic"
    ): InferenceStatus = InferenceStatus.newBuilder()
        .setState(state)
        .setPolicy(policy)
        .build()

    @Test
    fun staleStateWithTerminatedInferenceShowsInferenceTerminatedInsteadOfStale() {
        val stopped = ControlWorkspaceInput(
            connected = true,
            skillState = skill(state = "inference", stale = true),
            inference = inference(InferenceStatus.State.STATE_STOPPED),
            leaseState = LeaseState.HELD
        )
        val stoppedUi = ControlWorkspacePolicy.derive(stopped)
        assertTrue(stoppedUi.stateUnknown)
        assertTrue(stoppedUi.stateErrorVisible)
        assertFalse(stoppedUi.staleSyncing)
        assertEquals("推理进程已终止", stoppedUi.inferenceTerminated?.title)
        assertTrue(stoppedUi.inferenceTerminated!!.description.contains("重新启动推理进程"))
        assertEquals("推理进程已终止 · 请重新启动推理", stoppedUi.alert)
        assertEquals("推理进程已终止，请重新启动推理进程", stoppedUi.rejectReason)

        val exited = ControlWorkspacePolicy.derive(
            stopped.copy(inference = inference(InferenceStatus.State.STATE_EXITED))
        )
        assertEquals("推理进程已终止", exited.inferenceTerminated?.title)

        val failed = ControlWorkspacePolicy.derive(
            stopped.copy(inference = inference(InferenceStatus.State.STATE_FAILED))
        )
        assertEquals("推理进程启动失败", failed.inferenceTerminated?.title)
        assertEquals("推理进程启动失败 · 请重新启动推理", failed.alert)

        // 推理仍活着但状态过期时静默后台同步，不误报进程终止，也不立即弹错误。
        val running = ControlWorkspacePolicy.derive(
            stopped.copy(inference = inference(InferenceStatus.State.STATE_RUNNING))
        )
        assertNull(running.inferenceTerminated)
        assertFalse(running.stateErrorVisible)
        assertTrue(running.staleSyncing)
        assertNull(running.alert)

        val noInference = ControlWorkspacePolicy.derive(stopped.copy(inference = null))
        assertNull(noInference.inferenceTerminated)
    }

    @Test
    fun freshStateDoesNotShowInferenceTerminated() {
        val fresh = ControlWorkspaceInput(
            connected = true,
            skillState = skill(state = "disabled"),
            inference = inference(InferenceStatus.State.STATE_STOPPED),
            leaseState = LeaseState.HELD
        )
        val ui = ControlWorkspacePolicy.derive(fresh)
        assertFalse(ui.stateUnknown)
        assertNull(ui.inferenceTerminated)
    }
}
