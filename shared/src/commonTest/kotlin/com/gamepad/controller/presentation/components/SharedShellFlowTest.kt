// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.settings.SafetyAcknowledgementStorage
import com.gamepad.controller.data.settings.SafetyAcknowledgementStore
import com.gamepad.controller.domain.model.AppOverlay
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionEvent
import com.gamepad.controller.domain.model.AppSessionReducer
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.ConfirmFlowEvent
import com.gamepad.controller.domain.model.ConfirmFlowReducer
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DeviceSummaryFactory
import com.gamepad.controller.domain.model.DeviceDetailModelFactory
import com.gamepad.controller.domain.model.DeviceInfoInput
import com.gamepad.controller.domain.model.GuideReturnTarget
import com.gamepad.controller.domain.model.GuideTopic
import com.gamepad.controller.domain.model.HomeConfirmStatus
import com.gamepad.controller.domain.model.HomeCtaAction
import com.gamepad.controller.domain.model.HomeFeatureId
import com.gamepad.controller.domain.model.HomeInput
import com.gamepad.controller.domain.model.HomeUiModelFactory
import com.gamepad.controller.domain.model.MyDevicesPolicy
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.RobotBodyStatusUi
import com.gamepad.controller.domain.model.SafetyCancelDecision
import com.gamepad.controller.domain.model.SafetyCancelInput
import com.gamepad.controller.domain.model.SafetyNoticeEvent
import com.gamepad.controller.domain.model.SafetyNoticePolicy
import com.gamepad.controller.domain.model.SafetyNoticeReducer
import com.gamepad.controller.domain.model.SafetyNoticeState
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SettingsGroup
import com.gamepad.controller.domain.model.SpeedSyncState
import com.gamepad.controller.domain.model.TerminalType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedShellFlowTest {

    private fun home(
        status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
        body: RobotBodyStatusUi? = null,
        confirmStatus: HomeConfirmStatus? = null,
        inSession: Boolean = false
    ) = HomeUiModelFactory.derive(
        HomeInput(
            connectionStatus = status,
            serverHost = "virtual://1",
            robotName = "rp1",
            bodyStatus = body,
            confirmStatus = confirmStatus,
            confirmInSession = inSession,
            appVersion = "1.3.0",
            terminalType = TerminalType.TABLET
        )
    )

    @Test
    fun homeAndNonControlRoutesShareTheSingleSessionReducer() {
        val disconnected = home()
        var state = AppSessionState()
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.CtaClick(HomeCtaAction.OPEN_DISCOVER),
            disconnected
        )
        assertEquals(AppRoute.DISCOVER, state.route)
        state = AppSessionReducer.reduce(state, AppSessionEvent.Back, disconnected)
        assertEquals(AppRoute.HOME, state.route)

        for ((feature, route) in listOf(
            HomeFeatureId.DEVICES to AppRoute.MY_DEVICES,
            HomeFeatureId.GUIDE to AppRoute.GUIDE,
            HomeFeatureId.SAFETY to AppRoute.SAFETY,
            HomeFeatureId.SETTINGS to AppRoute.SETTINGS,
            HomeFeatureId.ABOUT to AppRoute.SETTINGS
        )) {
            val next = AppSessionReducer.reduce(
                AppSessionState(),
                AppSessionEvent.FeatureClick(feature),
                disconnected
            )
            assertEquals(route, next.route)
            assertEquals(AppOverlay.NONE, next.overlay)
            assertEquals(AppRoute.HOME, AppSessionReducer.reduce(next, AppSessionEvent.Back, disconnected).route)
        }
        val about = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.FeatureClick(HomeFeatureId.ABOUT),
            disconnected
        )
        assertEquals("about", about.settingsTab)

        val safetyFromSettings = AppSessionReducer.reduce(
            AppSessionState(route = AppRoute.SETTINGS, settingsTab = "about"),
            AppSessionEvent.OpenGuide(GuideTopic.SAFETY, GuideReturnTarget.SETTINGS),
            disconnected
        )
        assertEquals(AppRoute.GUIDE, safetyFromSettings.route)
        assertEquals(GuideTopic.SAFETY.storageKey, safetyFromSettings.guideTopic)
        val back = AppSessionReducer.reduce(safetyFromSettings, AppSessionEvent.Back, disconnected)
        assertEquals(AppRoute.SETTINGS, back.route)
        assertEquals("about", back.settingsTab)
    }

    @Test
    fun pairedVirtualConnectConfirmSafetyThenControlFlowRemembersRobotAndVersion() {
        val connectedHome = home(
            status = ConnectionStatus.CONNECTED,
            body = RobotBodyStatusUi(RobotBodyState.DISABLED, "失能", "机器人已失能，电机未使能"),
            confirmStatus = HomeConfirmStatus.NOT_CONFIRMED
        )
        assertEquals(HomeCtaAction.OPEN_CONFIRM, connectedHome.cta.action)

        var confirm = ConfirmFlowState(connected = true)
        confirm = ConfirmFlowReducer.reduce(
            confirm,
            ConfirmFlowEvent.ValidationCompleted(
                connected = true,
                failure = null,
                speedSync = SpeedSyncState.Unavailable
            )
        )
        assertEquals(ConfirmPageMode.FIRST_CONFIRM, confirm.mode)
        assertTrue(confirm.canStartControl)
        confirm = ConfirmFlowReducer.reduce(confirm, ConfirmFlowEvent.StartControl)
        assertTrue(confirm.inSession)
        assertEquals(ConfirmPageMode.CURRENT_DEVICE, confirm.mode)

        var safety = SafetyNoticeReducer.reduce(
            SafetyNoticeState(),
            SafetyNoticeEvent.Open("SN-1", "rp1")
        )
        assertTrue(safety.visible)
        // 未满三项不可确认；取消只在失能态放行。
        assertFalse(safety.canConfirm)
        assertEquals(
            SafetyCancelDecision.BlockNotDisabled,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = true, bodyState = RobotBodyState.ENABLED)
            )
        )
        assertEquals(
            SafetyCancelDecision.AllowReturnConfirm,
            SafetyNoticePolicy.cancelDecision(
                SafetyCancelInput(connected = true, bodyState = RobotBodyState.DISABLED)
            )
        )
        listOf(0, 1, 2).forEach { index ->
            safety = SafetyNoticeReducer.reduce(safety, SafetyNoticeEvent.Toggle(index))
        }
        assertTrue(safety.canConfirm)
        safety = SafetyNoticeReducer.reduce(safety, SafetyNoticeEvent.Confirm)
        assertFalse(safety.visible)

        val storage = FakeAckStorage()
        val store = SafetyAcknowledgementStore(storage)
        store.acknowledge("SN-1", "v2.3")
        assertTrue(store.hasAcknowledged("SN-1", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-2", "v2.3"))
        assertFalse(store.hasAcknowledged("SN-1", "v2.4"))
    }

    @Test
    fun fullSettingsCenterKeepsMotionControllerAboutAndDeveloperGroups() {
        assertEquals(
            listOf(
                SettingsGroup.MOTION,
                SettingsGroup.CONTROLLER,
                SettingsGroup.ABOUT
            ),
            SettingsCenterPolicy.visibleGroups(TerminalType.TABLET, developerModeEnabled = false)
        )
        assertEquals(
            listOf(
                SettingsGroup.MOTION,
                SettingsGroup.CONTROLLER,
                SettingsGroup.ABOUT,
                SettingsGroup.DEVELOPER
            ),
            SettingsCenterPolicy.visibleGroups(TerminalType.HANDHELD, developerModeEnabled = true)
        )
        assertEquals(
            SettingsGroup.DEVELOPER,
            SettingsCenterPolicy.resolveInitialGroup("developer", TerminalType.TABLET, true)
        )
        assertEquals(
            SettingsGroup.MOTION,
            SettingsCenterPolicy.resolveInitialGroup("developer", TerminalType.TABLET, false)
        )
    }

    @Test
    fun deviceDetailAndTrustRevokeDialogUseSharedModels() {
        val summary = DeviceSummaryFactory.from(
            DeviceInfoInput(
                host = "virtual://1",
                port = 9000,
                connectionMode = "虚拟连接",
                connected = true,
                appVersion = "1.3.0",
                body = RobotBodyStatusUi(RobotBodyState.DISABLED, "失能", "机器人已失能，电机未使能")
            )
        )
        val detail = DeviceDetailModelFactory.from(summary)
        assertTrue(detail.rows.any { it.label == "连接方式" && it.value == "虚拟连接" })
        val trust = MyDevicesPolicy.trustFromApps(
            apps = listOf(
                PairedApp(appKeyId = "virtual-app-key", deviceName = "掌机", scopes = listOf("read")),
                PairedApp(appKeyId = "other", deviceName = "平板", revoked = true)
            ),
            ownAppKeyId = "virtual-app-key",
            targetKey = "SN-1",
            targetName = "rp1"
        )
        assertEquals(2, trust.items.size)
        assertTrue(trust.items.first().isCurrentDevice)
        assertTrue(trust.items.first().canDelete)
        assertFalse(trust.items.last().canDelete)
        val dialog = MyDevicesPolicy.trustDeleteDialog(trust.items.first())
        assertTrue(dialog.title.contains("删除已配对设备"))
        assertTrue(dialog.message.contains("virtual-app-key"))
        assertTrue(dialog.message.contains("当前掌机设备"))
    }

    private class FakeAckStorage : SafetyAcknowledgementStorage {
        private val keys = linkedSetOf<String>()
        override fun readAll(): Set<String> = keys.toSet()
        override fun put(key: String) {
            keys += key
        }
        override fun clear() {
            keys.clear()
        }
    }
}
