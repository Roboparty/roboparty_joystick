// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.AboutHardware
import com.gamepad.controller.data.model.AboutIdentity
import com.gamepad.controller.data.model.AboutKeys
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmFlowModelTest {

    private val allFeatures = CONFIRM_REQUIRED_CONTROL_FEATURES.toList()

    private fun identity(
        protocol: Int = 2,
        features: List<String> = allFeatures,
        tlsPin: String = "tls-pin",
        spki: String = "dev-spki",
        tlsEnabled: Boolean = true
    ) = DeviceIdentity(
        serial = "SN-1",
        machineId = "MACHINE-1",
        model = "RP1.3",
        hostname = "rp1-lab",
        spkiSha256 = spki,
        tlsSpkiSha256 = tlsPin,
        tlsEnabled = tlsEnabled,
        protocolVersion = protocol,
        features = features
    )

    private fun gateInput(
        identity: DeviceIdentity? = identity(),
        bindingPresent: Boolean = true,
        bindingTlsPin: String? = "tls-pin",
        bindingSpki: String? = "dev-spki",
        protocolVersion: Int? = null,
        features: Set<String> = emptySet(),
        speedSync: SpeedSyncState = SpeedSyncState.Unavailable,
        minProtocol: Int = 2,
        required: Set<String> = CONFIRM_REQUIRED_CONTROL_FEATURES
    ) = ConfirmGateInput(
        bindingPresent = bindingPresent,
        bindingTlsPin = bindingTlsPin,
        bindingDeviceSpki = bindingSpki,
        identity = identity,
        protocolVersion = protocolVersion,
        features = features,
        minProtocolVersion = minProtocol,
        requiredFeatures = required,
        speedSync = speedSync
    )

    private fun body(state: RobotBodyState, label: String) =
        RobotBodyStatusUi(state, label, label)

    private fun connectedState(
        speed: SpeedSyncState = SpeedSyncState.Unavailable
    ): ConfirmFlowState = ConfirmFlowReducer.reduce(
        ConfirmFlowState(),
        ConfirmFlowEvent.ValidationCompleted(
            connected = true,
            failure = null,
            speedSync = speed
        )
    )

    // ==================== 门禁 ====================

    @Test
    fun validHandshakePassesAllGatesWithoutFakingSpeedSync() {
        assertNull(RobotValidationGate.validate(gateInput()))
        val state = connectedState(SpeedSyncState.Unavailable)
        assertTrue(state.validated)
        assertTrue(state.canStartControl)
        assertEquals(0.8, state.effectiveMaxSpeedMps, 0.0001)

        val ui = ConfirmUiModelFactory.derive(state, body(RobotBodyState.DISABLED, "失能"))
        assertNotNull(ui.speedNote)
        assertTrue(ui.speedNote!!.contains("暂未接入"))
        assertTrue(ui.speedNote!!.contains("0.8 m/s"))
        assertTrue(ui.speedLabel.contains("默认"))
    }

    @Test
    fun identityGateRejectsMissingBindingIdentityOrFingerprintAndIsPermanent() {
        val notBound = RobotValidationGate.validate(gateInput(bindingPresent = false))!!
        assertEquals(ValidationGateKind.IDENTITY, notBound.kind)
        assertEquals("无法确认机器人身份", notBound.title)
        assertFalse(notBound.recoverable)

        val missingPin = RobotValidationGate.validate(gateInput(bindingTlsPin = ""))!!
        assertEquals(ValidationGateKind.IDENTITY, missingPin.kind)
        assertFalse(missingPin.recoverable)

        val noIdentity = RobotValidationGate.validate(gateInput(identity = null))!!
        assertEquals(ValidationGateKind.IDENTITY, noIdentity.kind)
        assertFalse(noIdentity.recoverable)

        val tlsDisabled = RobotValidationGate.validate(
            gateInput(identity = identity(tlsEnabled = false))
        )!!
        assertEquals(ValidationGateKind.IDENTITY, tlsDisabled.kind)
        assertTrue(tlsDisabled.description.contains("TLS"))
        assertFalse(tlsDisabled.recoverable)

        val tlsMismatch = RobotValidationGate.validate(
            gateInput(identity = identity(tlsPin = "other-tls"))
        )!!
        assertEquals(ValidationGateKind.IDENTITY, tlsMismatch.kind)
        assertTrue(tlsMismatch.description.contains("TLS"))
        assertFalse(tlsMismatch.recoverable)

        val spkiMismatch = RobotValidationGate.validate(
            gateInput(identity = identity(spki = "other-spki"))
        )!!
        assertEquals(ValidationGateKind.IDENTITY, spkiMismatch.kind)
        assertTrue(spkiMismatch.description.contains("公钥"))
        assertFalse(spkiMismatch.recoverable)
    }

    @Test
    fun protocolGateRejectsTooOldVersionOrMissingPairingCapability() {
        val old = RobotValidationGate.validate(
            gateInput(identity = identity(protocol = 1), protocolVersion = 1)
        )!!
        assertEquals(ValidationGateKind.PROTOCOL, old.kind)
        assertEquals("协议版本不兼容", old.title)
        assertTrue(old.description.contains("v1"))
        assertTrue(old.description.contains("v2"))
        assertFalse(old.recoverable)

        val raisedRequirement = RobotValidationGate.validate(
            gateInput(protocolVersion = 2, minProtocol = 3)
        )!!
        assertEquals(ValidationGateKind.PROTOCOL, raisedRequirement.kind)
        assertFalse(raisedRequirement.recoverable)

        val missingPair = RobotValidationGate.validate(
            gateInput(
                identity = identity(features = listOf("control-lock-v2", "stop-receipt-v2"))
            )
        )!!
        assertEquals(ValidationGateKind.PROTOCOL, missingPair.kind)
        assertTrue(missingPair.description.contains("pair-pin-v2"))
        assertFalse(missingPair.recoverable)
    }

    @Test
    fun capabilityGateListsMissingFeaturesAndIsPermanent() {
        val missing = RobotValidationGate.validate(
            gateInput(
                identity = identity(features = listOf("pair-pin-v2")),
                features = setOf("pair-pin-v2"),
                required = setOf("pair-pin-v2", "control-lock-v2", "stop-receipt-v2")
            )
        )!!
        assertEquals(ValidationGateKind.CAPABILITY, missing.kind)
        assertEquals("缺少必要运动能力", missing.title)
        assertTrue(missing.description.contains("control-lock-v2"))
        assertTrue(missing.description.contains("stop-receipt-v2"))
        assertFalse(missing.recoverable)
    }

    @Test
    fun speedSyncFailureIsRecoverableOnlyWhenMarkedRecoverable() {
        val recoverable = RobotValidationGate.validate(
            gateInput(speedSync = SpeedSyncState.Failed("timeout", recoverable = true))
        )!!
        assertEquals(ValidationGateKind.SPEED_SYNC, recoverable.kind)
        assertEquals("速度设置同步失败", recoverable.title)
        assertTrue(recoverable.description.contains("timeout"))
        assertTrue(recoverable.recoverable)

        val permanent = RobotValidationGate.validate(
            gateInput(speedSync = SpeedSyncState.Failed(recoverable = false))
        )!!
        assertEquals(ValidationGateKind.SPEED_SYNC, permanent.kind)
        assertFalse(permanent.recoverable)

        val synced = connectedState(SpeedSyncState.Synced(0.6))
        assertEquals(0.6, synced.effectiveMaxSpeedMps, 0.0001)
        val ui = ConfirmUiModelFactory.derive(synced, body(RobotBodyState.DISABLED, "失能"))
        assertEquals("0.6 m/s", ui.speedLabel)
        assertTrue(ui.speedNote!!.contains("0.6"))
    }

    // ==================== 状态机与四态 UI ====================

    @Test
    fun validationFailureEntersT03xAndBlocksStartControl() {
        val failure = RobotValidationGate.validate(
            gateInput(identity = identity(protocol = 1), protocolVersion = 1)
        )!!
        val state = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(connected = true, failure = failure, speedSync = SpeedSyncState.Unavailable)
        )
        assertEquals(ConfirmPageMode.VALIDATION_ERROR, state.mode)
        assertFalse(state.validated)
        assertFalse(state.canStartControl)

        val afterStart = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.StartControl)
        assertEquals(state, afterStart)
        assertFalse(afterStart.inSession)

        val ui = ConfirmUiModelFactory.derive(state, body(RobotBodyState.DISABLED, "失能"))
        assertEquals("设备校验异常", ui.title)
        assertEquals("请排查设备状态后重试，或断开连接", ui.subtitle)
        assertEquals("无法开始控制", ui.primaryLabel)
        assertFalse(ui.primaryEnabled)
        assertTrue(ui.showError)
        assertEquals("协议版本不兼容", ui.errorTitle)
        assertEquals("不可控制", ui.currentStateLabel)
        assertTrue(ui.showDisconnect)
        assertFalse(ui.showStop)
        assertFalse(ui.showRetry)
        assertNull(ui.speedNote)
    }

    @Test
    fun recoverableSpeedFailureShowsRetryAndRetryTransitionsBackToConfirm() {
        val failure = RobotValidationGate.validate(
            gateInput(speedSync = SpeedSyncState.Failed("timeout", recoverable = true))
        )!!
        var state = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(connected = true, failure = failure, speedSync = SpeedSyncState.Failed("timeout"))
        )
        val errorUi = ConfirmUiModelFactory.derive(state, body(RobotBodyState.DISABLED, "失能"))
        assertTrue(errorUi.showRetry)
        assertTrue(errorUi.retryEnabled)
        assertEquals("速度设置同步失败", errorUi.errorTitle)

        state = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.RetryStarted)
        assertTrue(state.retrying)
        val retryingUi = ConfirmUiModelFactory.derive(state, body(RobotBodyState.DISABLED, "失能"))
        assertFalse(retryingUi.retryEnabled)
        assertTrue(retryingUi.retrying)

        state = ConfirmFlowReducer.reduce(
            state,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertEquals(ConfirmPageMode.FIRST_CONFIRM, state.mode)
        assertFalse(state.retrying)
        assertTrue(state.canStartControl)
    }

    @Test
    fun permanentFailureCannotEnterRetrying() {
        val failure = RobotValidationGate.validate(
            gateInput(bindingPresent = false)
        )!!
        val state = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(connected = false, failure = failure, speedSync = SpeedSyncState.Unavailable)
        )
        val retry = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.RetryStarted)
        assertEquals(state, retry)
        assertFalse(retry.retrying)
        val ui = ConfirmUiModelFactory.derive(state, body(RobotBodyState.UNKNOWN, "状态未知"))
        assertFalse(ui.showRetry)
        assertEquals("无法确认机器人身份", ui.errorTitle)
        assertTrue(ui.showDisconnect)
    }

    @Test
    fun confirmToCurrentSessionAndSessionEndedLifecycle() {
        var state = connectedState()
        val confirmUi = ConfirmUiModelFactory.derive(
            state,
            body(RobotBodyState.DISABLED, "失能")
        )
        assertEquals("确认机器人", confirmUi.title)
        assertEquals("核对目标设备后即可开始控制", confirmUi.subtitle)
        assertEquals("开始控制", confirmUi.primaryLabel)
        assertTrue(confirmUi.primaryEnabled)
        assertFalse(confirmUi.showError)
        assertFalse(confirmUi.showRetry)
        assertFalse(confirmUi.showStop)
        assertTrue(confirmUi.showDisconnect)
        assertEquals("失能 · 未开始控制", confirmUi.currentStateLabel)

        state = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.StartControl)
        assertTrue(state.inSession)
        assertTrue(state.confirmedInCurrentConnection)
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, state.mode)

        val currentUi = ConfirmUiModelFactory.derive(
            state,
            body(RobotBodyState.INFERENCE, "推理中")
        )
        assertEquals("当前设备", currentUi.title)
        assertEquals("控制会话进行中", currentUi.subtitle)
        assertEquals("返回控制", currentUi.primaryLabel)
        assertTrue(currentUi.primaryEnabled)
        assertTrue(currentUi.showStop)
        assertTrue(currentUi.backToControl)
        assertEquals("推理中", currentUi.currentStateLabel)

        // OpenCurrentDevice 依据真实会话标志切换模式
        val before = connectedState()
        val openedFirst = ConfirmFlowReducer.reduce(before, ConfirmFlowEvent.OpenCurrentDevice)
        assertEquals(ConfirmPageMode.FIRST_CONFIRM, openedFirst.mode)
        val openedCurrent = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.OpenCurrentDevice)
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, openedCurrent.mode)

        // 未开始会话时不能直接结束控制
        val invalidEnd = ConfirmFlowReducer.reduce(
            before,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        assertEquals(before, invalidEnd)

        state = ConfirmFlowReducer.reduce(
            state,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        assertEquals(ConfirmPageMode.SESSION_ENDED, state.mode)
        assertFalse(state.inSession)
        assertTrue(state.sessionEnded)

        val endedUi = ConfirmUiModelFactory.derive(
            state,
            body(RobotBodyState.DISABLED, "失能")
        )
        assertEquals("控制已结束", endedUi.title)
        assertEquals("机器人已失能，连接仍保持", endedUi.subtitle)
        assertEquals("重新开始控制", endedUi.primaryLabel)
        assertTrue(endedUi.primaryEnabled)
        assertEquals("已失能", endedUi.currentStateLabel)
        assertFalse(endedUi.showStop)

        val openedEnded = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.OpenCurrentDevice)
        assertEquals(ConfirmPageMode.SESSION_ENDED, openedEnded.mode)

        val restarted = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.StartControl)
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, restarted.mode)
        assertTrue(restarted.inSession)
        assertFalse(restarted.sessionEnded)

        val reset = ConfirmFlowReducer.reduce(restarted, ConfirmFlowEvent.ConnectionBoundary)
        assertEquals(ConfirmFlowState(), reset)
    }

    @Test
    fun sessionEndedSubtitleDoesNotClaimDisabledWhenRobotStateIsNotDisabled() {
        var state = connectedState()
        state = ConfirmFlowReducer.reduce(state, ConfirmFlowEvent.StartControl)
        state = ConfirmFlowReducer.reduce(
            state,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        val ui = ConfirmUiModelFactory.derive(state, body(RobotBodyState.ENABLED, "已使能"))
        assertEquals("控制已结束", ui.title)
        assertTrue(ui.subtitle.contains("已使能"))
        assertFalse(ui.subtitle.contains("机器人已失能"))
        assertEquals("已使能", ui.currentStateLabel)
    }

    @Test
    fun reconnectValidationPreservesInSessionAndSessionEndedState() {
        val fresh = connectedState()
        val inSession = ConfirmFlowReducer.reduce(fresh, ConfirmFlowEvent.StartControl)
        val revalidatedSession = ConfirmFlowReducer.reduce(
            inSession,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertTrue(revalidatedSession.inSession)
        assertTrue(revalidatedSession.confirmedInCurrentConnection)
        assertFalse(revalidatedSession.sessionEnded)
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, revalidatedSession.mode)
        assertTrue(revalidatedSession.validated)
        assertNull(revalidatedSession.failure)

        val ended = ConfirmFlowReducer.reduce(
            inSession,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        val revalidatedEnded = ConfirmFlowReducer.reduce(
            ended,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertTrue(revalidatedEnded.sessionEnded)
        assertFalse(revalidatedEnded.inSession)
        assertTrue(revalidatedEnded.confirmedInCurrentConnection)
        assertEquals(ConfirmPageMode.SESSION_ENDED, revalidatedEnded.mode)

        val freshRevalidated = ConfirmFlowReducer.reduce(
            fresh,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertEquals(ConfirmPageMode.FIRST_CONFIRM, freshRevalidated.mode)
        assertFalse(freshRevalidated.inSession)
        assertFalse(freshRevalidated.sessionEnded)

        val failed = ConfirmFlowReducer.reduce(
            inSession,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = RobotGateFailures.protocolIncompatible(1),
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertEquals(ConfirmPageMode.VALIDATION_ERROR, failed.mode)
        assertFalse(failed.inSession)
        assertFalse(failed.sessionEnded)
        assertFalse(failed.confirmedInCurrentConnection)
        assertFalse(failed.canStartControl)
    }

    @Test
    fun reconnectSessionFlowPolicyKeepsControlRouteAndFreshConnectRoutesToConfirm() {
        val fresh = connectedState()
        val inSession = ConfirmFlowReducer.reduce(fresh, ConfirmFlowEvent.StartControl)
        val ended = ConfirmFlowReducer.reduce(
            inSession,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        val failure = RobotGateFailures.protocolIncompatible(1)

        assertFalse(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.CONTROL,
                failure = null,
                state = inSession
            )
        )
        assertTrue(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.CONTROL,
                failure = failure,
                state = inSession.copy(failure = failure, validated = false)
            )
        )
        assertTrue(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.CONTROL,
                failure = null,
                state = fresh
            )
        )
        assertTrue(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.HOME,
                failure = null,
                state = fresh
            )
        )
        assertFalse(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.HOME,
                failure = null,
                state = ended
            )
        )
        assertFalse(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.CONFIRM,
                failure = null,
                state = inSession
            )
        )
        assertFalse(
            ConfirmSessionFlowPolicy.shouldRouteToConfirmAfterValidation(
                route = AppRoute.SETTINGS,
                failure = null,
                state = fresh
            )
        )
    }

    @Test
    fun endControlGuardRequiresConfirmedDisabledRobot() {
        val fresh = connectedState()
        val inSession = ConfirmFlowReducer.reduce(fresh, ConfirmFlowEvent.StartControl)

        for ((blockedState, label) in listOf(
            RobotBodyState.ENABLED to "已使能",
            RobotBodyState.RESETTING to "复位中",
            RobotBodyState.RESET to "已复位（待开始推理）",
            RobotBodyState.INFERENCE to "推理中",
            RobotBodyState.UNKNOWN to "状态未知",
            RobotBodyState.STALE to "状态过期"
        )) {
            val decision = EndControlSessionPolicy.decide(inSession, blockedState)
            assertTrue("expected block for $blockedState", decision != EndControlDecision.ALLOW)
            val message = EndControlSessionPolicy.message(decision, body(blockedState, label))
            assertTrue(message.contains(label))
            assertTrue(message.contains("失能"))
            val next = ConfirmFlowReducer.reduce(
                inSession,
                ConfirmFlowEvent.SessionEnded(blockedState)
            )
            assertEquals(inSession, next)
            assertFalse(next.sessionEnded)
            assertEquals(ConfirmPageMode.CURRENT_DEVICE, next.mode)
        }

        assertEquals(
            EndControlDecision.ALLOW,
            EndControlSessionPolicy.decide(inSession, RobotBodyState.DISABLED)
        )
        val ended = ConfirmFlowReducer.reduce(
            inSession,
            ConfirmFlowEvent.SessionEnded(RobotBodyState.DISABLED)
        )
        assertEquals(ConfirmPageMode.SESSION_ENDED, ended.mode)
        assertTrue(ended.sessionEnded)

        assertEquals(
            EndControlDecision.BLOCK_NOT_IN_SESSION,
            EndControlSessionPolicy.decide(fresh, RobotBodyState.DISABLED)
        )
        assertEquals(
            EndControlDecision.BLOCK_DISCONNECTED,
            EndControlSessionPolicy.decide(
                inSession.copy(connected = false),
                RobotBodyState.DISABLED
            )
        )
        val errorState = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = RobotGateFailures.protocolIncompatible(1),
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertEquals(
            EndControlDecision.BLOCK_VALIDATION_ERROR,
            EndControlSessionPolicy.decide(errorState, RobotBodyState.DISABLED)
        )
        val enabledMessage = EndControlSessionPolicy.message(
            EndControlSessionPolicy.decide(inSession, RobotBodyState.ENABLED),
            body(RobotBodyState.ENABLED, "已使能")
        )
        assertTrue(enabledMessage.contains("已使能"))
        assertTrue(enabledMessage.contains("失能"))
        val unknownMessage = EndControlSessionPolicy.message(
            EndControlSessionPolicy.decide(inSession, RobotBodyState.UNKNOWN),
            body(RobotBodyState.UNKNOWN, "状态未知")
        )
        assertTrue(unknownMessage.contains("状态未知"))
    }

    @Test
    fun endControlWithConfirmedStopAllowsStaleOrExitedBodyState() {
        val fresh = connectedState()
        val inSession = ConfirmFlowReducer.reduce(fresh, ConfirmFlowEvent.StartControl)
        for (bodyState in listOf(RobotBodyState.STALE, RobotBodyState.UNKNOWN, RobotBodyState.RESET)) {
            assertEquals(
                EndControlDecision.ALLOW,
                EndControlSessionPolicy.decide(inSession, bodyState, stopConfirmed = true)
            )
            val ended = ConfirmFlowReducer.reduce(
                inSession,
                ConfirmFlowEvent.SessionEnded(bodyState, stopConfirmed = true)
            )
            assertEquals(ConfirmPageMode.SESSION_ENDED, ended.mode)
            assertTrue(ended.sessionEnded)
            assertFalse(ended.inSession)
        }
        assertEquals(
            EndControlDecision.BLOCK_DISCONNECTED,
            EndControlSessionPolicy.decide(
                inSession.copy(connected = false),
                RobotBodyState.STALE,
                stopConfirmed = true
            )
        )
    }

    // ==================== 断开策略 ====================

    @Test
    fun disconnectPolicyRequiresDisabledExceptPermanentValidationError() {
        val first = connectedState()
        val error = ConfirmFlowReducer.reduce(
            ConfirmFlowState(),
            ConfirmFlowEvent.ValidationCompleted(
                connected = false,
                failure = RobotGateFailures.identityNotBound(),
                speedSync = SpeedSyncState.Unavailable
            )
        )
        val disabled = body(RobotBodyState.DISABLED, "失能")
        val unknown = body(RobotBodyState.UNKNOWN, "状态未知")
        val enabled = body(RobotBodyState.ENABLED, "已使能")

        assertEquals(ConfirmDisconnectDecision.ALLOW_CONFIRM, ConfirmDisconnectPolicy.decide(first, RobotBodyState.DISABLED))
        assertEquals(ConfirmDisconnectDecision.ALLOW_CONFIRM, ConfirmDisconnectPolicy.decide(error, RobotBodyState.UNKNOWN))
        assertEquals(ConfirmDisconnectDecision.ALLOW_CONFIRM, ConfirmDisconnectPolicy.decide(error, RobotBodyState.ENABLED))
        assertEquals(ConfirmDisconnectDecision.BLOCK_UNKNOWN, ConfirmDisconnectPolicy.decide(first, RobotBodyState.UNKNOWN))
        assertEquals(ConfirmDisconnectDecision.BLOCK_UNKNOWN, ConfirmDisconnectPolicy.decide(first, RobotBodyState.STALE))
        assertEquals(ConfirmDisconnectDecision.BLOCK_NOT_DISABLED, ConfirmDisconnectPolicy.decide(first, RobotBodyState.ENABLED))

        val disabledMessage = ConfirmDisconnectPolicy.message(first, ConfirmDisconnectDecision.ALLOW_CONFIRM, disabled)
        assertTrue(disabledMessage.contains("失能"))
        val errorMessage = ConfirmDisconnectPolicy.message(error, ConfirmDisconnectDecision.ALLOW_CONFIRM, unknown)
        assertTrue(errorMessage.contains("校验未通过"))
        assertFalse(errorMessage.contains("已处于失能态"))
        val blockedMessage = ConfirmDisconnectPolicy.message(first, ConfirmDisconnectDecision.BLOCK_NOT_DISABLED, enabled)
        assertTrue(blockedMessage.contains("已使能"))
        val unknownMessage = ConfirmDisconnectPolicy.message(first, ConfirmDisconnectDecision.BLOCK_UNKNOWN, unknown)
        assertTrue(unknownMessage.contains("状态未知"))
        assertEquals("请先使机器人失能", ConfirmDisconnectPolicy.title(ConfirmDisconnectDecision.BLOCK_NOT_DISABLED))
        assertEquals("暂时无法断开连接", ConfirmDisconnectPolicy.title(ConfirmDisconnectDecision.BLOCK_UNKNOWN))
    }

    // ==================== 设备摘要/详情 ====================

    private fun fullAbout(
        firmware: String? = null,
        hostname: String = "rdk-x5",
        model: String = "D-Robotics RDK X5 V1.0",
        softwareSn: String = "SW-1"
    ) = FullAbout(
        server = "rp_server",
        serverVersion = "1.7.6",
        protocolVersion = 2,
        features = allFeatures,
        identity = AboutIdentity(
            serial = "SN-1",
            softwareSn = softwareSn,
            machineId = "MACHINE-1",
            model = model,
            hostname = hostname
        ),
        keys = AboutKeys(spkiSha256 = "0123456789abcdef0123456789abcdef", tlsSpkiSha256 = "tls-pin"),
        firmwareVersion = firmware,
        hardware = AboutHardware(
            ready = true,
            required = listOf("motors"),
            status = mapOf("motors" to true, "imu" to false)
        ),
        product = Json.parseToJsonElement("""{"board":"rdkx5","dof":24}""").jsonObject,
        debPackagesStatus = "ok"
    )

    @Test
    fun deviceSummaryAndDetailUseRealAboutFieldsAndNeverFabricateMissingFirmware() {
        val summary = DeviceSummaryFactory.from(
            DeviceInfoInput(
                fullAbout = fullAbout(firmware = null),
                identity = identity(),
                binding = RobotBindingStore.Binding(
                    serial = "SN-1",
                    softwareSn = "SW-1",
                    machineId = "MACHINE-1",
                    host = "192.168.50.1",
                    port = 9000
                ),
                host = "192.168.50.1",
                port = 9000,
                connectionMode = "WiFi 热点直连",
                connected = true,
                appVersion = "2.3.0",
                body = body(RobotBodyState.DISABLED, "失能"),
                batterySocPercent = 82.4f
            )
        )
        assertEquals("rdk-x5", summary.name)
        assertEquals("D-Robotics RDK X5 V1.0", summary.model)
        assertEquals("SW-1", summary.identifier)
        assertNull(summary.firmwareVersion)
        assertEquals("WiFi 热点直连", summary.linkLabel)
        assertEquals(2, summary.protocolVersion)
        assertEquals(82, summary.batteryLabel?.removeSuffix("%")?.toInt())

        val detail = DeviceDetailModelFactory.from(summary)
        assertEquals("rdk-x5 · 设备详情", detail.title)
        val firmwareRow = detail.rows.first { it.label == "固件版本" }
        assertEquals("未上报", firmwareRow.value)
        assertTrue(firmwareRow.unavailable)
        assertEquals("已绑定本机", detail.rows.first { it.label == "配对状态" }.value)
        assertEquals("就绪", detail.rows.first { it.label == "硬件状态" }.value)
        assertEquals(
            "motors: 正常  imu: 不可用",
            detail.rows.first { it.label == "硬件模块" }.value
        )
        assertEquals("board=rdkx5 · dof=24", detail.rows.first { it.label == "硬件配置" }.value)
        assertEquals("2.3.0", detail.rows.first { it.label == "App 版本" }.value)
        assertEquals("82%", detail.rows.first { it.label == "当前电量" }.value)
    }

    @Test
    fun missingAboutAndIdentityStayHonestInsteadOfUsingPlaceholders() {
        val summary = DeviceSummaryFactory.from(
            DeviceInfoInput(
                binding = RobotBindingStore.Binding(
                    serial = "BOUND-SN",
                    host = "192.168.50.1",
                    port = 9000
                ),
                host = "192.168.50.1",
                port = 9000,
                connected = true,
                appVersion = ""
            )
        )
        assertEquals("未上报", summary.name)
        assertEquals("未上报", summary.model)
        assertEquals("BOUND-SN", summary.identifier)
        assertNull(summary.firmwareVersion)
        assertEquals("网络连接", summary.linkLabel)
        assertEquals("未上报", summary.appVersion)

        val detail = DeviceDetailModelFactory.from(summary)
        assertEquals("机器人 · 设备详情", detail.title)
        for (label in listOf("设备名称", "型号", "固件版本", "协议版本", "能力")) {
            val row = detail.rows.first { it.label == label }
            assertEquals("未上报", row.value)
            assertTrue(row.unavailable)
        }
        assertTrue(detail.rows.none { it.label == "硬件状态" })
        assertTrue(detail.rows.none { it.label == "硬件配置" })
        assertTrue(detail.rows.none { it.label == "当前电量" })
        assertEquals("已绑定本机", detail.rows.first { it.label == "配对状态" }.value)
    }

    @Test
    fun publicAboutOnlyProvidesModelProtocolAndFeatures() {
        val summary = DeviceSummaryFactory.from(
            DeviceInfoInput(
                publicAbout = PublicAbout(
                    server = "rp_server",
                    serverVersion = "1.7.6",
                    protocolVersion = 2,
                    features = allFeatures,
                    model = "D-Robotics RDK X5 V1.0"
                ),
                host = "192.168.50.1",
                port = 9000,
                connected = false
            )
        )
        assertEquals("未上报", summary.name)
        assertEquals("D-Robotics RDK X5 V1.0", summary.model)
        assertEquals("未上报", summary.identifier)
        assertNull(summary.firmwareVersion)
        assertEquals("未连接", summary.linkLabel)
        assertEquals(2, summary.protocolVersion)
        assertEquals(allFeatures, summary.features)
        assertFalse(summary.bindingPresent)
    }

    // ==================== 首页 CTA 与路由 ====================

    private fun homeWith(
        confirmStatus: HomeConfirmStatus?,
        inSession: Boolean = false
    ): HomeUiModel = HomeUiModelFactory.derive(
        HomeInput(
            connectionStatus = ConnectionStatus.CONNECTED,
            serverHost = "192.168.50.1",
            serverPort = 9000,
            robotName = "rp1-lab",
            confirmStatus = confirmStatus,
            confirmInSession = inSession
        )
    )

    @Test
    fun homeCtaReflectsConfirmGateStateAndRoutesToConfirm() {
        val notConfirmed = homeWith(HomeConfirmStatus.NOT_CONFIRMED)
        assertEquals("确认机器人", notConfirmed.cta.label)
        assertEquals(HomeCtaAction.OPEN_CONFIRM, notConfirmed.cta.action)
        assertEquals(HomeCtaIcon.SHIELD, notConfirmed.cta.icon)

        val error = homeWith(HomeConfirmStatus.VALIDATION_ERROR)
        assertEquals("查看异常", error.cta.label)
        assertEquals(HomeCtaAction.OPEN_CONFIRM, error.cta.action)
        assertEquals(HomeCtaIcon.WARNING, error.cta.icon)

        val confirmed = homeWith(HomeConfirmStatus.CONFIRMED)
        assertEquals("进入控制", confirmed.cta.label)
        assertEquals(HomeCtaAction.OPEN_CONTROL, confirmed.cta.action)

        val inSession = homeWith(HomeConfirmStatus.CONFIRMED, inSession = true)
        assertEquals("返回控制", inSession.cta.label)
        assertEquals("控制会话进行中", inSession.cta.subtitle)
        assertEquals(HomeCtaAction.OPEN_CONTROL, inSession.cta.action)

        val route = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.CtaClick(HomeCtaAction.OPEN_CONFIRM),
            notConfirmed
        )
        assertEquals(AppRoute.CONFIRM, route.route)
        val back = AppSessionReducer.reduce(route, AppSessionEvent.Back, notConfirmed)
        assertEquals(AppRoute.HOME, back.route)
    }
}
