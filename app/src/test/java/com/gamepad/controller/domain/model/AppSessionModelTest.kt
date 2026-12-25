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

class AppSessionModelTest {

    private fun skill(state: String, stale: Boolean = false) = SkillState.newBuilder()
        .setState(state)
        .setStale(stale)
        .build()

    private fun home(
        status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
        robotName: String? = null,
        firmware: String? = null,
        mode: String? = null,
        battery: Float? = null,
        skillState: SkillState? = null,
        lease: LeaseState = LeaseState.IDLE,
        appBlocked: Boolean = false,
        terminal: TerminalType = TerminalType.HANDHELD,
        detail: Boolean = false,
        error: String? = null,
        appVersion: String = "1.3.0"
    ): HomeUiModel = HomeUiModelFactory.derive(
        HomeInput(
            connectionStatus = status,
            serverHost = "192.168.50.1",
            serverPort = 9000,
            connectionError = error,
            robotName = robotName,
            firmwareVersion = firmware,
            connectionMode = mode,
            batterySoc = battery,
            bodyStatus = skillState?.let { RobotBodyStateMapper.map(it) },
            leaseState = lease,
            appBlocked = appBlocked,
            appVersion = appVersion,
            terminalType = terminal,
            detailMode = detail
        )
    )

    @Test
    fun disconnectedHomeShowsPrototypeShellWithoutFakeData() {
        val ui = home()

        assertFalse(ui.connected)
        assertEquals("未连接", ui.deviceTitle)
        assertEquals("未连接", ui.statusChipLabel)
        assertEquals("未连接", ui.linkLabel)
        assertNull(ui.batteryLabel)
        assertEquals(HomeCta("连接机器人", "搜索附近的设备", HomeCtaIcon.LINK, HomeCtaAction.OPEN_DISCOVER), ui.cta)
        // 未连接不再显示占位 callout / RP1.3 兜底
        assertTrue(ui.callouts.isEmpty())
        assertEquals(
            listOf(HomeFocusKey.TOOL_QUICKSTART, HomeFocusKey.TOOL_DETAIL, HomeFocusKey.TOOL_CENTER, HomeFocusKey.TOOL_FAQ),
            ui.stageFocusKeys
        )
        assertEquals(listOf("快速上手", "查看配对灯", "视角回正", "常见问题"), ui.tools.map { it.label })
        assertEquals(
            listOf("我的设备", "使用引导", "安全须知", "设置", "关于应用"),
            ui.features.map { it.label }
        )
        assertTrue(ui.features.none { it.label.contains("技能") })
        assertEquals("暂无历史设备", ui.features.first().meta)
        assertEquals("v1.3.0", ui.features.last().trailing)
        assertEquals("暂无历史设备", ui.dropdownLabel)
        assertEquals(listOf(DeviceDropdownKind.SEARCH), ui.dropdownItems.map { it.kind })
    }

    @Test
    fun tabletOfflineHidesPlaceholderCalloutsAndNeverDropsFeatureEntries() {
        val ui = home(terminal = TerminalType.TABLET)
        assertFalse(ui.connected)
        assertTrue(ui.callouts.isEmpty())
        assertEquals(5, ui.features.size)
    }

    @Test
    fun connectingAndReconnectingDisableCta() {
        for (status in listOf(ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING)) {
            val ui = home(status = status)
            assertFalse(ui.cta.enabled)
            assertEquals(HomeCtaAction.NONE, ui.cta.action)
            assertEquals("192.168.50.1:9000", ui.cta.subtitle)
        }
    }

    @Test
    fun failedConnectionShowsRealErrorAndCanRetry() {
        val ui = home(status = ConnectionStatus.FAILED, error = "connection refused")
        assertEquals("connection refused", ui.alert)
        assertEquals("connection refused", ui.cta.subtitle)
        assertEquals(HomeCtaAction.OPEN_DISCOVER, ui.cta.action)
    }

    @Test
    fun connectedHomeUsesRealRobotBodyFirmwareBatteryAndLeaseRules() {
        val ui = home(
            status = ConnectionStatus.CONNECTED,
            robotName = "rp1-lab",
            firmware = "1.2.3",
            mode = "WiFi 热点直连",
            battery = 82.4f,
            skillState = skill("inference"),
            lease = LeaseState.HELD
        )

        assertTrue(ui.connected)
        assertEquals("rp1-lab", ui.deviceTitle)
        assertEquals("已连接", ui.statusChipLabel)
        assertEquals("WiFi 热点直连", ui.linkLabel)
        assertEquals("82%", ui.batteryLabel)
        assertEquals(RobotBodyState.INFERENCE, ui.bodyState)
        assertEquals(RobotBodyStateMapper.map(skill("inference")).label, ui.bodyLabel)
        assertNull(ui.alert)
        assertEquals(HomeCtaAction.OPEN_CONTROL, ui.cta.action)
        assertEquals("进入控制", ui.cta.label)
        assertEquals(listOf("固件版本", "速度上限"), ui.callouts.map { it.title })
        assertEquals(listOf("1.2.3", "0.8 m/s（未同步）"), ui.callouts.map { it.value })
        assertEquals(HomeCalloutId.SPEED, ui.callouts.last().id)
        assertEquals("rp1-lab", ui.features.first().meta)
        assertEquals(
            listOf(DeviceDropdownKind.CURRENT, DeviceDropdownKind.SEARCH),
            ui.dropdownItems.map { it.kind }
        )
        assertEquals("当前连接", ui.dropdownItems.first().badge)
        assertTrue(ui.dropdownItems.first().sub.contains("192.168.50.1:9000"))
    }

    @Test
    fun connectedWithoutAboutDataFallsBackToRealAddressAndReusesLeasePolicy() {
        val ui = home(
            status = ConnectionStatus.CONNECTED,
            skillState = skill("enabled"),
            lease = LeaseState.IDLE
        )

        assertEquals("192.168.50.1", ui.deviceTitle)
        assertEquals("192.168.50.1", ui.linkLabel)
        assertNull(ui.batteryLabel)
        assertEquals(listOf(HomeCalloutId.FIRMWARE, HomeCalloutId.SPEED), ui.callouts.map { it.id })
        assertEquals("未上报", ui.callouts.first().value)
        assertEquals("0.8 m/s（未同步）", ui.callouts.last().value)
        assertEquals(ControlLeaseUiPolicy.NO_LEASE_MESSAGE, ui.alert)
        assertEquals(RobotBodyState.ENABLED, ui.bodyState)

        val busy = home(status = ConnectionStatus.CONNECTED, lease = LeaseState.BUSY)
        assertEquals(ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE, busy.alert)

        val blocked = home(
            status = ConnectionStatus.CONNECTED,
            lease = LeaseState.IDLE,
            appBlocked = true
        )
        assertNull(blocked.alert)
    }

    @Test
    fun staleRobotBodyStateIsShownAsStaleInsteadOfOldFact() {
        val ui = home(status = ConnectionStatus.CONNECTED, skillState = skill("inference", stale = true))
        assertEquals(RobotBodyState.STALE, ui.bodyState)
        assertEquals(RobotBodyStateMapper.LABEL_STALE, ui.bodyLabel)
    }

    @Test
    fun ctaAndFeatureNavigationUseSingleReducer() {
        val disconnected = home()
        var state = AppSessionState()
        state = AppSessionReducer.reduce(state, AppSessionEvent.Confirm, disconnected)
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
            assertEquals(
                AppRoute.HOME,
                AppSessionReducer.reduce(next, AppSessionEvent.Back, disconnected).route
            )
        }
        val about = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.FeatureClick(HomeFeatureId.ABOUT),
            disconnected
        )
        assertEquals(AppRoute.SETTINGS, about.route)
        assertEquals("about", about.settingsTab)

        val connected = home(status = ConnectionStatus.CONNECTED, robotName = "robot")
        val control = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.CtaClick(HomeCtaAction.OPEN_CONTROL),
            connected
        )
        assertEquals(AppRoute.CONTROL, control.route)
    }

    @Test
    fun deviceDropdownOverlayHandlesFocusConfirmAndBack() {
        val connected = home(status = ConnectionStatus.CONNECTED, robotName = "robot")
        var state = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.ToggleDeviceDropdown,
            connected
        )
        assertEquals(AppOverlay.DEVICE_DROPDOWN, state.overlay)
        assertEquals(DeviceDropdownKind.CURRENT, state.dropdownFocus)

        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.DOWN),
            connected
        )
        assertEquals(DeviceDropdownKind.SEARCH, state.dropdownFocus)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.UP),
            connected
        )
        assertEquals(DeviceDropdownKind.CURRENT, state.dropdownFocus)

        val control = AppSessionReducer.reduce(state, AppSessionEvent.Confirm, connected)
        assertEquals(AppRoute.CONTROL, control.route)
        assertEquals(AppOverlay.NONE, control.overlay)

        val search = AppSessionReducer.reduce(
            control.copy(overlay = AppOverlay.DEVICE_DROPDOWN, route = AppRoute.HOME),
            AppSessionEvent.MoveFocus(SessionDirection.DOWN),
            connected
        )
        val discover = AppSessionReducer.reduce(search, AppSessionEvent.Confirm, connected)
        assertEquals(AppRoute.DISCOVER, discover.route)

        val backed = AppSessionReducer.reduce(
            AppSessionState(overlay = AppOverlay.DEVICE_DROPDOWN),
            AppSessionEvent.Back,
            connected
        )
        assertEquals(AppOverlay.NONE, backed.overlay)
        assertEquals(AppRoute.HOME, backed.route)
    }

    @Test
    fun homeFocusMovesBetweenNavAndStageAndActivatesFocusedItem() {
        val disconnected = home()
        var state = AppSessionState()
        assertEquals(HomeFocusKey.PRIMARY_CTA, state.focus)

        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.UP),
            disconnected
        )
        assertEquals(HomeFocusKey.DEVICE_SWITCHER, state.focus)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.DOWN),
            disconnected
        )
        assertEquals(HomeFocusKey.PRIMARY_CTA, state.focus)

        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.RIGHT),
            disconnected
        )
        // 未连接没有 callout，右侧舞台焦点直接落到第一个工具
        assertEquals(HomeFocusKey.TOOL_QUICKSTART, state.focus)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.RIGHT),
            disconnected
        )
        assertEquals(HomeFocusKey.TOOL_DETAIL, state.focus)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.LEFT),
            disconnected
        )
        assertEquals(HomeFocusKey.TOOL_QUICKSTART, state.focus)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.RIGHT),
            disconnected
        )
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.RIGHT),
            disconnected
        )
        assertEquals(HomeFocusKey.TOOL_CENTER, state.focus)
        // 底部快捷入口按视觉顺序左右移动：常见问题按左 → 视角回正，不弹回右侧
        state = AppSessionReducer.reduce(state, AppSessionEvent.MoveFocus(SessionDirection.RIGHT), disconnected)
        assertEquals(HomeFocusKey.TOOL_FAQ, state.focus)
        state = AppSessionReducer.reduce(state, AppSessionEvent.MoveFocus(SessionDirection.RIGHT), disconnected)
        assertEquals(HomeFocusKey.TOOL_FAQ, state.focus)
        state = AppSessionReducer.reduce(state, AppSessionEvent.MoveFocus(SessionDirection.LEFT), disconnected)
        assertEquals(HomeFocusKey.TOOL_CENTER, state.focus)
        state = AppSessionReducer.reduce(state, AppSessionEvent.MoveFocus(SessionDirection.LEFT), disconnected)
        assertEquals(HomeFocusKey.TOOL_DETAIL, state.focus)
        state = AppSessionReducer.reduce(state, AppSessionEvent.MoveFocus(SessionDirection.LEFT), disconnected)
        assertEquals(HomeFocusKey.TOOL_QUICKSTART, state.focus)

        val guide = AppSessionReducer.reduce(state, AppSessionEvent.Confirm, disconnected)
        assertEquals(AppRoute.GUIDE, guide.route)
        assertEquals("快速上手", guide.guideTopic)

        val backToNav = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.LEFT),
            disconnected
        )
        assertEquals(HomeFocusKey.PRIMARY_CTA, backToNav.focus)

        val devicesFocus = state.copy(focus = HomeFocusKey.DEVICE_SWITCHER)
        val dropdown = AppSessionReducer.reduce(devicesFocus, AppSessionEvent.Confirm, disconnected)
        assertEquals(AppOverlay.DEVICE_DROPDOWN, dropdown.overlay)
        assertEquals(DeviceDropdownKind.SEARCH, dropdown.dropdownFocus)
    }

    @Test
    fun calloutAndToolClicksRouteToStubPagesAndDetailToggles() {
        var state = AppSessionState()
        val connectGuide = AppSessionReducer.reduce(
            state,
            AppSessionEvent.CalloutClick(HomeCalloutAction.OPEN_GUIDE_CONNECT),
            home()
        )
        assertEquals(AppRoute.GUIDE, connectGuide.route)
        assertEquals("连接方式", connectGuide.guideTopic)

        state = AppSessionReducer.reduce(state, AppSessionEvent.ToolClick(HomeToolId.DETAIL), home())
        assertTrue(state.detailMode)
        val detailHome = home(detail = true)
        assertEquals("查看全身", detailHome.tools.first { it.id == HomeToolId.DETAIL }.label)
        assertTrue(detailHome.tools.first { it.id == HomeToolId.DETAIL }.pressed)

        val back = AppSessionReducer.reduce(state, AppSessionEvent.Back, detailHome)
        assertFalse(back.detailMode)
        assertEquals(AppRoute.HOME, back.route)
        assertEquals(back, AppSessionReducer.reduce(back, AppSessionEvent.Back, detailHome))

        val faq = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.ToolClick(HomeToolId.FAQ),
            home()
        )
        assertEquals(AppRoute.GUIDE, faq.route)
        assertEquals("常见问题", faq.guideTopic)

        // 视角回正同时退出配对灯详情态，并递增回正请求序号（触屏点击）
        val centered = AppSessionReducer.reduce(
            state,
            AppSessionEvent.ToolClick(HomeToolId.CENTER),
            detailHome
        )
        assertFalse(centered.detailMode)
        assertEquals(1, centered.centerRequest)

        // 手柄 A 确认停在「视角回正」时同样触发一次回正
        val confirmCenter = AppSessionReducer.reduce(
            state.copy(focus = HomeFocusKey.TOOL_CENTER),
            AppSessionEvent.Confirm,
            home()
        )
        assertEquals(HomeFocusKey.TOOL_CENTER, confirmCenter.focus)
        assertEquals(1, confirmCenter.centerRequest)

        // 速度上限标注进入设置运动页
        val speedSettings = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.CalloutClick(HomeCalloutAction.OPEN_SETTINGS),
            home(status = ConnectionStatus.CONNECTED)
        )
        assertEquals(AppRoute.SETTINGS, speedSettings.route)
        assertEquals("motion", speedSettings.settingsTab)
    }

    @Test
    fun settingsTabChangedUpdatesSessionTab() {
        val state = AppSessionState(
            route = AppRoute.SETTINGS,
            focus = HomeFocusKey.NAV_SETTINGS,
            settingsTab = "motion"
        )
        val about = AppSessionReducer.reduce(
            state,
            AppSessionEvent.SettingsTabChanged("about"),
            home()
        )
        assertEquals("about", about.settingsTab)
        val controller = AppSessionReducer.reduce(
            about,
            AppSessionEvent.SettingsTabChanged("controller"),
            home()
        )
        assertEquals("controller", controller.settingsTab)
    }
}
