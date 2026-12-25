// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.InferenceStatus

class GlobalStatusModelTest {

    private fun skill(
        state: String = "disabled",
        stale: Boolean = false,
        missing: Boolean = false
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setStale(stale)
        .setMissing(missing)
        .build()

    // ---------------- Battery thresholds ----------------

    @Test
    fun batteryPercentNormalizesUnavailableHonestly() {
        assertNull(BatteryAlertPolicy.normalizedPercent(null))
        assertNull(BatteryAlertPolicy.normalizedPercent(-0.1f))
        assertNull(BatteryAlertPolicy.normalizedPercent(-1f))
        assertNull(BatteryAlertPolicy.normalizedPercent(Float.NaN))
        assertNull(BatteryAlertPolicy.normalizedPercent(Float.POSITIVE_INFINITY))
        assertEquals(0, BatteryAlertPolicy.normalizedPercent(0f))
        assertEquals(82, BatteryAlertPolicy.normalizedPercent(82.4f))
        assertEquals(100, BatteryAlertPolicy.normalizedPercent(100f))
        assertEquals(100, BatteryAlertPolicy.normalizedPercent(120f))
    }

    @Test
    fun batteryTwoLevelThresholdsMatchHtml20And10() {
        assertEquals(BatteryAlertLevel.NORMAL, BatteryAlertPolicy.level(21))
        assertEquals(BatteryAlertLevel.LOW, BatteryAlertPolicy.level(20))
        assertEquals(BatteryAlertLevel.LOW, BatteryAlertPolicy.level(11))
        assertEquals(BatteryAlertLevel.CRITICAL, BatteryAlertPolicy.level(10))
        assertEquals(BatteryAlertLevel.CRITICAL, BatteryAlertPolicy.level(0))
        assertNull(BatteryAlertPolicy.level(null))
        assertNull(BatteryAlertPolicy.alertText(BatteryAlertLevel.NORMAL))
        assertEquals("机器人电量偏低", BatteryAlertPolicy.alertText(BatteryAlertLevel.LOW))
        assertEquals("电量极低 · 请尽快结束控制", BatteryAlertPolicy.alertText(BatteryAlertLevel.CRITICAL))
    }

    @Test
    fun globalStatusComputesBatteryAndAlertsAtBoundaries() {
        val low = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, batterySocPercent = 20f)
        )
        assertEquals(20, low.battery?.percent)
        assertEquals(BatteryAlertLevel.LOW, low.battery?.level)
        assertEquals(GlobalAlertKind.BATTERY_LOW, low.alert?.kind)
        assertEquals("机器人电量偏低", low.alert?.text)
        assertEquals(GlobalStatusTone.WARN, low.alert?.tone)

        val critical = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, batterySocPercent = 10f)
        )
        assertEquals(BatteryAlertLevel.CRITICAL, critical.battery?.level)
        assertEquals(GlobalAlertKind.BATTERY_CRITICAL, critical.alert?.kind)
        assertEquals("电量极低 · 请尽快结束控制", critical.alert?.text)
        assertEquals(GlobalStatusTone.DANGER, critical.alert?.tone)

        val normal = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, batterySocPercent = 21f)
        )
        assertEquals(BatteryAlertLevel.NORMAL, normal.battery?.level)
        assertNull(normal.alert)

        val unavailable = GlobalStatusPolicy.derive(GlobalStatusInput(connected = true))
        assertNull(unavailable.battery)
        assertNull(unavailable.alert)
    }

    @Test
    fun batteryIsHiddenWhenDisconnectedOrUnavailable() {
        val disconnected = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = false, batterySocPercent = 5f)
        )
        assertNull(disconnected.battery)
        assertNull(disconnected.alert)

        val negative = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, batterySocPercent = -1f)
        )
        assertNull(negative.battery)
        assertNull(negative.alert)
    }

    // ---------------- Alert priority ----------------

    @Test
    fun alertPriorityFollowsHtmlOrder() {
        fun kind(input: GlobalStatusInput): GlobalAlertKind? =
            GlobalStatusPolicy.derive(input).alert?.kind

        val allFaults = GlobalStatusInput(
            connected = true,
            stopUnconfirmed = true,
            stopPending = true,
            protectFailed = true,
            stateUnknown = true,
            stoppedLocked = true,
            validationError = true,
            batterySocPercent = 5f
        )
        assertEquals(
            GlobalAlertKind.DISCONNECTED,
            kind(allFaults.copy(disconnectedInSession = true))
        )
        assertEquals(GlobalAlertKind.STOP_UNCONFIRMED, kind(allFaults))
        assertEquals(
            GlobalAlertKind.STOP_PENDING,
            kind(allFaults.copy(stopUnconfirmed = false))
        )
        assertEquals(
            GlobalAlertKind.PROTECT_FAILED,
            kind(allFaults.copy(stopUnconfirmed = false, stopPending = false))
        )
        assertEquals(
            GlobalAlertKind.STATE_UNKNOWN,
            kind(allFaults.copy(stopUnconfirmed = false, stopPending = false, protectFailed = false))
        )
        assertEquals(
            GlobalAlertKind.STOPPED_LOCKED,
            kind(
                allFaults.copy(
                    stopUnconfirmed = false,
                    stopPending = false,
                    protectFailed = false,
                    stateUnknown = false
                )
            )
        )
        assertEquals(
            GlobalAlertKind.VALIDATION_ERROR,
            kind(
                allFaults.copy(
                    stopUnconfirmed = false,
                    stopPending = false,
                    protectFailed = false,
                    stateUnknown = false,
                    stoppedLocked = false
                )
            )
        )
        assertEquals(
            GlobalAlertKind.BATTERY_CRITICAL,
            kind(GlobalStatusInput(connected = true, batterySocPercent = 10f))
        )
        assertEquals(
            GlobalAlertKind.BATTERY_LOW,
            kind(GlobalStatusInput(connected = true, batterySocPercent = 20f))
        )
        assertNull(kind(GlobalStatusInput(connected = true, batterySocPercent = 21f)))
    }

    @Test
    fun stopPendingIsSuppressedOnControlPage() {
        val input = GlobalStatusInput(connected = true, stopPending = true)
        assertEquals(
            GlobalAlertKind.STOP_PENDING,
            GlobalStatusPolicy.derive(input.copy(onControl = false)).alert?.kind
        )
        assertNull(GlobalStatusPolicy.derive(input.copy(onControl = true)).alert)
    }

    @Test
    fun disconnectedInSessionAlertShowsEvenWhenTransportOffline() {
        val ui = GlobalStatusPolicy.derive(
            GlobalStatusInput(
                connected = false,
                disconnectedInSession = true,
                batterySocPercent = 5f
            )
        )
        assertEquals(GlobalAlertKind.DISCONNECTED, ui.alert?.kind)
        assertEquals("连接已中断 · 状态未知", ui.alert?.text)
        assertEquals(GlobalStatusTone.DANGER, ui.alert?.tone)
        assertNull(ui.battery)
    }

    @Test
    fun stateLabelOverridesValidationAndUnknownOnlyWhenConnected() {
        val validation = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, validationError = true)
        )
        assertEquals("校验异常", validation.stateLabelOverride)
        assertTrue(validation.stateFault)

        val unknown = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = true, stateUnknown = true)
        )
        assertEquals("状态未知", unknown.stateLabelOverride)
        assertTrue(unknown.stateFault)

        val healthy = GlobalStatusPolicy.derive(GlobalStatusInput(connected = true))
        assertNull(healthy.stateLabelOverride)
        assertFalse(healthy.stateFault)

        val offline = GlobalStatusPolicy.derive(
            GlobalStatusInput(connected = false, validationError = true)
        )
        assertNull(offline.stateLabelOverride)
        assertFalse(offline.stateFault)
    }

    // ---------------- Factory mapping from real state ----------------


    private fun globalStatusInput(
        connected: Boolean = true,
        inSession: Boolean = true,
        uiState: UiState = UiState(),
        stopFeedback: StopFeedbackState = StopFeedbackState(),
        skillState: SkillState? = null,
        validationError: Boolean = false,
        batterySocPercent: Float? = null,
        onControl: Boolean = false
    ): GlobalStatusInput = ControlGlobalStatusFactory.from(
        state = RobotControlState(
            connectionStatus = if (connected) {
                ConnectionStatus.CONNECTED
            } else {
                ConnectionStatus.DISCONNECTED
            },
            inference = uiState.inference,
            protectFailed = uiState.protectFailed,
            protectionState = uiState.protectionState,
            stateUnknown = uiState.stateUnknown,
            stateSyncError = uiState.stateSyncError,
            controlStopLatched = uiState.controlStopLatched
        ),
        stopFeedback = stopFeedback,
        skillState = skillState,
        inSession = inSession,
        validationError = validationError,
        batterySocPercent = batterySocPercent,
        onControl = onControl
    )

    @Test
    fun factoryMapsStopProtectionUnknownLockedAndValidationState() {
        val stopPending = StopSafetyReducer.reduce(
            StopFeedbackState(),
            StopEvent.Requested("s1", 100L)
        )
        val pending = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(),
            stopFeedback = stopPending,
            skillState = skill(),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(pending.stopPending)
        assertFalse(pending.stopUnconfirmed)

        val unconfirmed = StopSafetyReducer.reduce(
            stopPending,
            StopEvent.TimedOut("s1", 200L)
        )
        val timedOut = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(),
            stopFeedback = unconfirmed,
            skillState = skill(),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(timedOut.stopUnconfirmed)

        val protectedUi = UiState(protectionState = ProtectionState.PROTECT_FAILED)
        val protectFailed = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = protectedUi,
            stopFeedback = StopFeedbackState(),
            skillState = skill(),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(protectFailed.protectFailed)
        assertEquals("失能失败 · 请现场排查", GlobalStatusPolicy.derive(protectFailed).alert?.text)

        val stale = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(),
            stopFeedback = StopFeedbackState(),
            skillState = skill("inference", stale = true),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        // 普通 stale 先静默后台同步，不触发全局告警；同步失败后才按未知处理。
        assertFalse(stale.stateUnknown)
        assertFalse(stale.inferenceTerminated)
        assertNull(GlobalStatusPolicy.derive(stale).alert)

        val staleError = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(stateSyncError = true),
            stopFeedback = StopFeedbackState(),
            skillState = skill("inference", stale = true),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(staleError.stateUnknown)
        assertEquals(
            GlobalAlertKind.STATE_UNKNOWN,
            GlobalStatusPolicy.derive(staleError).alert?.kind
        )

        val stoppedInference = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(
                inference = InferenceStatus.newBuilder()
                    .setState(InferenceStatus.State.STATE_STOPPED)
                    .setPolicy("beyondmimic")
                    .build()
            ),
            stopFeedback = StopFeedbackState(),
            skillState = skill("inference", stale = true),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(stoppedInference.stateUnknown)
        assertTrue(stoppedInference.inferenceTerminated)
        val stoppedStatus = GlobalStatusPolicy.derive(stoppedInference)
        assertEquals(GlobalAlertKind.INFERENCE_TERMINATED, stoppedStatus.alert?.kind)
        assertEquals("推理进程已终止 · 请重新启动", stoppedStatus.alert?.text)
        assertEquals("推理进程已终止", stoppedStatus.stateLabelOverride)
        assertTrue(stoppedStatus.stateFault)

        val runningStale = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(
                inference = InferenceStatus.newBuilder()
                    .setState(InferenceStatus.State.STATE_RUNNING)
                    .setPolicy("beyondmimic")
                    .build()
            ),
            stopFeedback = StopFeedbackState(),
            skillState = skill("inference", stale = true),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertFalse(runningStale.stateUnknown)
        assertFalse(runningStale.inferenceTerminated)
        assertNull(GlobalStatusPolicy.derive(runningStale).alert)

        val unknownState = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(),
            stopFeedback = StopFeedbackState(),
            skillState = skill("mystery"),
            validationError = false,
            batterySocPercent = 80f,
            onControl = false
        )
        assertTrue(unknownState.stateUnknown)

        val uninitialized = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(),
            stopFeedback = StopFeedbackState(),
            skillState = null,
            validationError = true,
            batterySocPercent = 80f,
            onControl = false
        )
        assertFalse(uninitialized.stateUnknown)
        assertTrue(uninitialized.validationError)

        val latched = globalStatusInput(
            connected = true,
            inSession = true,
            uiState = UiState(controlStopLatched = true),
            stopFeedback = StopFeedbackState(),
            skillState = skill("inference"),
            validationError = false,
            batterySocPercent = 80f,
            onControl = true
        )
        assertTrue(latched.stoppedLocked)

        val disconnected = globalStatusInput(
            connected = false,
            inSession = true,
            uiState = UiState(stateUnknown = true),
            stopFeedback = unconfirmed,
            skillState = null,
            validationError = false,
            batterySocPercent = 80f,
            onControl = true
        )
        assertTrue(disconnected.disconnectedInSession)
        assertEquals(
            GlobalAlertKind.DISCONNECTED,
            GlobalStatusPolicy.derive(disconnected).alert?.kind
        )
    }

    @Test
    fun inferenceTerminatedTakesPrecedenceOverGenericStateUnknown() {
        val status = GlobalStatusPolicy.derive(
            GlobalStatusInput(
                connected = true,
                inferenceTerminated = true,
                stateUnknown = true,
                validationError = true,
                batterySocPercent = 5f
            )
        )
        assertEquals(GlobalAlertKind.INFERENCE_TERMINATED, status.alert?.kind)
        assertEquals("推理进程已终止 · 请重新启动", status.alert?.text)
        assertEquals("推理进程已终止", status.stateLabelOverride)
        assertTrue(status.stateFault)
    }
}
