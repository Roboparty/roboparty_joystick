// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillState

class StopSafetyModelTest {

    private fun skill(
        state: String = "disabled",
        protectState: String = "",
        stale: Boolean = false,
        missing: Boolean = false
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setProtectState(protectState)
        .setStale(stale)
        .setMissing(missing)
        .build()

    // ---------------- Stop stages ----------------

    @Test
    fun stopFeedbackMovesThroughFourStagesInOrder() {
        var state = StopFeedbackState()
        state = StopSafetyReducer.reduce(state, StopEvent.Requested("s1", 100L, StopSource.BUTTON))
        assertEquals(StopStage.REQUEST_SENT, state.stage)
        var ui = StopFeedbackUiFactory.derive(state, connected = true)
        assertEquals(StopFeedbackMode.REQUEST_SENT, ui.mode)
        assertTrue(ui.steps[0].status == StopStepStatus.DONE)
        assertTrue(ui.steps[1].status == StopStepStatus.ACTIVE)
        assertFalse(ui.confirmed)
        assertEquals("停止中…", StopSafetyPolicy.stopButtonLabel(true, state))

        state = StopSafetyReducer.reduce(state, StopEvent.ServerReceived("s1", 200L))
        assertEquals(StopStage.RECEIVED, state.stage)
        assertEquals(200L, state.receivedAtMs)
        ui = StopFeedbackUiFactory.derive(state, connected = true)
        assertEquals(StopFeedbackMode.RECEIVED, ui.mode)
        assertTrue(ui.steps[1].status == StopStepStatus.DONE)
        assertTrue(ui.steps[2].status == StopStepStatus.PENDING)

        state = StopSafetyReducer.reduce(
            state,
            StopEvent.Confirmed("s1", 300L, softwareStopped = true)
        )
        assertEquals(StopStage.CONFIRMED, state.stage)
        assertTrue(state.stoppedLocked)
        ui = StopFeedbackUiFactory.derive(state, connected = true)
        assertEquals(StopFeedbackMode.CONFIRMED, ui.mode)
        assertTrue(ui.steps[2].status == StopStepStatus.DONE)
        assertFalse(ui.guideHardware)
        assertTrue(ui.stoppedLocked)
        assertEquals("停止运动", StopSafetyPolicy.stopButtonLabel(true, state))
    }

    @Test
    fun stopFailureAndTimeoutBecomeUnconfirmedWithHardwareGuide() {
        val sent = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 100L)
        )
        val timedOut = StopSafetyReducer.reduce(
            sent,
            StopEvent.TimedOut("s1", 16_100L)
        )
        assertEquals(StopStage.UNCONFIRMED, timedOut.stage)
        assertEquals("timeout", timedOut.reason)
        val ui = StopFeedbackUiFactory.derive(timedOut, connected = true)
        assertEquals(StopFeedbackMode.UNCONFIRMED, ui.mode)
        assertTrue(ui.guideHardware)
        assertTrue(ui.canRetry)
        assertTrue(ui.canResync)
        assertTrue(ui.steps[1].status == StopStepStatus.ERROR)
        assertTrue(ui.steps[2].status == StopStepStatus.ERROR)
        assertTrue(ui.steps[3].status == StopStepStatus.ERROR)

        val failed = StopSafetyReducer.reduce(
            StopSessionReceived,
            StopEvent.Failed("s2", 200L, "stop failed")
        )
        assertEquals(StopStage.UNCONFIRMED, failed.stage)
        assertEquals("stop failed", failed.reason)
    }

    private val StopSessionReceived = StopFeedbackState(
        stage = StopStage.RECEIVED,
        requestId = "s2",
        requestedAtMs = 100L
    )

    @Test
    fun lateOrMismatchedStopReceiptsAreIgnored() {
        val sent = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("new", 100L)
        )
        val afterOldReceipt = StopSafetyReducer.reduce(
            sent,
            StopEvent.ServerReceived("old", 200L)
        )
        assertEquals(StopStage.REQUEST_SENT, afterOldReceipt.stage)
        val afterOldConfirm = StopSafetyReducer.reduce(
            afterOldReceipt,
            StopEvent.Confirmed("old", 300L)
        )
        assertEquals(StopStage.REQUEST_SENT, afterOldConfirm.stage)
        assertFalse(afterOldConfirm.stoppedLocked)
        val afterOldFailure = StopSafetyReducer.reduce(
            afterOldConfirm,
            StopEvent.Failed("old", 400L, "late")
        )
        assertEquals(StopStage.REQUEST_SENT, afterOldFailure.stage)
    }

    @Test
    fun disconnectedStopIsUnreachableAndGuidesHardwareEstopOrHoist() {
        val sent = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 100L)
        )
        val disconnected = StopSafetyReducer.reduce(sent, StopEvent.Disconnected(150L))
        assertTrue(disconnected.unreachable)
        val ui = StopFeedbackUiFactory.derive(disconnected, connected = false)
        assertEquals(StopFeedbackMode.UNREACHABLE, ui.mode)
        assertTrue(ui.guideHardware)
        assertTrue(ui.title!!.contains("无法送达"))
        val desc = ui.description!!
        assertTrue(desc.contains("硬件急停") && desc.contains("吊绳"))
        assertEquals("无法送达", StopSafetyPolicy.stopButtonLabel(false, disconnected))
        assertFalse(StopSafetyPolicy.isPending(disconnected))
        assertFalse(StopSafetyPolicy.isConfirmed(disconnected))
    }

    @Test
    fun clearedLockAndSessionResetReturnToIdle() {
        var state = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 1L)
        )
        state = StopSafetyReducer.reduce(state, StopEvent.Confirmed("s1", 2L))
        assertTrue(state.stoppedLocked)
        val cleared = StopSafetyReducer.reduce(state, StopEvent.LockCleared)
        assertEquals(StopStage.IDLE, cleared.stage)
        assertFalse(cleared.stoppedLocked)
        assertNull(cleared.requestId)
        val reset = StopSafetyReducer.reduce(cleared, StopEvent.SessionReset)
        assertEquals(StopFeedbackState(), reset)
    }

    @Test
    fun confirmedStopSurvivesLaterDisconnectWithoutTurningIntoUnreachable() {
        var state = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 100L)
        )
        state = StopSafetyReducer.reduce(state, StopEvent.ServerReceived("s1", 200L))
        state = StopSafetyReducer.reduce(state, StopEvent.Confirmed("s1", 300L))
        val disconnected = StopSafetyReducer.reduce(state, StopEvent.Disconnected(400L))
        assertEquals(StopStage.CONFIRMED, disconnected.stage)
        assertTrue(disconnected.unreachable)
        assertTrue(disconnected.stoppedLocked)
        assertTrue(StopSafetyPolicy.isConfirmed(disconnected))
        assertFalse(StopSafetyPolicy.isPending(disconnected))
        assertFalse(StopSafetyPolicy.isUnconfirmed(disconnected))
        // Confirmed stop must not become "无法送达".
        assertEquals("已确认停止", StopSafetyPolicy.stopButtonLabel(false, disconnected))
        assertEquals("已确认停止", StopSafetyPolicy.stopButtonLabel(false, state.copy(unreachable = true)))

        val ui = StopFeedbackUiFactory.derive(disconnected, connected = false)
        assertEquals(StopFeedbackMode.CONFIRMED, ui.mode)
        assertTrue(ui.confirmed)
        assertFalse(ui.unreachable)
        assertTrue(ui.connectionInterrupted)
        assertTrue(ui.title!!.contains("已确认停止"))
        assertEquals(StopStepStatus.DONE, ui.steps[0].status)
        assertEquals(StopStepStatus.DONE, ui.steps[1].status)
        assertEquals(StopStepStatus.DONE, ui.steps[2].status)
        assertEquals(StopStepStatus.PENDING, ui.steps[3].status)

        // Same result when connected flag is still true while state.unreachable is set.
        val uiTransient = StopFeedbackUiFactory.derive(disconnected, connected = true)
        assertEquals(StopFeedbackMode.CONFIRMED, uiTransient.mode)
        assertTrue(uiTransient.confirmed)
        assertFalse(uiTransient.unreachable)
        assertTrue(uiTransient.connectionInterrupted)

        // Reconnect clears the separate connection-interrupted truth, keeps confirmed stop.
        val restored = StopSafetyReducer.reduce(
            disconnected,
            StopEvent.ConnectionRestored(500L)
        )
        assertFalse(restored.unreachable)
        val uiRestored = StopFeedbackUiFactory.derive(restored, connected = true)
        assertEquals(StopFeedbackMode.CONFIRMED, uiRestored.mode)
        assertFalse(uiRestored.connectionInterrupted)
        assertEquals("停止运动", StopSafetyPolicy.stopButtonLabel(true, restored))
    }

    @Test
    fun onlyUnconfirmedOrPendingRequestStagesBecomeUnreachableOnDisconnect() {
        data class Case(
            val stage: StopStage,
            val expectedDisconnectedMode: StopFeedbackMode,
            val expectedLabel: String
        )

        val cases = listOf(
            Case(StopStage.IDLE, StopFeedbackMode.UNREACHABLE, "无法送达"),
            Case(StopStage.REQUEST_SENT, StopFeedbackMode.UNREACHABLE, "无法送达"),
            Case(StopStage.RECEIVED, StopFeedbackMode.UNREACHABLE, "无法送达"),
            Case(StopStage.UNCONFIRMED, StopFeedbackMode.UNREACHABLE, "无法送达"),
            Case(StopStage.CONFIRMED, StopFeedbackMode.CONFIRMED, "已确认停止")
        )
        cases.forEach { case ->
            val base = StopFeedbackState(
                stage = case.stage,
                requestId = if (case.stage == StopStage.IDLE) null else "s1",
                stoppedLocked = case.stage == StopStage.CONFIRMED
            )
            val disconnected = StopSafetyReducer.reduce(base, StopEvent.Disconnected(10L))
            assertTrue("stage=${case.stage}", disconnected.unreachable)
            val ui = StopFeedbackUiFactory.derive(disconnected, connected = false)
            assertEquals("stage=${case.stage}", case.expectedDisconnectedMode, ui.mode)
            assertTrue("stage=${case.stage}", ui.connectionInterrupted)
            assertEquals("stage=${case.stage}", case.expectedLabel, StopSafetyPolicy.stopButtonLabel(false, disconnected))
            if (case.stage == StopStage.CONFIRMED) {
                assertTrue(ui.confirmed)
                assertFalse(ui.unreachable)
                assertEquals(StopStepStatus.DONE, ui.steps[0].status)
                assertEquals(StopStepStatus.DONE, ui.steps[1].status)
                assertEquals(StopStepStatus.DONE, ui.steps[2].status)
            } else {
                assertFalse(ui.confirmed)
                assertTrue(ui.unreachable)
                assertTrue(ui.title!!.contains("无法送达"))
                if (case.stage == StopStage.IDLE) {
                    assertEquals(StopStepStatus.ERROR, ui.steps[0].status)
                    assertEquals(StopStepStatus.PENDING, ui.steps[1].status)
                } else {
                    assertEquals(StopStepStatus.DONE, ui.steps[0].status)
                    assertEquals(
                        if (case.stage == StopStage.RECEIVED) StopStepStatus.DONE
                        else StopStepStatus.ERROR,
                        ui.steps[1].status
                    )
                    assertEquals(StopStepStatus.ERROR, ui.steps[2].status)
                }
            }
            // Reconnect never fakes confirmation for unreceived/pending stages.
            val restored = StopSafetyReducer.reduce(
                disconnected,
                StopEvent.ConnectionRestored(20L)
            )
            assertFalse(restored.unreachable)
            val restoredStage = when (case.stage) {
                StopStage.CONFIRMED -> StopStage.CONFIRMED
                StopStage.IDLE -> StopStage.IDLE
                else -> StopStage.UNCONFIRMED
            }
            assertEquals("stage=${case.stage}", restoredStage, restored.stage)
        }
    }

    @Test
    fun stopTimeoutIsLongerThanServerSigtermPlusSigkill() {
        // PolicyDriver.stop waits 5s for SIGTERM before SIGKILL; timeout must
        // cover that real flow plus margin.
        assertTrue(StopSafetyPolicy.STOP_CONFIRM_TIMEOUT_MS >= 10_000L)
    }

    // ---------------- A+B combo ----------------

    @Test
    fun abProgressFillsOverHoldWindowAndResetsOnReleaseOrTrigger() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        assertEquals(0f, arbiter.progress(0L))
        arbiter.onButton(GamepadButton.A, true, 100L)
        assertEquals(0f, arbiter.progress(200L))
        arbiter.onButton(GamepadButton.B, true, 300L)
        assertEquals(0f, arbiter.progress(300L))
        assertEquals(0.5f, arbiter.progress(800L), 0.0001f)
        assertEquals(1f, arbiter.progress(1_300L), 0.0001f)
        assertEquals(listOf(AbComboEvent.StopTriggered), arbiter.tick(1_300L))
        assertEquals(1f, arbiter.progress(2_000L), 0.0001f)
        arbiter.onButton(GamepadButton.B, false, 2_100L)
        assertEquals(0f, arbiter.progress(2_100L))
        arbiter.onButton(GamepadButton.A, false, 2_200L)
        assertEquals(0f, arbiter.progress(2_300L))
    }

    @Test
    fun abHeldFullSecondTriggersStopOnlyAtDeadline() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        assertTrue(arbiter.onButton(GamepadButton.A, true, 1_000L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.B, true, 1_100L).isEmpty())
        assertEquals(2_100L, arbiter.nextTriggerAtMs())
        assertTrue(arbiter.tick(2_099L).isEmpty())
        assertEquals(listOf(AbComboEvent.StopTriggered), arbiter.tick(2_100L))
        // Only once per hold.
        assertTrue(arbiter.tick(2_500L).isEmpty())
        // Releases after trigger are fully suppressed; both up resets.
        assertTrue(arbiter.onButton(GamepadButton.A, false, 2_600L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.B, false, 2_700L).isEmpty())
        assertNull(arbiter.nextTriggerAtMs())
        // New single A works normally after full release.
        assertTrue(arbiter.onButton(GamepadButton.A, true, 3_000L).isEmpty())
        assertEquals(
            listOf(AbComboEvent.SingleA),
            arbiter.onButton(GamepadButton.A, false, 3_050L)
        )
    }

    @Test
    fun abReleasedBeforeOneSecondCancelsComboWithoutTriggeringSingleKeys() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        assertTrue(arbiter.onButton(GamepadButton.A, true, 0L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.B, true, 100L).isEmpty())
        assertTrue(arbiter.tick(900L).isEmpty())
        // Both were down: releasing early cancels progress and must not fire A/B actions.
        assertTrue(arbiter.onButton(GamepadButton.B, false, 999L).isEmpty())
        assertNull(arbiter.nextTriggerAtMs())
        assertTrue(arbiter.onButton(GamepadButton.A, false, 1_200L).isEmpty())
        // No stop was triggered; a later standalone key still works.
        assertTrue(arbiter.tick(2_000L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.A, true, 2_100L).isEmpty())
        assertEquals(
            listOf(AbComboEvent.SingleA),
            arbiter.onButton(GamepadButton.A, false, 2_180L)
        )
    }

    @Test
    fun abReleasingOneKeyThenRepressingRestartsHoldWindow() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        arbiter.onButton(GamepadButton.A, true, 0L)
        arbiter.onButton(GamepadButton.B, true, 100L)
        assertTrue(arbiter.onButton(GamepadButton.A, false, 600L).isEmpty())
        assertNull(arbiter.nextTriggerAtMs())
        assertTrue(arbiter.onButton(GamepadButton.A, true, 1_500L).isEmpty())
        assertEquals(2_500L, arbiter.nextTriggerAtMs())
        assertTrue(arbiter.tick(2_400L).isEmpty())
        assertEquals(listOf(AbComboEvent.StopTriggered), arbiter.tick(2_500L))
    }

    @Test
    fun abLingeringComboSuppressesRepressUntilBothReleased() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        arbiter.onButton(GamepadButton.A, true, 0L)
        arbiter.onButton(GamepadButton.B, true, 0L)
        assertEquals(listOf(AbComboEvent.StopTriggered), arbiter.tick(1_000L))
        // A released while B remains held, then A pressed/released again: suppressed.
        assertTrue(arbiter.onButton(GamepadButton.A, false, 1_100L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.A, true, 1_200L).isEmpty())
        assertTrue(arbiter.tick(2_300L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.A, false, 2_400L).isEmpty())
        assertTrue(arbiter.onButton(GamepadButton.B, false, 2_500L).isEmpty())
        // Reset now.
        assertTrue(arbiter.onButton(GamepadButton.B, true, 2_600L).isEmpty())
        assertEquals(
            listOf(AbComboEvent.SingleB),
            arbiter.onButton(GamepadButton.B, false, 2_650L)
        )
    }

    @Test
    fun sequentialAThenBIsNotACombo() {
        val arbiter = AbComboArbiter(holdMs = 1_000L)
        arbiter.onButton(GamepadButton.A, true, 0L)
        assertEquals(
            listOf(AbComboEvent.SingleA),
            arbiter.onButton(GamepadButton.A, false, 80L)
        )
        arbiter.onButton(GamepadButton.B, true, 100L)
        assertTrue(arbiter.tick(1_500L).isEmpty())
        assertEquals(
            listOf(AbComboEvent.SingleB),
            arbiter.onButton(GamepadButton.B, false, 1_600L)
        )
    }

    // ---------------- Input loss / background ----------------

    @Test
    fun backgroundLockAndInputLossZeroInputsAndStopSendingUntilNeutral() {
        val bg = ControlInputSafetyPolicy.onLoss(InputLossCause.BACKGROUND)
        assertTrue(bg.zeroAllInputs)
        assertTrue(bg.stopSendingControl)
        assertTrue(bg.requireNeutralBeforeResume)
        assertTrue(bg.resetAbCombo)

        val lock = ControlInputSafetyPolicy.onLoss(InputLossCause.LOCKSCREEN)
        assertTrue(lock.zeroAllInputs)
        assertTrue(lock.stopSendingControl)

        val deviceLoss = ControlInputSafetyPolicy.onLoss(InputLossCause.DEVICE_DISCONNECTED)
        assertTrue(deviceLoss.zeroAllInputs)
        assertFalse(deviceLoss.stopSendingControl)

        assertFalse(ControlInputSafetyPolicy.shouldSendControl(connected = true, foreground = false))
        assertTrue(ControlInputSafetyPolicy.shouldSendControl(connected = true, foreground = true))
        assertFalse(ControlInputSafetyPolicy.shouldSendControl(connected = false, foreground = true))

        val resume = ControlInputSafetyPolicy.onResume()
        assertTrue(resume.zeroAllInputs)
        assertTrue(resume.requireNeutralBeforeResume)
        assertFalse(resume.stopSendingControl)

        val gate = InputRecenterGate()
        gate.latch()
        assertTrue(gate.requiresRecenter)
        assertFalse(gate.acceptAxes(AxesState(lx = 0.6f)))
        assertTrue(gate.requiresRecenter)
        assertTrue(gate.acceptAxes(AxesState.ZERO))
        assertFalse(gate.requiresRecenter)
        assertTrue(gate.acceptAxes(AxesState(lx = 0.6f)))
    }

    // ---------------- Protection four states ----------------

    @Test
    fun protectionStatesComeOnlyFromRealProtocolFields() {
        assertEquals(ProtectionState.NONE, ProtectionStatePolicy.fromSkillState(null))
        assertEquals(ProtectionState.NONE, ProtectionStatePolicy.fromSkillState(skill(state = "inference")))
        assertEquals(
            ProtectionState.PROTECTING,
            ProtectionStatePolicy.fromSkillState(skill(state = "inference", protectState = "protecting"))
        )
        assertEquals(
            ProtectionState.DISABLED,
            ProtectionStatePolicy.fromSkillState(skill(state = "disabled", protectState = "disabled"))
        )
        assertEquals(
            ProtectionState.PROTECT_FAILED,
            ProtectionStatePolicy.fromSkillState(skill(state = "enabled", protectState = "protect_failed"))
        )
        assertEquals(
            ProtectionState.UNKNOWN,
            ProtectionStatePolicy.fromSkillState(skill(state = "enabled", protectState = "unknown"))
        )
        // Stale/missing truth can never claim protection completed or failed.
        assertEquals(
            ProtectionState.UNKNOWN,
            ProtectionStatePolicy.fromSkillState(
                skill(state = "disabled", protectState = "disabled", stale = true)
            )
        )
        assertEquals(
            ProtectionState.UNKNOWN,
            ProtectionStatePolicy.fromSkillState(
                skill(state = "enabled", protectState = "protect_failed", missing = true)
            )
        )
        // protectFailed seam is true only for the real protect_failed state.
        assertTrue(ProtectionStatePolicy.protectFailed(ProtectionState.PROTECT_FAILED))
        assertFalse(ProtectionStatePolicy.protectFailed(ProtectionState.PROTECTING))
        assertFalse(ProtectionStatePolicy.protectFailed(ProtectionState.UNKNOWN))
        assertFalse(ProtectionStatePolicy.protectFailed(ProtectionState.DISABLED))
        assertFalse(ProtectionStatePolicy.protectFailed(ProtectionState.NONE))
        assertTrue(ProtectionStatePolicy.blocksMotion(ProtectionState.PROTECTING))
        assertTrue(ProtectionStatePolicy.blocksMotion(ProtectionState.PROTECT_FAILED))
        assertTrue(ProtectionStatePolicy.blocksMotion(ProtectionState.UNKNOWN))
        assertFalse(ProtectionStatePolicy.blocksMotion(ProtectionState.DISABLED))

        val titles = ProtectionState.entries
            .filter { it != ProtectionState.NONE }
            .associateWith { ProtectionStatePolicy.ui(it)!!.title }
        assertTrue(titles[ProtectionState.PROTECTING]!!.contains("保护中") ||
            titles[ProtectionState.PROTECTING]!!.contains("正在执行报错保护"))
        assertTrue(titles[ProtectionState.DISABLED]!!.contains("已失能"))
        assertTrue(titles[ProtectionState.PROTECT_FAILED]!!.contains("保护失败"))
        assertTrue(titles[ProtectionState.UNKNOWN]!!.contains("未知"))
        assertTrue(ProtectionStatePolicy.ui(ProtectionState.PROTECT_FAILED)!!.showResync)
        assertTrue(ProtectionStatePolicy.ui(ProtectionState.UNKNOWN)!!.showResync)
    }

    @Test
    fun stateRequestTimeoutUnknownOnlyClearsOnFreshResyncSnapshot() {
        var unknown = false
        assertEquals(false, unknown)
        unknown = StateUnknownPolicy.onRequestTimedOut()
        assertTrue(unknown)
        // Requesting resync does not locally clear unknown.
        assertEquals(false, StateUnknownPolicy.onResyncRequested())
        // Stale or missing snapshot does not clear unknown.
        assertTrue(
            StateUnknownPolicy.afterSkillState(
                currentUnknown = unknown,
                resyncPending = true,
                fresh = false,
                resyncRequestedForThisState = true
            )
        )
        // Without a pending resync, a normal fresh snapshot cannot fake recovery.
        assertTrue(
            StateUnknownPolicy.afterSkillState(
                currentUnknown = unknown,
                resyncPending = false,
                fresh = true,
                resyncRequestedForThisState = true
            )
        )
        // Fresh real robot snapshot after resync clears the explicit unknown flag.
        assertFalse(
            StateUnknownPolicy.afterSkillState(
                currentUnknown = unknown,
                resyncPending = true,
                fresh = true,
                resyncRequestedForThisState = true
            )
        )
    }

    @Test
    fun reconnectingAfterDisconnectDoesNotFakeStopConfirmation() {
        val sent = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 100L)
        )
        val disconnected = StopSafetyReducer.reduce(sent, StopEvent.Disconnected(150L))
        assertTrue(disconnected.unreachable)
        val restored = StopSafetyReducer.reduce(
            disconnected,
            StopEvent.ConnectionRestored(500L)
        )
        assertEquals(StopStage.UNCONFIRMED, restored.stage)
        assertEquals("disconnected", restored.reason)
        assertFalse(restored.unreachable)
        assertFalse(restored.stoppedLocked)

        val confirmed = StopSafetyReducer.reduce(sent, StopEvent.Confirmed("s1", 200L))
        val restoredConfirmed = StopSafetyReducer.reduce(
            StopSafetyReducer.reduce(confirmed, StopEvent.Disconnected(300L)),
            StopEvent.ConnectionRestored(500L)
        )
        assertEquals(StopStage.CONFIRMED, restoredConfirmed.stage)
        assertTrue(restoredConfirmed.stoppedLocked)
        assertFalse(restoredConfirmed.unreachable)
    }

    @Test
    fun stopFailureKeepsOriginalRobotBodyStateWithoutFakingTarget() {
        val original = SkillState.newBuilder()
            .setState("inference")
            .setActivePolicy("default")
            .addAvailablePolicies("default")
            .build()
        val failed = StopSafetyReducer.reduce(
            StopSafetyReducer.reduce(
                StopFeedbackState(),
                StopEvent.Requested("s1", 100L)
            ),
            StopEvent.Failed("s1", 200L, "stop failed")
        )
        val ws = ControlWorkspacePolicy.derive(
            ControlWorkspaceInput(
                connected = true,
                skillState = original,
                leaseState = LeaseState.HELD,
                inSession = true,
                stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(failed),
                stopPending = StopSafetyPolicy.isPending(failed),
                stoppedLocked = failed.stoppedLocked
            )
        )
        // Robot body truth is untouched (still inference), motion locked by unconfirmed stop.
        assertEquals(RobotBodyState.INFERENCE, ws.body.state)
        assertFalse(ws.canDrive)
        assertTrue(ws.stage.frozen)
        assertTrue(ws.stage.anomaly)
        assertEquals("未收到停止确认 · 请用现场急停", ws.alert)
        assertFalse(failed.stoppedLocked)
    }

    @Test
    fun workspaceProtectionStatesBlockMotionAndShowFourStateUi() {
        fun derive(state: ProtectionState): ControlWorkspaceUi =
            ControlWorkspacePolicy.derive(
                ControlWorkspaceInput(
                    connected = true,
                    skillState = skill("inference"),
                    leaseState = LeaseState.HELD,
                    inSession = true,
                    protectionState = state
                )
            )

        val protecting = derive(ProtectionState.PROTECTING)
        assertFalse(protecting.canDrive)
        assertTrue(protecting.stage.frozen)
        assertTrue(protecting.stage.anomaly)
        assertEquals("机器人正在执行报错保护", protecting.protection?.title)
        assertTrue(protecting.alert!!.contains("保护"))

        val failed = derive(ProtectionState.PROTECT_FAILED)
        assertFalse(failed.canDrive)
        assertTrue(failed.stage.anomaly)
        assertEquals("保护失败", failed.protection?.title)
        assertEquals("失能失败 · 请现场排查", failed.alert)
        assertFalse(failed.canRequestState)

        val unknown = derive(ProtectionState.UNKNOWN)
        assertFalse(unknown.canDrive)
        assertTrue(unknown.stage.frozen)
        assertTrue(unknown.stage.anomaly)
        assertTrue(unknown.protection!!.showResync)

        // Explicit stateUnknown lock (request timeout) behaves the same way.
        val timeoutUnknown = ControlWorkspacePolicy.derive(
            ControlWorkspaceInput(
                connected = true,
                skillState = skill("inference"),
                leaseState = LeaseState.HELD,
                inSession = true,
                stateUnknown = true
            )
        )
        assertFalse(timeoutUnknown.canDrive)
        assertTrue(timeoutUnknown.stage.frozen)
        assertTrue(timeoutUnknown.stage.anomaly)
        assertFalse(timeoutUnknown.canRequestState)
        assertEquals("状态未知 · 请重新同步", timeoutUnknown.alert)
    }

    @Test
    fun leaseReleaseDoesNotMeanStoppedOrDisabled() {
        val skill = SkillState.newBuilder()
            .setState("inference")
            .setActivePolicy("default")
            .addAvailablePolicies("default")
            .build()
        val ui = ControlWorkspacePolicy.derive(
            ControlWorkspaceInput(
                connected = true,
                skillState = skill,
                leaseState = LeaseState.IDLE,
                inSession = true
            )
        )
        assertEquals(RobotBodyState.INFERENCE, ui.body.state)
        assertFalse(ui.canDrive)
        assertNull(ui.alert)
        assertFalse(ui.stage.anomaly)
        assertEquals(ControlLeaseUiPolicy.NO_LEASE_MESSAGE, ui.rejectReason)
        assertFalse(ui.input.stopUnconfirmed)
        assertFalse(ui.input.stoppedLocked)
    }

    // ---------------- End control ----------------

    private fun startEvent(
        connected: Boolean = true,
        inSession: Boolean = true,
        validationFailed: Boolean = false,
        body: RobotBodyState = RobotBodyState.INFERENCE,
        stopStage: StopStage = StopStage.IDLE,
        stopUnconfirmed: Boolean = false,
        stateUnknown: Boolean = false,
        protectFailed: Boolean = false
    ) = EndControlEvent.Start(
        connected = connected,
        inSession = inSession,
        validationFailed = validationFailed,
        bodyState = body,
        stopStage = stopStage,
        stopUnconfirmed = stopUnconfirmed,
        stateUnknown = stateUnknown,
        protectFailed = protectFailed
    )

    @Test
    fun endControlStopsAndCompletesWithoutHoistOrDisableConfirm() {
        var t = EndControlReducer.reduce(EndControlState(), startEvent())
        assertTrue(t.state.active)
        assertEquals(EndControlStep.STOPPING, t.state.step)
        assertEquals(listOf(EndControlEffect.SendStopRequest), t.effects)

        // 停止确认意味着推理进程已被终止、电机析构失能：直接完成，不再弹确认。
        t = EndControlReducer.reduce(t.state, EndControlEvent.StopConfirmed(RobotBodyState.INFERENCE))
        assertEquals(EndControlStep.COMPLETED, t.state.step)
        assertFalse(t.state.active)
        assertFalse(t.state.awaitingHoistConfirm)
        assertEquals(listOf(EndControlEffect.CompleteSessionEnded), t.effects)
    }

    @Test
    fun endControlSkipsDisableWhenRobotAlreadyConfirmedDisabled() {
        var t = EndControlReducer.reduce(EndControlState(), startEvent(body = RobotBodyState.DISABLED))
        assertEquals(EndControlStep.COMPLETED, t.state.step)
        assertEquals(listOf(EndControlEffect.CompleteSessionEnded), t.effects)

        // 停止已确认后即使 SkillState 过期/未知，也视为已失能直接进 T-23。
        t = EndControlReducer.reduce(
            EndControlState(),
            startEvent(body = RobotBodyState.STALE, stopStage = StopStage.CONFIRMED, stateUnknown = true)
        )
        assertEquals(EndControlStep.COMPLETED, t.state.step)
        assertFalse(t.state.active)
        assertEquals(listOf(EndControlEffect.CompleteSessionEnded), t.effects)
    }

    @Test
    fun endControlBlocksUnsafeStatesAndUnconfirmedStop() {
        val disconnected = EndControlReducer.reduce(EndControlState(), startEvent(connected = false))
        assertEquals(EndControlStep.BLOCKED, disconnected.state.step)
        assertEquals(EndControlReducer.BLOCK_DISCONNECTED, disconnected.state.blockReason)

        val validation = EndControlReducer.reduce(EndControlState(), startEvent(validationFailed = true))
        assertEquals(EndControlReducer.BLOCK_VALIDATION, validation.state.blockReason)

        val noSession = EndControlReducer.reduce(EndControlState(), startEvent(inSession = false))
        assertEquals(EndControlReducer.BLOCK_NOT_SESSION, noSession.state.blockReason)

        val unknown = EndControlReducer.reduce(EndControlState(), startEvent(body = RobotBodyState.UNKNOWN))
        assertEquals(EndControlReducer.BLOCK_UNKNOWN, unknown.state.blockReason)

        val protect = EndControlReducer.reduce(EndControlState(), startEvent(protectFailed = true))
        assertEquals(EndControlReducer.BLOCK_PROTECT_FAILED, protect.state.blockReason)

        val unconfirmed = EndControlReducer.reduce(
            EndControlState(),
            startEvent(stopStage = StopStage.UNCONFIRMED, stopUnconfirmed = true)
        )
        assertEquals(EndControlReducer.BLOCK_STOP_UNCONFIRMED, unconfirmed.state.blockReason)
    }

    @Test
    fun endControlWaitsForInFlightStopThenCompletes() {
        val waiting = EndControlReducer.reduce(
            EndControlState(),
            startEvent(stopStage = StopStage.REQUEST_SENT)
        )
        assertTrue(waiting.state.active)
        assertEquals(EndControlStep.STOPPING, waiting.state.step)
        assertTrue(waiting.effects.isEmpty())

        val confirmed = EndControlReducer.reduce(
            waiting.state,
            EndControlEvent.StopConfirmed(RobotBodyState.INFERENCE)
        )
        assertEquals(EndControlStep.COMPLETED, confirmed.state.step)
        assertFalse(confirmed.state.active)
        assertEquals(listOf(EndControlEffect.CompleteSessionEnded), confirmed.effects)
    }

    @Test
    fun endControlLegacyDisablePathHandlesFailureWithoutFakeDisabled() {
        val disabling = EndControlState(active = true, step = EndControlStep.DISABLING)
        val failed = EndControlReducer.reduce(
            disabling,
            EndControlEvent.DisableFailed("robot rejected")
        )
        assertEquals(EndControlStep.BLOCKED, failed.state.step)
        assertFalse(failed.state.active)
        assertTrue(failed.effects.any { it is EndControlEffect.Blocked })
        assertFalse(failed.effects.any { it == EndControlEffect.CompleteSessionEnded })

        val timedOut = EndControlReducer.reduce(disabling, EndControlEvent.DisableTimedOut)
        assertEquals(EndControlStep.BLOCKED, timedOut.state.step)
        assertTrue(timedOut.effects.contains(EndControlEffect.RequestResync))
        assertFalse(timedOut.effects.contains(EndControlEffect.CompleteSessionEnded))
    }

    @Test
    fun endControlHoistConfirmCancelReturnsIdleButCannotCancelInFlightDisable() {
        val awaiting = EndControlState(active = true, step = EndControlStep.AWAIT_HOIST_CONFIRM)
        assertEquals(EndControlStep.AWAIT_HOIST_CONFIRM, awaiting.step)
        assertTrue(awaiting.awaitingHoistConfirm)
        val cancelled = EndControlReducer.reduce(awaiting, EndControlEvent.Cancel)
        assertEquals(EndControlStep.IDLE, cancelled.state.step)
        assertFalse(cancelled.state.active)

        val disabling = EndControlState(active = true, step = EndControlStep.DISABLING)
        val still = EndControlReducer.reduce(disabling, EndControlEvent.Cancel)
        assertEquals(EndControlStep.DISABLING, still.state.step)
        assertTrue(still.state.active)
    }

    @Test
    fun endControlBlocksStateUnknownAndProtectFailedExplicitFlags() {
        val unknown = EndControlReducer.reduce(
            EndControlState(),
            startEvent(stateUnknown = true)
        )
        assertEquals(EndControlReducer.BLOCK_UNKNOWN, unknown.state.blockReason)
        val protect = EndControlReducer.reduce(
            EndControlState(),
            startEvent(protectFailed = true)
        )
        assertEquals(EndControlReducer.BLOCK_PROTECT_FAILED, protect.state.blockReason)
        val unconfirmedFlag = EndControlReducer.reduce(
            EndControlState(),
            startEvent(stopUnconfirmed = true)
        )
        assertEquals(EndControlReducer.BLOCK_STOP_UNCONFIRMED, unconfirmedFlag.state.blockReason)
    }
}
