// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotProfile

/** 应用壳一次派生所需的全部平台/会话输入（Android 与桌面共用同一套工厂）。 */
data class AppDerivedInput(
    val connectionStatus: ConnectionStatus,
    val connected: Boolean,
    val serverHost: String,
    val serverPort: Int,
    val connectionError: String?,
    val displayHost: String,
    val displayPort: Int,
    val robotName: String?,
    val firmwareVersion: String?,
    val connectionMode: String?,
    val batterySocPercent: Float?,
    val bodyStatus: RobotBodyStatusUi,
    val appVersion: String,
    val terminalType: TerminalType,
    val hasGamepad: Boolean,
    val detailMode: Boolean,
    val route: AppRoute,
    val confirmState: ConfirmFlowState,
    val controlState: RobotControlState,
    val stopFeedback: StopFeedbackState,
    val robotIdentity: DeviceIdentity? = null,
    val fullAbout: FullAbout? = null,
    val publicAbout: PublicAbout? = null,
    val deviceConnectionMode: String = connectionMode.orEmpty(),
    val deviceAppVersion: String = appVersion,
    val deviceBinding: RobotBindingStore.Binding? = null,
    val currentBinding: RobotBindingStore.Binding? = null,
    val visibleBindings: List<RobotBindingStore.Binding> = emptyList(),
    val developerEnabled: Boolean = false,
    val showVirtualDebug: Boolean = false,
    val profiles: List<VirtualRobotProfile> = emptyList(),
    val debugStates: Map<String, VirtualRobotDebugState> = emptyMap(),
    val connectedHost: String? = null,
    val offlineBindingsShowRobotInfo: Boolean = false,
    val isPaired: (VirtualRobotProfile) -> Boolean = { false }
)

/** 应用壳统一派生模型输出：Home/MyDevices/GlobalStatus/DeviceSummary/Detail/Speed/Developer。 */
data class AppDerivedModels(
    val homeUi: HomeUiModel,
    val globalStatus: GlobalStatusUi,
    val deviceSummary: DeviceSummary,
    val deviceDetailModel: DeviceDetailModel,
    val myDevicesState: MyDevicesState,
    val myDevicesPrimary: MyDevicesPrimaryActionUi,
    val speedAvailability: SpeedUiAvailability,
    val developerUiState: DeveloperUiState,
    val candidates: List<VirtualRobotCandidate>,
    val showRobotInfoEntry: Boolean,
    val bodyStatus: RobotBodyStatusUi,
    val batterySocPercent: Float?
)

/**
 * Android 与桌面共用的派生模型工厂。
 *
 * 两端不再各自拼 HomeSummary/MyDevices/GlobalStatus/DeviceDetail/Developer 状态，
 * 只提供真实平台输入（关于/身份/电池/本体/连接/绑定），输出同一份壳层模型。
 */
object AppShellModelFactory {

    fun derive(input: AppDerivedInput): AppDerivedModels {
        val connected = input.connected
        val confirmState = input.confirmState
        val validationError = confirmState.failure != null ||
            confirmState.mode == ConfirmPageMode.VALIDATION_ERROR
        val disconnectedInSession = confirmState.inSession && !connected

        val deviceSummary = DeviceSummaryFactory.from(
            DeviceInfoInput(
                fullAbout = input.fullAbout,
                publicAbout = input.publicAbout,
                identity = input.robotIdentity,
                binding = input.deviceBinding,
                host = input.displayHost,
                port = input.displayPort,
                connectionMode = input.deviceConnectionMode,
                connected = connected,
                appVersion = input.deviceAppVersion,
                body = input.bodyStatus,
                batterySocPercent = input.batterySocPercent
            )
        )
        val deviceDetailModel = DeviceDetailModelFactory.from(deviceSummary)

        val myDevicesState = MyDevicesPolicy.buildState(
            connected = connected,
            currentSummary = deviceSummary,
            currentBinding = input.currentBinding,
            bindings = input.visibleBindings,
            disconnectedInSession = disconnectedInSession
        )
        val myDevicesPrimary = MyDevicesPolicy.currentPrimary(
            connected = connected,
            validationError = validationError,
            inSession = confirmState.inSession,
            confirmedInCurrentConnection = confirmState.confirmedInCurrentConnection,
            disconnectedInSession = disconnectedInSession
        )
        val speedAvailability = SpeedUiAvailability(
            connected = connected,
            disconnectedInSession = disconnectedInSession,
            validationError = validationError
        )

        val confirmStatus = if (connected) {
            when {
                validationError -> HomeConfirmStatus.VALIDATION_ERROR
                confirmState.inSession || confirmState.confirmedInCurrentConnection ->
                    HomeConfirmStatus.CONFIRMED
                else -> HomeConfirmStatus.NOT_CONFIRMED
            }
        } else {
            null
        }
        val speedLimitLabel = if (connected) {
            SettingsCenterPolicy.formatSpeed(SettingsCenterPolicy.SPEED_DEFAULT_TENTHS) +
                "（${SettingsCenterPolicy.EFFECTIVE_UNSYNCED}）"
        } else {
            null
        }
        val homeUi = HomeUiModelFactory.derive(
            HomeInput(
                connectionStatus = input.connectionStatus,
                serverHost = input.displayHost,
                serverPort = input.displayPort,
                connectionError = input.connectionError,
                robotName = input.robotName,
                firmwareVersion = input.firmwareVersion,
                connectionMode = input.connectionMode,
                speedLimitLabel = speedLimitLabel,
                batterySoc = input.batterySocPercent,
                bodyStatus = input.bodyStatus,
                leaseState = if (connected) input.controlState.leaseState else LeaseState.IDLE,
                appBlocked = if (connected) input.controlState.appBlocked else false,
                appVersion = input.appVersion,
                terminalType = input.terminalType,
                hasGamepad = input.hasGamepad,
                detailMode = input.detailMode,
                confirmStatus = confirmStatus,
                confirmInSession = confirmState.inSession,
                historyDevices = myDevicesState.history
            )
        )

        val statusState = input.controlState.copy(
            connectionStatus = if (connected) {
                ConnectionStatus.CONNECTED
            } else {
                ConnectionStatus.DISCONNECTED
            }
        )
        val globalStatus = GlobalStatusPolicy.derive(
            ControlGlobalStatusFactory.from(
                state = statusState,
                stopFeedback = input.stopFeedback,
                inSession = confirmState.inSession,
                validationError = validationError,
                batterySocPercent = input.batterySocPercent,
                onControl = input.route == AppRoute.CONTROL
            )
        )

        val developerUiState = VirtualRobotPresentation.developerState(
            developerModeEnabled = input.developerEnabled,
            showVirtualDebug = input.showVirtualDebug,
            profiles = input.profiles,
            isPaired = input.isPaired,
            connectedHost = input.connectedHost?.takeIf { connected },
            debugState = { id ->
                input.debugStates[id] ?: VirtualRobotDebugState(robotId = id)
            }
        )
        val candidates = VirtualRobotPresentation.candidates(
            developerModeEnabled = input.developerEnabled,
            profiles = input.profiles,
            isPaired = input.isPaired
        )
        val showRobotInfoEntry = SettingsCenterPolicy.hasRobotInfo(
            connected = connected,
            hasPublicAbout = input.publicAbout != null,
            hasFullAbout = input.fullAbout != null
        ) || (
            input.offlineBindingsShowRobotInfo &&
                (input.deviceBinding != null || input.visibleBindings.isNotEmpty())
            )

        return AppDerivedModels(
            homeUi = homeUi,
            globalStatus = globalStatus,
            deviceSummary = deviceSummary,
            deviceDetailModel = deviceDetailModel,
            myDevicesState = myDevicesState,
            myDevicesPrimary = myDevicesPrimary,
            speedAvailability = speedAvailability,
            developerUiState = developerUiState,
            candidates = candidates,
            showRobotInfoEntry = showRobotInfoEntry,
            bodyStatus = input.bodyStatus,
            batterySocPercent = input.batterySocPercent
        )
    }
}
