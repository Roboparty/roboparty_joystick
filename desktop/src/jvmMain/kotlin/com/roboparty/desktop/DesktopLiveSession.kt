// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.command.BatteryCommandSnapshot
import com.gamepad.controller.command.CommandNotReady
import com.gamepad.controller.command.CommandReply
import com.gamepad.controller.command.ConfirmCommandSnapshot
import com.gamepad.controller.command.DiagnosticCommandSnapshot
import com.gamepad.controller.command.InjectedInput
import com.gamepad.controller.command.LiveSession
import com.gamepad.controller.command.SafetyCommandSnapshot
import com.gamepad.controller.command.StopCommandSnapshot
import com.gamepad.controller.command.UiNavigationSnapshot
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.CONFIRM_MIN_PROTOCOL_VERSION
import com.gamepad.controller.domain.model.CONFIRM_REQUIRED_CONTROL_FEATURES
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmGateInput
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.ConfirmUiModelFactory
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.DiscoveryScanPhase
import com.gamepad.controller.domain.model.DiscoveryScreen
import com.gamepad.controller.domain.model.DiscoveryUiState
import com.gamepad.controller.domain.model.EndControlReducer
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.EstopStatus
import com.gamepad.controller.domain.model.FieldGroup
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.domain.model.ProtectionStatePolicy
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotValidationGate
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.StopSafetyPolicy
import com.gamepad.controller.presentation.ui.UiActionNode
import com.gamepad.controller.presentation.ui.UiActionRegistry
import com.gamepad.controller.presentation.ui.UiActionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 桌面单窗口命令会话：与共享 [CommandCore] / `LiveSession` 对齐，所有操作直接落到
 * 该窗口自己的 [DesktopSessionController]（与界面共享同一份状态，不另建假状态）。
 */
class DesktopLiveSession(
    private val controller: DesktopSessionController,
    private val scope: CoroutineScope,
    private val uiActions: UiActionRegistry
) : LiveSession {

    private val session get() = controller.session
    private val channel get() = session.virtualChannel
    private var debugBatterySoc: Float? = null

    override fun refreshConfig() {
        controller.resetForConfigRefresh()
    }

    override fun connect(host: String?, port: Int?): CommandReply =
        controller.commandConnect(host, port)

    override fun disconnect(): CommandReply = controller.commandDisconnect()

    override fun inject(input: InjectedInput): CommandReply {
        val cc = controller.controlController
        if (input == InjectedInput.Reset) {
            cc.clearInjectedInput()
            return CommandReply.ok("reset")
        }
        if (!controller.connected) {
            return CommandReply.notReady("not connected; run: connect")
        }
        when (input) {
            is InjectedInput.Key -> cc.injectKey(input.button, input.holdMs)
            is InjectedInput.Stick -> cc.injectStick(input.group, input.x, input.y, input.holdMs)
            is InjectedInput.Trigger -> cc.injectTrigger(input.lt, input.rt, input.holdMs)
            InjectedInput.Reset -> Unit
        }
        val lease = if (channel.hasLease) 1 else 0
        val detail = when (input) {
            is InjectedInput.Key -> "key=${input.button.name} hold_ms=${input.holdMs}"
            is InjectedInput.Stick ->
                "stick=${input.group.name} x=${input.x} y=${input.y} hold_ms=${input.holdMs}" +
                    if (input.group == FieldGroup.RIGHT_STICK) " note=right_stick_not_on_wire" else ""
            is InjectedInput.Trigger ->
                "lt=${input.lt ?: "-"} rt=${input.rt ?: "-"} hold_ms=${input.holdMs}"
            InjectedInput.Reset -> "reset"
        }
        val leaseNote = if (lease == 0) " note=no_lease_frames_dropped" else ""
        return CommandReply.ok("$detail lease=$lease$leaseNote")
    }

    override fun inferenceStart(policy: String): CommandReply {
        if (!controller.connected) return CommandReply.notReady("not connected; run: connect")
        controller.controlController.restartInference(policy)
        return CommandReply.ok(
            "requested policy=${policy.ifBlank { "(robot default)" }}; poll: status"
        )
    }

    override fun refreshAbout() {
        throw CommandNotReady("desktop 不支持读取真实机器人 about 信息")
    }

    override fun aboutSummary(): CommandReply {
        throw CommandNotReady("desktop 不支持读取真实机器人 about 信息")
    }

    override fun discoverState(): DiscoveryUiState? {
        controller.syncCandidates()
        return controller.discoveryState
    }

    override fun discoverScan(): CommandReply {
        controller.syncCandidates()
        val current = controller.discoveryState
        if (current.busyConnecting) {
            return CommandReply.busy("discovery connect in progress; poll: discover status")
        }
        if (current.screen != DiscoveryScreen.LIST) {
            return CommandReply.busy("AP password step active; run: discover cancel")
        }
        if (current.scanPhase == DiscoveryScanPhase.SCANNING) {
            return CommandReply.busy("discover scan already running; poll: discover status")
        }
        controller.requestScan()
        val next = controller.discoveryState
        return if (next.scanPhase == DiscoveryScanPhase.SCANNING) {
            CommandReply.ok("scanning; poll: discover status")
        } else {
            CommandReply.failed("discover scan failed: ${next.scanMessage ?: "unavailable"}")
        }
    }

    override fun discoverSelect(ssid: String): CommandReply {
        val current = discoverState()!!
        if (current.busyConnecting) {
            return CommandReply.busy("discovery connect in progress; poll: discover status")
        }
        if (current.screen != DiscoveryScreen.LIST) {
            return CommandReply.busy("AP password step active; run: discover cancel")
        }
        if (current.findDevice(ssid) == null) {
            return CommandReply.badArgs("候选机器人不存在: $ssid；先 discover scan")
        }
        controller.applyDiscovery(DiscoveryEvent.CardClick(ssid))
        val next = controller.discoveryState
        return CommandReply.ok(
            "expanded=${WifiStatusFormatter.quote(next.selectedDevice?.ssid ?: next.expandedSsid.orEmpty())}"
        )
    }

    override fun discoverConnect(
        ssid: String,
        password: String?,
        remember: Boolean?
    ): CommandReply {
        val current = discoverState()!!
        if (current.busyConnecting) {
            return CommandReply.busy("discovery connect in progress; poll: discover status")
        }
        if (current.screen != DiscoveryScreen.LIST) {
            return CommandReply.busy("AP password step active; use discover password or cancel")
        }
        if (controller.connected) {
            val host = controller.connectedHost ?: session.settings.serverHost.orEmpty()
            val port = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
            return CommandReply.busy(
                "already connected host=$host port=$port; disconnect first"
            )
        }
        val targetDevice = current.findDevice(ssid)
            ?: return CommandReply.badArgs("候选机器人不存在: $ssid；先 discover scan")
        if (!targetDevice.isVirtual) {
            return CommandReply.failed("桌面预览不支持连接真实 Wi-Fi 候选: $ssid")
        }
        if (password != null) {
            return CommandReply.badArgs("虚拟机器人不走 Wi-Fi AP 密码，请省略 --password")
        }
        val robotId = targetDevice.virtualId.orEmpty()
        controller.applyDiscovery(
            DiscoveryEvent.ConnectClick(
                ssid = targetDevice.key,
                savedPassword = null,
                robotConnected = false
            )
        )
        val page = controller.pairingPageController.page.value
        return when {
            page.isFlowVisible -> CommandReply.ok(
                "pairing=virtual id=$robotId method=${page.mode.name.lowercase()}; " +
                    "prompt 在 设置 → 开发者 页；poll: pair status"
            )
            controller.connected &&
                controller.connectedHost == VirtualTargets.host(robotId) -> CommandReply.ok(
                "connecting=virtual id=$robotId paired=1; poll: status"
            )
            else -> CommandReply.failed("虚拟连接未启动: 当前已连接机器人或已有配对进行中")
        }
    }

    override fun discoverPassword(password: String, remember: Boolean?): CommandReply {
        val current = discoverState()!!
        if (current.screen != DiscoveryScreen.AP_PASSWORD) {
            throw com.gamepad.controller.command.CommandBadArgs(
                "没有进行中的 AP 密码步骤；先 discover connect <ssid>"
            )
        }
        return CommandReply.failed("桌面预览不支持真实 Wi-Fi AP 密码步骤")
    }

    override fun discoverCancelPassword(): CommandReply {
        val current = discoverState()!!
        if (current.screen != DiscoveryScreen.AP_PASSWORD) {
            return CommandReply.ok("already at list")
        }
        return CommandReply.failed("桌面预览不支持真实 Wi-Fi AP 密码步骤")
    }

    override fun confirmSnapshot(): ConfirmCommandSnapshot? {
        val flow = controller.confirmState
        val body = controller.bodyStatus
        return ConfirmCommandSnapshot(
            flow = flow,
            ui = ConfirmUiModelFactory.derive(flow, body),
            device = controller.deviceSummary,
            host = controller.connectedHost ?: session.settings.serverHost.orEmpty(),
            port = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT,
            connectionStatus = if (controller.connected) {
                ConnectionStatus.CONNECTED
            } else {
                controller.connectionStatus
            }
        )
    }

    override fun confirmStart(): CommandReply {
        val state = controller.confirmState
        if (!state.canStartControl) {
            return CommandReply.notReady(
                "当前不可开始控制" +
                    (state.failure?.let { "：${it.title}" } ?: "")
            )
        }
        if (state.inSession) {
            return CommandReply.ok("already in control session; poll: confirm status")
        }
        controller.onConfirmPrimary()
        val modal = if (controller.safetyNotice.visible) 1 else 0
        return CommandReply.ok(
            "control session started safety_modal=$modal; poll: confirm/safety status"
        )
    }

    override fun confirmRetry(): CommandReply {
        val state = controller.confirmState
        if (state.mode != ConfirmPageMode.VALIDATION_ERROR ||
            state.failure?.recoverable != true
        ) {
            return CommandReply.notReady("当前没有可恢复的校验异常")
        }
        controller.onConfirmRetry()
        return CommandReply.ok("retrying validation; poll: confirm status")
    }

    override fun confirmOpenCurrent(): CommandReply {
        if (!controller.openConfirmCurrentDevice()) {
            return CommandReply.notReady("当前未连接机器人，无法打开确认页")
        }
        return CommandReply.ok(
            "screen=confirm mode=${controller.confirmState.mode.name.lowercase()}"
        )
    }

    override fun confirmEnd(): CommandReply = endControl(confirmVariant = true)

    override fun confirmCheck(
        minProtocolVersion: Int?,
        additionalRequiredFeature: String?,
        speedFault: Boolean
    ): CommandReply {
        if (!controller.connected) return CommandReply.notReady("not connected; run: connect")
        val host = controller.connectedHost ?: session.settings.serverHost.orEmpty()
        val port = session.settings.serverPort ?: VirtualTargets.DEFAULT_PORT
        val binding = session.bindingStore.bindingFor(host, port) ?: session.bindingStore.load()
        val identity = channel.identity.value
        val negotiated = channel.negotiatedProtocolVersion.value
        val features = channel.features.value + identity?.features.orEmpty()
        val speedSync = if (speedFault) {
            SpeedSyncState.Failed("受控检查：速度同步失败", recoverable = true)
        } else {
            SpeedSyncState.Unavailable
        }
        val failure = RobotValidationGate.validate(
            ConfirmGateInput(
                bindingPresent = binding != null,
                bindingTlsPin = binding?.tlsSpkiSha256,
                bindingDeviceSpki = binding?.spkiSha256,
                identity = identity,
                protocolVersion = negotiated ?: identity?.protocolVersion,
                features = features,
                minProtocolVersion = minProtocolVersion ?: CONFIRM_MIN_PROTOCOL_VERSION,
                requiredFeatures = CONFIRM_REQUIRED_CONTROL_FEATURES +
                    listOfNotNull(additionalRequiredFeature).toSet(),
                speedSync = speedSync
            )
        )
        controller.confirmState = ConfirmFlowReducer.reduce(
            controller.confirmState,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = failure,
                speedSync = speedSync
            )
        )
        controller.commandNavigate(AppRoute.CONFIRM, null)
        val state = controller.confirmState
        return CommandReply.ok(
            buildString {
                append("checked mode=").append(state.mode.name.lowercase())
                append(" failure=").append(failure?.kind?.name?.lowercase() ?: "none")
                append(" recoverable=").append(if (failure?.recoverable == true) 1 else 0)
            }
        )
    }

    override fun hapticsSnapshot(): Boolean = session.hapticsSettingStore.enabled

    override fun setHapticsEnabled(enabled: Boolean) {
        controller.setHapticsEnabled(enabled)
    }

    override fun batterySnapshot(): BatteryCommandSnapshot {
        val realSoc = channel.telemetry.value?.battery?.soc?.takeIf { it.isFinite() && it >= 0f }
        return BatteryCommandSnapshot(
            realSoc = realSoc,
            injectedSoc = debugBatterySoc,
            effectiveSoc = debugBatterySoc ?: realSoc
        )
    }

    override fun setDebugBatterySoc(percent: Float) {
        debugBatterySoc = percent
    }

    override fun clearDebugBatterySoc() {
        debugBatterySoc = null
    }

    override fun safetySnapshot(): SafetyCommandSnapshot {
        val modal = controller.safetyNotice
        val currentRobotId = controller.currentRobotIdForSafety()
        return SafetyCommandSnapshot(
            version = SAFETY_NOTICE_VERSION,
            robotId = if (modal.visible) modal.robotId else currentRobotId,
            robotName = if (modal.visible) modal.robotName else controller.currentRobotNameForSafety(),
            acknowledged = session.safetyAcknowledgements.hasAcknowledged(
                currentRobotId,
                SAFETY_NOTICE_VERSION
            ),
            modalVisible = modal.visible,
            checkedCount = modal.checked.size,
            canConfirm = modal.canConfirm,
            focus = modal.focused,
            connected = controller.connected,
            bodyState = controller.bodyStatus.state,
            busy = false,
            protectFailed = controller.controlController.state.value.protectFailed
        )
    }

    override fun safetyReset(): CommandReply {
        session.safetyAcknowledgements.clearAll()
        return CommandReply.ok(
            "safety acknowledgements cleared; modal_visible=${if (controller.safetyNotice.visible) 1 else 0}"
        )
    }

    override fun stopSnapshot(): StopCommandSnapshot {
        val cc = controller.controlController
        val state = cc.state.value
        return StopCommandSnapshot(
            connected = controller.connected,
            leaseState = state.leaseState,
            bodyState = controller.bodyStatus.state,
            stop = cc.stopFeedback.value,
            endControl = cc.endControlState.value,
            protectionState = state.protectionState,
            protectFailed = state.protectFailed,
            stateUnknown = state.stateUnknown,
            resyncPending = cc.isResyncPending,
            foreground = cc.foreground,
            requiresRecenter = cc.requiresRecenter,
            serverStopLatched = state.controlStopLatched
        )
    }

    override fun stopRequest(): CommandReply {
        val cc = controller.controlController
        if (!controller.connected) {
            return CommandReply.failed(
                "not connected; stop request cannot be delivered; use hardware e-stop/hoist"
            )
        }
        if (StopSafetyPolicy.isPending(cc.stopFeedback.value)) {
            return CommandReply.busy("stop request already pending")
        }
        val sent = cc.requestExternalStop()
        val stop = cc.stopFeedback.value
        val stage = stop.stage.name.lowercase()
        return if (sent) {
            CommandReply.ok(
                "stop requested request_id=${stop.requestId ?: "?"} stage=$stage; poll: stop status"
            )
        } else {
            CommandReply.failed(
                "stop request failed stage=$stage request_id=${stop.requestId ?: "?"}"
            )
        }
    }

    override fun stopResync(): CommandReply {
        if (!controller.connected) {
            return CommandReply.notReady("not connected; cannot resync")
        }
        if (!controller.controlController.requestStateResync(manual = false)) {
            return CommandReply.failed("resync request send failed")
        }
        return CommandReply.ok("resync requested; poll: stop status")
    }

    override fun stopClear(): CommandReply {
        val cc = controller.controlController
        val state = cc.state.value
        if (!controller.connected) {
            return CommandReply.notReady("not connected; cannot clear stop latch")
        }
        if (!cc.stopFeedback.value.stoppedLocked &&
            !StopSafetyPolicy.isUnconfirmed(cc.stopFeedback.value) &&
            state.estopStatus != EstopStatus.CONFIRMED &&
            !state.controlStopLatched
        ) {
            return CommandReply.notReady("no latched stop to clear")
        }
        cc.releaseEstop()
        return CommandReply.ok("stop clear requested; poll: stop status")
    }

    override fun stopEnd(): CommandReply = endControl(confirmVariant = false)

    override fun stopEndConfirm(): CommandReply {
        val cc = controller.controlController
        val state = cc.endControlState.value
        if (!state.awaitingHoistConfirm) {
            return CommandReply.notReady("no hoist confirmation pending")
        }
        cc.onEndControlHoistConfirm()
        val next = cc.endControlState.value
        return CommandReply.ok(
            "hoist confirmed step=${next.step.name.lowercase()}; poll: stop status"
        )
    }

    override fun stopAbHold(holdMs: Long): CommandReply {
        if (!controller.connected) {
            return CommandReply.notReady("not connected; A+B stop not delivered")
        }
        val deviceId = 99001
        scope.launch {
            val cc = controller.controlController
            cc.handleRawInput(
                RawInput(
                    deviceId = deviceId,
                    button = GamepadButton.A,
                    isActionDown = true,
                    eventTime = session.clock.uptimeMs()
                )
            )
            cc.handleRawInput(
                RawInput(
                    deviceId = deviceId,
                    button = GamepadButton.B,
                    isActionDown = true,
                    eventTime = session.clock.uptimeMs()
                )
            )
            delay(holdMs)
            cc.handleRawInput(
                RawInput(
                    deviceId = deviceId,
                    button = GamepadButton.B,
                    isActionDown = false,
                    eventTime = session.clock.uptimeMs()
                )
            )
            cc.handleRawInput(
                RawInput(
                    deviceId = deviceId,
                    button = GamepadButton.A,
                    isActionDown = false,
                    eventTime = session.clock.uptimeMs()
                )
            )
        }
        return CommandReply.ok("A+B injected hold_ms=$holdMs; poll: stop status")
    }

    override fun diagnosticSnapshot(): DiagnosticCommandSnapshot {
        val cc = controller.controlController
        val state = cc.state.value
        val status = channel.status.value
        val inference = status?.inference
        val notice = state.activeNotice ?: state.notices.firstOrNull()
        val sticks = cc.sticks
        val source = when (val inputSource = sticks.inputSource) {
            null -> null
            InputSourceId.Virtual -> "virtual"
            InputSourceId.Command -> "command"
            is InputSourceId.Device -> "device:${inputSource.id}"
        }
        val telemetry = channel.telemetry.value
        return DiagnosticCommandSnapshot(
            connected = controller.connected,
            route = status?.route?.name?.removePrefix("ROUTE_STATE_"),
            inference = inference?.let { current ->
                current.state.name.removePrefix("STATE_") +
                    if (current.policy.isNotBlank()) "/${current.policy}" else ""
            },
            battery = telemetry?.battery,
            imu = telemetry?.imu,
            motors = telemetry?.motors.orEmpty(),
            motorCount = telemetry?.motorCount ?: 0,
            notices = state.notices.size,
            activeNotice = notice?.code,
            inputSource = source,
            deviceName = controller.deviceSummary.name,
            pressedButtons = state.pressedButtons.map { it.name }.sorted(),
            leftX = sticks.leftX,
            leftY = sticks.leftY,
            rightX = sticks.rightX,
            rightY = sticks.rightY,
            leftTrigger = sticks.leftTrigger,
            rightTrigger = sticks.rightTrigger
        )
    }

    override fun otaSnapshot(): OtaState {
        throw CommandNotReady("desktop 不支持 OTA 更新")
    }

    override fun otaCheck() {
        throw CommandNotReady("desktop 不支持 OTA 更新")
    }

    override fun otaDownload() {
        throw CommandNotReady("desktop 不支持 OTA 更新")
    }

    override fun otaInstall() {
        throw CommandNotReady("desktop 不支持 OTA 更新")
    }

    override fun uiSnapshot(): UiNavigationSnapshot? =
        controller.sessionState.let { UiNavigationSnapshot(it.route, it.settingsTab) }

    override fun navigateUi(
        route: AppRoute,
        settingsTab: String?
    ): UiNavigationSnapshot? = controller.commandNavigate(route, settingsTab)

    override fun uiNodes(prefix: String?): List<UiActionNode> = uiActions.nodes(prefix)

    override fun uiClick(id: String): UiActionResult = uiActions.click(id)

    override fun uiInput(id: String, text: String): UiActionResult = uiActions.input(id, text)

    private fun endControl(confirmVariant: Boolean): CommandReply {
        val before = controller.confirmState
        val body = controller.bodyStatus
        val cc = controller.controlController
        val state = cc.state.value
        if (!controller.connected) {
            return CommandReply.notReady(EndControlReducer.BLOCK_DISCONNECTED)
        }
        if (before.failure != null || before.mode == ConfirmPageMode.VALIDATION_ERROR) {
            return CommandReply.notReady(EndControlReducer.BLOCK_VALIDATION)
        }
        if (!before.inSession) {
            return CommandReply.notReady(EndControlReducer.BLOCK_NOT_SESSION)
        }
        val stop = cc.stopFeedback.value
        val stopConfirmed = StopSafetyPolicy.isConfirmed(stop)
        if (!stopConfirmed &&
            (body.state == RobotBodyState.UNKNOWN || body.state == RobotBodyState.STALE ||
                state.stateUnknown)
        ) {
            return CommandReply.notReady(EndControlReducer.BLOCK_UNKNOWN)
        }
        if (state.protectFailed || ProtectionStatePolicy.blocksMotion(state.protectionState)) {
            return CommandReply.notReady(EndControlReducer.BLOCK_PROTECT_FAILED)
        }
        if (StopSafetyPolicy.isUnconfirmed(stop)) {
            return CommandReply.notReady(EndControlReducer.BLOCK_STOP_UNCONFIRMED)
        }
        if (body.state == RobotBodyState.DISABLED && !stopConfirmed) {
            if (!cc.endControlSession()) {
                return CommandReply.notReady("当前没有进行中的控制会话")
            }
            return CommandReply.ok("session ended; poll: confirm status")
        }
        cc.onControlWorkspaceEndControl()
        val next = cc.endControlState.value
        if (next.step == EndControlStep.BLOCKED) {
            return CommandReply.notReady(
                next.blockReason ?: if (confirmVariant) "无法结束控制" else "end control blocked"
            )
        }
        if (next.step == EndControlStep.COMPLETED || controller.confirmState.sessionEnded) {
            return CommandReply.ok("session ended; poll: confirm status")
        }
        return if (confirmVariant) {
            CommandReply.ok(
                "end control started step=${next.step.name.lowercase()}; " +
                    "wait stop confirmation; poll: stop status/confirm status"
            )
        } else {
            CommandReply.ok(
                "end control step=${next.step.name.lowercase()}; poll: stop status"
            )
        }
    }
}
