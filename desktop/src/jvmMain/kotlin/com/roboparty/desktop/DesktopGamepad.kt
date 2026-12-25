// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.platform.AppLogger
import com.studiohartman.jamepad.Configuration
import com.studiohartman.jamepad.ControllerManager
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** 一次轮询到的桌面手柄状态快照（按 Jamepad index 区分）。 */
data class DesktopGamepadSnapshot(
    val index: Int,
    val name: String,
    val connected: Boolean,
    val buttons: Set<GamepadButton> = emptySet(),
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    val lt: Float = 0f,
    val rt: Float = 0f
) {
    fun toProfile(): DeviceProfile = DeviceProfile(
        deviceId = deviceIdForIndex(index),
        name = name.ifBlank { "Gamepad $index" }
    )

    companion object {
        fun deviceIdForIndex(index: Int): Int = 1000 + index
    }
}

interface DesktopGamepadSource {
    fun poll(): List<DesktopGamepadSnapshot>
    fun vibrate(index: Int, left: Float, right: Float, durationMs: Int): Boolean
    fun close()
}

class EmptyDesktopGamepadSource : DesktopGamepadSource {
    override fun poll(): List<DesktopGamepadSnapshot> = emptyList()
    override fun vibrate(index: Int, left: Float, right: Float, durationMs: Int): Boolean = false
    override fun close() = Unit
}

/** Jamepad/SDL2 外接手柄源：跨平台原生库随 Jamepad 打包；初始化失败时静默降级为空源并记录日志。 */
class JamepadDesktopGamepadSource(
    private val logger: AppLogger,
    private val maxControllers: Int = 4
) : DesktopGamepadSource {

    private val manager: ControllerManager? = runCatching {
        val config = Configuration().apply { maxNumControllers = maxControllers }
        ControllerManager(config).also { it.initSDLGamepad() }
    }.onSuccess {
        logger.info("DesktopGamepad", "Jamepad/SDL2 initialized (max_controllers=$maxControllers)")
    }.onFailure { error ->
        logger.warn(
            "DesktopGamepad",
            "Jamepad/SDL2 unavailable (keyboard still works): " +
                "${error.javaClass.simpleName}: ${error.message}"
        )
    }.getOrNull()

    override fun poll(): List<DesktopGamepadSnapshot> {
        val active = manager ?: return emptyList()
        val result = mutableListOf<DesktopGamepadSnapshot>()
        for (index in 0 until maxControllers) {
            val state = runCatching { active.getState(index) }.getOrNull() ?: continue
            if (!state.isConnected) continue
            val buttons = buildSet {
                if (state.a) add(GamepadButton.A)
                if (state.b) add(GamepadButton.B)
                if (state.x) add(GamepadButton.X)
                if (state.y) add(GamepadButton.Y)
                if (state.lb) add(GamepadButton.LB)
                if (state.rb) add(GamepadButton.RB)
                if (state.start) add(GamepadButton.START)
                if (state.back) add(GamepadButton.SELECT)
                if (state.leftStickClick) add(GamepadButton.L3)
                if (state.rightStickClick) add(GamepadButton.R3)
                if (state.dpadUp) add(GamepadButton.DPAD_UP)
                if (state.dpadDown) add(GamepadButton.DPAD_DOWN)
                if (state.dpadLeft) add(GamepadButton.DPAD_LEFT)
                if (state.dpadRight) add(GamepadButton.DPAD_RIGHT)
            }
            result += DesktopGamepadSnapshot(
                index = index,
                name = state.controllerType,
                connected = true,
                buttons = buttons,
                lx = state.leftStickX,
                ly = state.leftStickY,
                rx = state.rightStickX,
                ry = state.rightStickY,
                lt = state.leftTrigger,
                rt = state.rightTrigger
            )
        }
        return result
    }

    override fun vibrate(index: Int, left: Float, right: Float, durationMs: Int): Boolean {
        val active = manager ?: return false
        return runCatching {
            active.doVibration(
                index,
                left.coerceIn(0f, 1f),
                right.coerceIn(0f, 1f),
                durationMs.coerceAtLeast(0)
            )
        }.onFailure { error ->
            logger.warn(
                "DesktopGamepad",
                "rumble failed index=$index: ${error.javaClass.simpleName}: ${error.message}"
            )
        }.getOrDefault(false)
    }

    override fun close() {
        runCatching { manager?.quitSDLGamepad() }
    }
}

/**
 * 进程级手柄热插拔中心：轮询真实 Jamepad 源并把快照分发给各窗口输入适配器；
 * 同时支持命令行调试口切换假外接手柄（用于无硬件环境验证热插拔与假 rumble 日志）。
 */
class DesktopGamepadHub(
    private val source: DesktopGamepadSource?,
    private val logger: AppLogger,
    private val dispatch: ((() -> Unit) -> Unit) = { action ->
        if (SwingUtilities.isEventDispatchThread()) action() else SwingUtilities.invokeLater(action)
    }
) : AutoCloseable {

    private val lock = Any()
    private val listeners = mutableListOf<(List<DesktopGamepadSnapshot>) -> Unit>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "desktop-gamepad-poll").apply { isDaemon = true }
    }
    private var running = false
    private var pollFuture: ScheduledFuture<*>? = null
    @Volatile private var fakeConnected = false
    @Volatile private var lastSnapshots: List<DesktopGamepadSnapshot> = emptyList()

    private val fakeIndex = 90
    private val fakeSnapshot = DesktopGamepadSnapshot(
        index = fakeIndex,
        name = "Fake Gamepad",
        connected = true
    )

    fun start(intervalMs: Long = 20L) {
        synchronized(lock) {
            if (running) return
            running = true
            pollFuture = scheduler.scheduleWithFixedDelay(
                { pollOnce() },
                0L,
                intervalMs,
                TimeUnit.MILLISECONDS
            )
        }
    }

    fun addListener(listener: (List<DesktopGamepadSnapshot>) -> Unit) {
        synchronized(lock) { listeners += listener }
        val current = lastSnapshots
        dispatch { listener(current) }
    }

    fun removeListener(listener: (List<DesktopGamepadSnapshot>) -> Unit) {
        synchronized(lock) { listeners -= listener }
    }

    fun currentSnapshots(): List<DesktopGamepadSnapshot> = lastSnapshots

    fun connectedIndices(): List<Int> = lastSnapshots.filter { it.connected }.map { it.index }

    fun firstConnectedIndex(): Int? = connectedIndices().firstOrNull()

    fun hasConnectedController(): Boolean = connectedIndices().isNotEmpty()

    fun pollOnce() {
        val real = runCatching { source?.poll().orEmpty() }.onFailure { error ->
            logger.warn("DesktopGamepad", "poll failed: ${error.javaClass.simpleName}: ${error.message}")
        }.getOrDefault(emptyList())
        val snapshots = if (fakeConnected) real + fakeSnapshot else real
        val targets: List<(List<DesktopGamepadSnapshot>) -> Unit>
        synchronized(lock) {
            val previous = lastSnapshots.filter { it.connected }.associateBy { it.index }
            val current = snapshots.filter { it.connected }.associateBy { it.index }
            (current.keys - previous.keys).forEach { index ->
                logger.info(
                    "DesktopGamepad",
                    "connected index=$index name=${current[index]?.name.orEmpty()}"
                )
            }
            (previous.keys - current.keys).forEach { index ->
                logger.info("DesktopGamepad", "disconnected index=$index")
            }
            lastSnapshots = snapshots
            targets = listeners.toList()
        }
        dispatch { targets.forEach { it(snapshots) } }
    }

    fun setFakeConnected(connected: Boolean) {
        if (fakeConnected == connected) return
        fakeConnected = connected
        logger.info("DesktopGamepad", "fake_gamepad=${if (connected) "on" else "off"}")
        pollOnce()
    }

    fun vibrate(index: Int, left: Float, right: Float, durationMs: Int): Boolean {
        val l = left.coerceIn(0f, 1f)
        val r = right.coerceIn(0f, 1f)
        if (index == fakeIndex) {
            logger.info(
                "FakeRumble",
                "index=$index left=${fmt(l)} right=${fmt(r)} duration_ms=$durationMs"
            )
            return true
        }
        val ok = runCatching { source?.vibrate(index, l, r, durationMs) == true }
            .getOrDefault(false)
        logger.info(
            "DesktopRumble",
            "index=$index left=${fmt(l)} right=${fmt(r)} duration_ms=$durationMs " +
                "ok=${if (ok) 1 else 0}"
        )
        return ok
    }

    override fun close() {
        synchronized(lock) {
            running = false
            pollFuture?.cancel(false)
            pollFuture = null
            listeners.clear()
        }
        scheduler.shutdownNow()
        runCatching { source?.close() }
    }

    private fun fmt(value: Float): String =
        String.format(Locale.US, "%.2f", value)
}
