// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.ConfirmFlowState
import com.gamepad.controller.domain.model.ControlStep
import com.gamepad.controller.domain.model.EndControlStep
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.ProtectionState
import com.gamepad.controller.domain.model.ProtectionStatePolicy
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.StopFeedbackMode
import com.gamepad.controller.domain.model.StopFeedbackUiFactory
import com.gamepad.controller.domain.model.StopStage
import com.gamepad.controller.platform.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import roboparty.v1.Skill.SkillState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
    val start = System.currentTimeMillis()
    while (!condition()) {
        if (System.currentTimeMillis() - start > timeoutMs) {
            error("condition not met within ${timeoutMs}ms")
        }
        Thread.sleep(10L)
    }
}

class RobotControlControllerTest {

    private class MemoryRobotStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private object TestClock : AppClock {
        private val origin = System.nanoTime()
        override fun uptimeMs(): Long = (System.nanoTime() - origin) / 1_000_000L
        override fun nowMs(): Long = System.currentTimeMillis()
    }

    private class Harness {
        val robots = VirtualRobotManager(MemoryRobotStorage(), { 1_000L }, Random(3))
        val channel: VirtualControlChannel
        val controller: RobotControlController
        val toasts = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Boolean>>()
        val routes = java.util.concurrent.CopyOnWriteArrayList<AppRoute>()
        @Volatile var confirm = ConfirmFlowState(
            connected = true,
            validated = true,
            confirmedInCurrentConnection = true,
            inSession = true
        )
        var safetyVisible = false

        init {
            robots.add("客厅")
            channel = VirtualControlChannel(robots)
            controller = RobotControlController(
                channel = channel,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                clock = TestClock,
                confirmState = { confirm },
                updateConfirmState = { confirm = it },
                onOpenRoute = { routes += it },
                isControlRoute = { true },
                safetyModalVisible = { safetyVisible },
                inSession = { confirm.inSession },
                skillBusy = { false },
                onToast = { message, warn -> toasts += message to warn },
                sendIntervalMs = 5L
            )
        }

        fun connect(): String {
            val host = VirtualTargets.host("1")
            runBlocking { channel.connect(host, VirtualTargets.DEFAULT_PORT) }
            waitUntil { controller.state.value.leaseState == LeaseState.HELD && controller.state.value.connected }
            return host
        }

        fun close() {
            controller.close()
            channel.destroy()
        }
    }

    @Test
    fun `virtual control channel drives state machine joystick stop ab end control and lease`() = runBlocking {
        val h = Harness()
        try {
            val host = h.connect()
            val debugId = VirtualTargets.idFromHost(host)!!
            val initial = h.controller.currentControlWorkspaceUi()
            assertTrue(initial.canDrive)
            assertEquals("default", initial.mode.activePolicy)
            assertEquals(listOf("default", "amp", "soft"), initial.mode.options.map { it.policy })

            // 摇杆/转向写入虚拟通道，产生真实控制帧。
            h.controller.onJoystickTouchMove(0.8f, 0.2f)
            waitUntil {
                h.robots.debug(debugId).lastInput.contains("lx=") &&
                    !h.robots.debug(debugId).lastInput.contains("lx=0.00")
            }
            h.controller.onJoystickTouchRelease()
            // 状态重同步请求走同一控制状态机。
            h.controller.onControlWorkspaceResync()
            assertTrue(h.toasts.any { it.first.contains("正在重新同步") })
            waitUntil { h.toasts.any { it.first.contains("状态已同步") } }
            h.controller.onYawStickTouch(0.7f)
            waitUntil { h.robots.debug(debugId).lastInput.contains("rt=0.70") }
            h.controller.onYawStickRelease()
            waitUntil { h.robots.debug(debugId).frameCount > 0L }

            // 推理 -> 失能（确认弹窗）-> 使能 -> 复位（确认弹窗）-> 推理。
            h.controller.onControlWorkspaceStateClick(ControlStep.DISABLED)
            assertNotNull(h.controller.controlWorkspaceDialog.value)
            h.controller.onControlWorkspaceDialogConfirm()
            waitUntil {
                h.controller.state.value.skillState?.state == "disabled" &&
                    h.controller.controlWorkspacePending.value == null
            }
            h.controller.onControlWorkspaceStateClick(ControlStep.ENABLED)
            waitUntil { h.controller.state.value.skillState?.state == "enabled" }
            h.controller.onControlWorkspaceStateClick(ControlStep.RESET)
            assertNotNull(h.controller.controlWorkspaceDialog.value)
            h.controller.onControlWorkspaceDialogConfirm()
            waitUntil { h.controller.state.value.skillState?.state == "reset" }
            h.controller.onControlWorkspaceStateClick(ControlStep.INFERENCE)
            waitUntil {
                h.controller.state.value.skillState?.state == "inference" &&
                    h.controller.state.value.skillState?.activePolicy == "default"
            }

            // 停止四阶段：请求 -> 收到 -> 确认，锁存操控。
            h.controller.onControlWorkspaceStopMotion()
            assertEquals(StopStage.REQUEST_SENT, h.controller.stopFeedback.value.stage)
            waitUntil { h.controller.stopFeedback.value.stage == StopStage.CONFIRMED }
            assertTrue(h.controller.stopFeedback.value.stoppedLocked)
            val stopUi = StopFeedbackUiFactory.derive(h.controller.stopFeedback.value, connected = true)
            assertEquals(StopFeedbackMode.CONFIRMED, stopUi.mode)
            assertFalse(h.controller.currentControlWorkspaceUi().canDrive)

            // 解除停止清锁存并重新同步；虚拟通道重新授予租约。
            h.controller.onControlWorkspaceUnlockStop()
            waitUntil {
                h.controller.stopFeedback.value.stage == StopStage.IDLE &&
                    h.controller.state.value.leaseState == LeaseState.HELD
            }
            assertTrue(h.controller.currentControlWorkspaceUi().canDrive)

            // A+B 同时按住满 1 秒触发停止；单键动作被抑制。
            h.controller.handleRawInput(
                RawInput(deviceId = 1, button = GamepadButton.A, isActionDown = true, eventTime = TestClock.uptimeMs())
            )
            h.controller.handleRawInput(
                RawInput(deviceId = 1, button = GamepadButton.B, isActionDown = true, eventTime = TestClock.uptimeMs())
            )
            waitUntil(timeoutMs = 3_000L) { h.controller.stopFeedback.value.stage == StopStage.CONFIRMED }
            h.controller.handleRawInput(
                RawInput(deviceId = 1, button = GamepadButton.B, isActionDown = false, eventTime = TestClock.uptimeMs())
            )
            h.controller.handleRawInput(
                RawInput(deviceId = 1, button = GamepadButton.A, isActionDown = false, eventTime = TestClock.uptimeMs())
            )
            h.controller.onControlWorkspaceUnlockStop()
            waitUntil {
                h.controller.stopFeedback.value.stage == StopStage.IDLE &&
                    h.controller.state.value.leaseState == LeaseState.HELD
            }

            // 结束控制：确认停止后直接清停止锁存并进入 T-23（不弹吊绳/失能确认）。
            h.controller.onControlWorkspaceEndControl()
            waitUntil(timeoutMs = 4_000L) {
                h.confirm.sessionEnded && AppRoute.CONFIRM in h.routes
            }
            assertTrue(h.confirm.sessionEnded)
            assertFalse(h.confirm.inSession)
            assertEquals(AppRoute.CONFIRM, h.routes.last())
            assertEquals(StopStage.IDLE, h.controller.stopFeedback.value.stage)
            assertFalse(h.controller.state.value.controlStopLatched)
            assertEquals(EndControlStep.IDLE, h.controller.endControlState.value.step)

            // 控制权释放/重新获取：HELD -> IDLE -> HELD。
            h.confirm = ConfirmFlowState(
                connected = true,
                validated = true,
                confirmedInCurrentConnection = true,
                inSession = true
            )
            h.controller.releaseControl()
            waitUntil { h.controller.state.value.leaseState == LeaseState.IDLE }
            assertFalse(h.controller.currentControlWorkspaceUi().canDrive)
            assertTrue(
                h.controller.currentControlWorkspaceUi().rejectReason.orEmpty().contains("未获取到控制权")
            )
            h.controller.requestControl()
            waitUntil { h.controller.state.value.leaseState == LeaseState.HELD }
            assertTrue(h.controller.currentControlWorkspaceUi().canDrive)
        } finally {
            h.close()
        }
    }

    @Test
    fun `unexpected disconnect marks stop unreachable and state unknown`() = runBlocking {
        val h = Harness()
        try {
            h.connect()
            h.controller.onControlWorkspaceStopMotion()
            assertEquals(StopStage.REQUEST_SENT, h.controller.stopFeedback.value.stage)
            // 断连时停止未确认，转为 unreachable 且状态未知。
            h.channel.disconnect()
            waitUntil {
                h.controller.stopFeedback.value.unreachable &&
                    h.controller.state.value.stateUnknown
            }
            val ui = StopFeedbackUiFactory.derive(h.controller.stopFeedback.value, connected = false)
            assertEquals(StopFeedbackMode.UNREACHABLE, ui.mode)
            assertTrue(ui.guideHardware)
            val ws = h.controller.currentControlWorkspaceUi()
            assertFalse(ws.canDrive)
            assertEquals("连接已中断 · 状态未知", ws.alert)
        } finally {
            h.close()
        }
    }

    @Test
    fun `cancel event zeros held control input latches recenter without firing key action`() = runBlocking {
        val h = Harness()
        try {
            h.connect()
            h.controller.handleRawInput(
                RawInput(
                    deviceId = 7,
                    axes = AxesState(lx = 0.8f, ly = -0.5f),
                    eventTime = TestClock.uptimeMs()
                )
            )
            waitUntil { h.controller.sticks.leftX > 0.7f }
            h.controller.handleRawInput(
                RawInput(
                    deviceId = 7,
                    button = GamepadButton.A,
                    isActionDown = true,
                    eventTime = TestClock.uptimeMs()
                )
            )
            h.controller.handleRawInput(
                RawInput(
                    deviceId = 7,
                    eventTime = TestClock.uptimeMs(),
                    isCancelEvent = true
                )
            )
            assertTrue(h.controller.requiresRecenter)
            assertEquals(0f, h.controller.sticks.leftX, 0.0001f)
            assertTrue(h.controller.state.value.pressedButtons.isEmpty())

            // 中性轴帧清除回中门闩，之后的新轴输入恢复生效。
            h.controller.handleRawInput(
                RawInput(deviceId = 7, axes = AxesState.ZERO, eventTime = TestClock.uptimeMs())
            )
            waitUntil { !h.controller.requiresRecenter }
            h.controller.handleRawInput(
                RawInput(
                    deviceId = 7,
                    axes = AxesState(ly = -0.8f),
                    eventTime = TestClock.uptimeMs()
                )
            )
            waitUntil { h.controller.sticks.leftY < -0.7f }
        } finally {
            h.close()
        }
    }

    @Test
    fun `protection four states lock driving according to shared policy`() {
        fun skill(protect: String, stale: Boolean = false) = SkillState.newBuilder()
            .setState("inference")
            .setActivePolicy("default")
            .setProtectState(protect)
            .setStale(stale)
            .build()

        assertEquals(ProtectionState.PROTECTING, ProtectionStatePolicy.fromSkillState(skill("protecting")))
        assertEquals(ProtectionState.DISABLED, ProtectionStatePolicy.fromSkillState(skill("disabled")))
        assertEquals(ProtectionState.PROTECT_FAILED, ProtectionStatePolicy.fromSkillState(skill("protect_failed")))
        assertEquals(ProtectionState.UNKNOWN, ProtectionStatePolicy.fromSkillState(skill("unknown")))
        assertEquals(ProtectionState.UNKNOWN, ProtectionStatePolicy.fromSkillState(skill("protecting", stale = true)))

        for ((raw, expected) in listOf(
            "protecting" to ProtectionState.PROTECTING,
            "disabled" to ProtectionState.DISABLED,
            "protect_failed" to ProtectionState.PROTECT_FAILED,
            "unknown" to ProtectionState.UNKNOWN
        )) {
            val state = if (raw == "disabled") {
                SkillState.newBuilder().setState("disabled").setProtectState(raw).build()
            } else {
                skill(raw)
            }
            val ui = com.gamepad.controller.domain.model.ControlWorkspacePolicy.derive(
                com.gamepad.controller.domain.model.ControlWorkspaceInput(
                    connected = true,
                    skillState = state,
                    leaseState = LeaseState.HELD,
                    protectionState = expected,
                    protectFailed = expected == ProtectionState.PROTECT_FAILED
                )
            )
            assertFalse(ui.canDrive, "expected driving locked for $raw")
            assertNotNull(ui.protection)
        }
    }

    @Test
    fun `stale pending at already reached step does not block next transition`() = runBlocking {
        val h = Harness()
        try {
            h.connect()
            // 模拟状态快照已到达目标、但确认协程续体尚未清掉 pending 的竞态窗口。
            val field = RobotControlController::class.java.getDeclaredField("_controlWorkspacePending")
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val pending = field.get(h.controller) as kotlinx.coroutines.flow.MutableStateFlow<com.gamepad.controller.domain.model.ControlPendingRequest?>
            pending.value = com.gamepad.controller.domain.model.ControlPendingRequest(
                ControlStep.INFERENCE,
                "stale"
            )

            h.controller.onControlWorkspaceStateClick(ControlStep.DISABLED)
            val dialog = h.controller.controlWorkspaceDialog.value
            assertNotNull(dialog)
            assertEquals(ControlStep.DISABLED, dialog?.plan?.targetStep)
            assertNull(h.controller.controlWorkspacePending.value)
            h.controller.onControlWorkspaceDialogConfirm()
            waitUntil {
                h.controller.state.value.skillState?.state == "disabled" &&
                    h.controller.controlWorkspacePending.value == null
            }
        } finally {
            h.close()
        }
    }
}
