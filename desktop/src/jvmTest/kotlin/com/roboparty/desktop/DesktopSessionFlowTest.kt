// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.ConfirmPageMode
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.MyDevicesPrimaryAction
import com.gamepad.controller.domain.model.SAFETY_NOTICE_VERSION
import com.gamepad.controller.domain.model.SettingsCenterPolicy
import com.gamepad.controller.domain.model.SettingsGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSessionFlowTest {

    @Test
    fun `paired virtual robot connects confirm safety then control and remembers per robot and version`() = runBlocking {
        val dir = Files.createTempDirectory("rp-desktop-flow")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val session = DesktopWindowSession(windowProfiles.first { it.id == "handheld" }, dir)
            val controller = DesktopSessionController(
                session = session,
                profile = windowProfiles.first { it.id == "handheld" },
                scope = scope
            )
            assertEquals(AppRoute.HOME, controller.sessionState.route)

            // 首次解锁开发者模式并添加虚拟机器人（设置中心完整分组包含运动/手柄/关于 + 开发者）。
            repeat(10) { controller.onAboutVersionTap() }
            assertTrue(controller.developerEnabled)
            assertEquals(
                listOf(
                    SettingsGroup.MOTION,
                    SettingsGroup.CONTROLLER,
                    SettingsGroup.ABOUT,
                    SettingsGroup.DEVELOPER
                ),
                SettingsCenterPolicy.visibleGroups(
                    controller.profile.terminal,
                    controller.developerEnabled
                )
            )
            assertTrue(controller.addVirtualRobot("客厅"))
            val robot = session.virtualRobots.all().single()
            val host = VirtualTargets.host(robot.id)

            // 走真实共享配对用例生成绑定（配对成功页由 05 流程调用同一 PairingUseCase）。
            session.settings.serverHost = host
            session.settings.serverPort = VirtualTargets.DEFAULT_PORT
            val colorSession = session.pairingUseCase.startColorPairing()
            session.pairingUseCase.submitColors(colorSession.sessionId, robot.pairingColors)
            assertTrue(session.isVirtualPaired(robot))
            controller.refreshBindings()

            controller.syncCandidates()
            val displayKey = robot.id
            val candidate = controller.discoveryState.devices.firstOrNull { it.virtualId == robot.id }
                ?: error("虚拟候选未进入发现列表")
            controller.applyDiscovery(DiscoveryEvent.CardClick(candidate.key))
            controller.applyDiscovery(
                DiscoveryEvent.ConnectClick(
                    ssid = candidate.key,
                    savedPassword = null,
                    robotConnected = false
                )
            )
            assertEquals(AppRoute.CONFIRM, controller.sessionState.route)
            assertTrue(controller.connected)
            assertEquals(ConfirmPageMode.FIRST_CONFIRM, controller.confirmState.mode)
            assertTrue(controller.confirmState.canStartControl)

            // 确认机器人 → 首次安全须知 → 控制路由。
            controller.onConfirmPrimary()
            assertEquals(AppRoute.CONTROL, controller.sessionState.route)
            assertTrue(controller.safetyNotice.visible)
            assertFalse(controller.safetyNotice.canConfirm)
            controller.onSafetyToggle(0)
            controller.onSafetyToggle(1)
            controller.onSafetyToggle(2)
            assertTrue(controller.safetyNotice.canConfirm)
            controller.onSafetyConfirm()
            assertFalse(controller.safetyNotice.visible)
            assertTrue(
                session.safetyAcknowledgements.hasAcknowledged(
                    controller.currentRobotIdForTest(),
                    SAFETY_NOTICE_VERSION
                )
            )
            assertFalse(
                session.safetyAcknowledgements.hasAcknowledged(
                    controller.currentRobotIdForTest(),
                    "v2.4"
                )
            )

            // 断开后重连同一机器人：跳过安全须知（按机器人 + 版本记忆）。
            controller.onConfirmDisconnect()
            assertEquals(AppRoute.HOME, controller.sessionState.route)
            assertFalse(controller.connected)
            controller.syncCandidates()
            val linked = controller.discoveryState.devices.firstOrNull { it.virtualId == robot.id }
                ?: error("已配对虚拟机器人未进入发现列表")
            assertTrue(linked.paired)
            controller.applyDiscovery(DiscoveryEvent.CardClick(linked.key))
            controller.applyDiscovery(
                DiscoveryEvent.ConnectClick(
                    ssid = linked.key,
                    savedPassword = null,
                    robotConnected = false
                )
            )
            assertEquals(AppRoute.CONFIRM, controller.sessionState.route)
            controller.onConfirmPrimary()
            assertEquals(AppRoute.CONTROL, controller.sessionState.route)
            assertFalse(controller.safetyNotice.visible)

            // 我的设备/信任列表与吊销确认弹窗数据来自共享模型。
            controller.refreshBindings()
            assertEquals(1, controller.myDevicesState.bindings.size)
            assertEquals(1, controller.myDevicesState.current?.let { 1 } ?: 0)
            controller.refreshTrust(null)
            waitUntil { controller.myDevicesTrust.loaded }
            val item = controller.myDevicesTrust.items.single()
            assertEquals("virtual-app-key", item.appKeyId)
            assertTrue(item.isCurrentDevice)
            controller.revokeTrust(item.appKeyId, controller.myDevicesTrust.targetKey)
            waitUntil { controller.myDevicesTrust.items.firstOrNull()?.revoked == true }
            assertTrue(controller.myDevicesTrust.items.single().revoked)

            // 使用引导/安全须知/关于设备详情数据可用。
            assertTrue(controller.deviceDetailModel.rows.any { it.label == "型号" })
            assertTrue(displayKey.isNotBlank())
        } finally {
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `two desktop windows keep independent routes profiles and safety state`() = runBlocking {
        val root = Files.createTempDirectory("rp-desktop-two")
        val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val handheldProfile = windowProfiles.first { it.id == "handheld" }
            val tabletProfile = windowProfiles.first { it.id == "tablet" }
            val handheldSession = DesktopWindowSession(handheldProfile, root.resolve("handheld"))
            val tabletSession = DesktopWindowSession(tabletProfile, root.resolve("tablet"))
            val handheld = DesktopSessionController(handheldSession, handheldProfile, scopeA)
            val tablet = DesktopSessionController(tabletSession, tabletProfile, scopeB)

            repeat(10) { handheld.onAboutVersionTap() }
            assertTrue(handheld.addVirtualRobot("掌机虚拟"))
            assertTrue(handheld.developerEnabled)
            assertFalse(tablet.developerEnabled)
            assertTrue(tablet.profiles.isEmpty())
            assertTrue(handheld.profiles.isNotEmpty())

            handheld.dispatchSession(
                com.gamepad.controller.domain.model.AppSessionEvent.FeatureClick(
                    com.gamepad.controller.domain.model.HomeFeatureId.SETTINGS
                ),
                handheld.homeUi
            )
            assertEquals(AppRoute.SETTINGS, handheld.sessionState.route)
            assertEquals(AppRoute.HOME, tablet.sessionState.route)

            repeat(10) { tablet.onAboutVersionTap() }
            assertTrue(tablet.addVirtualRobot("平板虚拟"))
            assertEquals(listOf("掌机虚拟"), handheld.profiles.map { it.name })
            assertEquals(listOf("平板虚拟"), tablet.profiles.map { it.name })
        } finally {
            scopeA.cancel()
            scopeB.cancel()
            root.toFile().deleteRecursively()
        }
    }


    @Test
    fun `desktop keeps base warning toast and confirm fallback semantics`() = runBlocking {
        val dir = Files.createTempDirectory("rp-desktop-capabilities")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val profile = windowProfiles.first { it.id == "handheld" }
            val session = DesktopWindowSession(profile, dir)
            val controller = DesktopSessionController(session, profile, scope)

            controller.onMyDevicesPrimaryAction(MyDevicesPrimaryAction.ENTER_CONTROL)
            assertEquals("当前设备不可进入控制", controller.toastMessage)
            assertTrue(controller.toastWarning)

            controller.onMyDevicesPrimaryAction(MyDevicesPrimaryAction.OPEN_CONFIRM)
            assertEquals(AppRoute.CONFIRM, controller.sessionState.route)
        } finally {
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `desktop switching second virtual robot refreshes summary and safety identity`() = runBlocking {
        val dir = Files.createTempDirectory("rp-desktop-switch")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val profile = windowProfiles.first { it.id == "handheld" }
            val session = DesktopWindowSession(profile, dir)
            val controller = DesktopSessionController(session, profile, scope)
            repeat(10) { controller.onAboutVersionTap() }
            assertTrue(controller.addVirtualRobot("机器人A"))
            assertTrue(controller.addVirtualRobot("机器人B"))
            val robotA = session.virtualRobots.all().first { it.name == "机器人A" }
            val robotB = session.virtualRobots.all().first { it.name == "机器人B" }
            val hostA = VirtualTargets.host(robotA.id)
            val hostB = VirtualTargets.host(robotB.id)
            for (robot in listOf(robotA, robotB)) {
                val host = VirtualTargets.host(robot.id)
                session.settings.serverHost = host
                session.settings.serverPort = VirtualTargets.DEFAULT_PORT
                val colorSession = session.pairingUseCase.startColorPairing()
                session.pairingUseCase.submitColors(colorSession.sessionId, robot.pairingColors)
                assertTrue(session.isVirtualPaired(robot))
                controller.refreshBindings()
            }

            fun connect(robot: com.gamepad.controller.data.virtual.VirtualRobotProfile) {
                controller.syncCandidates()
                val candidate = controller.discoveryState.devices.firstOrNull { it.virtualId == robot.id }
                    ?: error("虚拟候选未进入发现列表")
                controller.applyDiscovery(DiscoveryEvent.CardClick(candidate.key))
                controller.applyDiscovery(
                    DiscoveryEvent.ConnectClick(
                        ssid = candidate.key,
                        savedPassword = null,
                        robotConnected = false
                    )
                )
                assertEquals(AppRoute.CONFIRM, controller.sessionState.route)
                controller.onConfirmPrimary()
                assertEquals(AppRoute.CONTROL, controller.sessionState.route)
            }

            connect(robotA)
            assertEquals(VirtualTargets.displayName("机器人A"), controller.deviceSummary.name)
            assertEquals(hostA, controller.deviceSummary.host)
            val idA = controller.currentRobotIdForTest()
            assertTrue(controller.safetyNotice.visible)
            assertEquals(idA, controller.safetyNotice.robotId)
            listOf(0, 1, 2).forEach { controller.onSafetyToggle(it) }
            controller.onSafetyConfirm()
            assertTrue(session.safetyAcknowledgements.hasAcknowledged(idA, SAFETY_NOTICE_VERSION))

            controller.onConfirmDisconnect()
            assertEquals(AppRoute.HOME, controller.sessionState.route)
            assertFalse(controller.connected)

            connect(robotB)
            assertEquals(VirtualTargets.displayName("机器人B"), controller.deviceSummary.name)
            assertEquals(hostB, controller.deviceSummary.host)
            val idB = controller.currentRobotIdForTest()
            assertNotEquals(idA, idB)
            assertTrue(controller.safetyNotice.visible)
            assertEquals(idB, controller.safetyNotice.robotId)
            assertFalse(session.safetyAcknowledgements.hasAcknowledged(idB, SAFETY_NOTICE_VERSION))
            listOf(0, 1, 2).forEach { controller.onSafetyToggle(it) }
            controller.onSafetyConfirm()
            assertTrue(session.safetyAcknowledgements.hasAcknowledged(idB, SAFETY_NOTICE_VERSION))
            assertTrue(session.safetyAcknowledgements.hasAcknowledged(idA, SAFETY_NOTICE_VERSION))
        } finally {
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 2000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                error("condition not met within ${timeoutMs}ms")
            }
            kotlinx.coroutines.delay(5L)
        }
    }

    private fun DesktopSessionController.currentRobotIdForTest(): String {
        val summary = deviceSummary
        val binding = connectedBindingForTest()
        val host = connectedHost ?: session.settings.serverHost.orEmpty()
        return listOf(
            summary.serial,
            summary.softwareSn,
            summary.machineId,
            binding?.serial.orEmpty(),
            "$host:${session.settings.serverPort ?: 9000}"
        ).firstOrNull { it.isNotBlank() } ?: "robot"
    }

    private fun DesktopSessionController.connectedBindingForTest() =
        connectedHost?.let { host ->
            session.bindingStore.loadAll().firstOrNull { it.host == host }
        }
}
