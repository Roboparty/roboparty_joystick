// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.ControlStep
import com.gamepad.controller.domain.model.DiscoveryEvent
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.RobotBodyState
import com.gamepad.controller.domain.model.StopFeedbackMode
import com.gamepad.controller.domain.model.StopFeedbackUiFactory
import com.gamepad.controller.domain.model.StopStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopControlFlowTest {

    @Test
    fun `desktop virtual robot connects through shared control workspace stop end and lease`() = runBlocking {
        val dir = Files.createTempDirectory("rp-desktop-control")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val profile = windowProfiles.first { it.id == "handheld" }
            val session = DesktopWindowSession(profile, dir)
            val controller = DesktopSessionController(session, profile, scope)
            repeat(10) { controller.onAboutVersionTap() }
            assertTrue(controller.developerEnabled)
            assertTrue(controller.addVirtualRobot("客厅"))
            val robot = session.virtualRobots.all().single()
            val host = VirtualTargets.host(robot.id)
            session.settings.serverHost = host
            session.settings.serverPort = VirtualTargets.DEFAULT_PORT
            val colorSession = session.pairingUseCase.startColorPairing()
            session.pairingUseCase.submitColors(colorSession.sessionId, robot.pairingColors)
            controller.refreshBindings()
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
            assertTrue(controller.connected)
            controller.onConfirmPrimary()
            assertEquals(AppRoute.CONTROL, controller.sessionState.route)
            assertTrue(controller.safetyNotice.visible)
            listOf(0, 1, 2).forEach { controller.onSafetyToggle(it) }
            controller.onSafetyConfirm()
            assertFalse(controller.safetyNotice.visible)

            val cc = controller.controlController
            waitUntil { cc.state.value.leaseState == LeaseState.HELD && cc.state.value.connected }
            assertEquals("inference", cc.state.value.skillState?.state)
            assertEquals(RobotBodyState.INFERENCE, controller.bodyStatus.state)
            val initial = cc.currentControlWorkspaceUi()
            assertTrue(initial.canDrive)
            assertEquals(listOf("default", "amp", "soft"), initial.mode.options.map { it.policy })

            // 虚拟控件：左摇杆与转向写入虚拟通道。
            cc.onJoystickTouchMove(0.6f, 0.1f)
            waitUntil { session.virtualRobots.debug(robot.id).lastInput.contains("lx=") }
            cc.onJoystickTouchRelease()
            cc.onYawStickTouch(-0.5f)
            waitUntil { session.virtualRobots.debug(robot.id).lastInput.contains("lt=0.50") }
            cc.onYawStickRelease()

            // 推理 -> 失能 -> 使能 -> 复位 -> 推理。
            cc.onControlWorkspaceStateClick(ControlStep.DISABLED)
            assertNotNull(cc.controlWorkspaceDialog.value)
            cc.onControlWorkspaceDialogConfirm()
            waitUntil {
                cc.state.value.skillState?.state == "disabled" &&
                    cc.controlWorkspacePending.value == null
            }
            assertEquals(RobotBodyState.DISABLED, controller.bodyStatus.state)
            cc.onControlWorkspaceStateClick(ControlStep.ENABLED)
            waitUntil { cc.state.value.skillState?.state == "enabled" }
            cc.onControlWorkspaceStateClick(ControlStep.RESET)
            assertNotNull(cc.controlWorkspaceDialog.value)
            cc.onControlWorkspaceDialogConfirm()
            waitUntil { cc.state.value.skillState?.state == "reset" }
            cc.onControlWorkspaceStateClick(ControlStep.INFERENCE)
            waitUntil { cc.state.value.skillState?.state == "inference" }

            // 控制权释放/重新获取。
            controller.releaseControl()
            waitUntil { cc.state.value.leaseState == LeaseState.IDLE }
            assertFalse(cc.currentControlWorkspaceUi().canDrive)
            controller.requestControl()
            waitUntil { cc.state.value.leaseState == LeaseState.HELD }

            // 停止四阶段 + 确认停止锁存。
            cc.onControlWorkspaceStopMotion()
            waitUntil { cc.stopFeedback.value.stage == StopStage.CONFIRMED }
            assertEquals(
                StopFeedbackMode.CONFIRMED,
                StopFeedbackUiFactory.derive(cc.stopFeedback.value, connected = true).mode
            )

            // 结束控制：确认停止后清停止锁存并进入 T-23。
            cc.onControlWorkspaceEndControl()
            waitUntil { controller.confirmState.sessionEnded && controller.sessionState.route == AppRoute.CONFIRM }
            assertTrue(controller.confirmState.sessionEnded)
            assertFalse(controller.confirmState.inSession)
            assertEquals(StopStage.IDLE, cc.stopFeedback.value.stage)
            assertFalse(cc.state.value.controlStopLatched)
        } finally {
            scope.cancel()
            dir.toFile().deleteRecursively()
        }
    }

    private fun waitUntil(timeoutMs: Long = 4_000L, condition: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!condition()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                error("condition not met within ${timeoutMs}ms")
            }
            Thread.sleep(10L)
        }
    }
}
