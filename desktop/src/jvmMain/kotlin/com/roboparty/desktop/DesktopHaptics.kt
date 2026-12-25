// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.domain.model.HapticsEngine
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.HapticsRumbleMapper
import com.gamepad.controller.domain.model.HapticsSuppressReason
import com.gamepad.controller.domain.model.HapticsTriggerOutcome
import com.gamepad.controller.domain.model.HapticsVibrator
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.platform.AppLogger
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 桌面振动器：把 `HapticsEvent.timingsMs` 的“振/停”时序分段映射到外接手柄左右马达 rumble。
 * 无外接手柄时 `hasVibrator=false` 由 HapticsEngine 静默降级并记录日志，不改变业务状态。
 */
class DesktopHapticsVibrator(
    private val hub: DesktopGamepadHub,
    private val logger: AppLogger,
    private val scheduleStep: ((Long, () -> Unit) -> (() -> Unit))? = null
) : HapticsVibrator, AutoCloseable {

    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "desktop-haptics").apply { isDaemon = true }
    }
    private val lock = Any()
    private val pending = mutableListOf<() -> Unit>()
    private var activeIndex: Int? = null

    override fun hasVibrator(): Boolean = hub.hasConnectedController()

    override fun vibrate(timingsMs: LongArray): Boolean {
        if (timingsMs.isEmpty()) return false
        val index = hub.firstConnectedIndex() ?: run {
            logger.warn(
                "HapticsDesktop",
                "no gamepad connected; rumble skipped pattern=${timingsMs.joinToString(",")}"
            )
            return false
        }
        val timeline = HapticsRumbleMapper.map(timingsMs)
        if (timeline.steps.isEmpty()) return false

        synchronized(lock) {
            pending.forEach { cancel -> runCatching { cancel() } }
            pending.clear()
            activeIndex?.let { previous ->
                if (previous != index) hub.vibrate(previous, 0f, 0f, 0)
            }
            activeIndex = index
            timeline.steps.forEach { step ->
                val action = {
                    if (step.active) {
                        val ok = hub.vibrate(index, 1f, 1f, step.durationMs.toInt())
                        if (!ok) logger.warn("HapticsDesktop", "rumble on failed index=$index")
                    } else {
                        hub.vibrate(index, 0f, 0f, 0)
                        if (activeIndex == index) activeIndex = null
                    }
                }
                if (step.atMs == 0L) {
                    action()
                } else {
                    val scheduler = scheduleStep ?: defaultSchedule()
                    pending += scheduler(step.atMs, action)
                }
            }
        }
        return true
    }

    private fun defaultSchedule(): (Long, () -> Unit) -> (() -> Unit) =
        { delayMs, action ->
            val future: ScheduledFuture<*> =
                executor.schedule(action, delayMs, TimeUnit.MILLISECONDS)
            val cancel: () -> Unit = { future.cancel(false) }
            cancel
        }

    override fun close() {
        synchronized(lock) {
            pending.forEach { cancel -> runCatching { cancel() } }
            pending.clear()
            activeIndex?.let { hub.vibrate(it, 0f, 0f, 0) }
            activeIndex = null
        }
        executor.shutdownNow()
    }
}

/** 没有手柄/未接入适配器时的默认振动器：静默返回失败，由策略记录降级。 */
class UnavailableHapticsVibrator : HapticsVibrator {
    override fun hasVibrator(): Boolean = false
    override fun vibrate(timingsMs: LongArray): Boolean = false
}

/** 桌面振动策略控制器：与 Android 共用 [HapticsEngine]（开关 + 掌机终端 + 冷却 + 静默降级）。 */
class DesktopHapticsController(
    private val logger: AppLogger,
    private val terminal: TerminalType,
    private val vibrator: HapticsVibrator
) : AutoCloseable {

    private val engine = HapticsEngine(vibrator)
    private val lock = Any()
    private var lastOutcome: HapticsTriggerOutcome? = null
    private var lastEnabled: Boolean = false

    fun trigger(event: HapticsEvent, enabled: Boolean): HapticsTriggerOutcome {
        val outcome = engine.trigger(event, enabled, terminal)
        synchronized(lock) {
            lastOutcome = outcome
            lastEnabled = enabled
        }
        val suppressed = outcome.suppressedReason
        val result = resultLabel(outcome)
        logger.info(
            TAG,
            "event=${event.wire} terminal=${terminal.name.lowercase()} " +
                "enabled=${if (enabled) 1 else 0} accepted=${if (outcome.accepted) 1 else 0} " +
                "result=$result pattern=${event.timingsMs.joinToString(",")}"
        )
        return outcome
    }

    fun statusLine(): String {
        val outcome = synchronized(lock) { lastOutcome } ?: return "last_event=none last_result=none"
        return "last_event=${outcome.event.wire} last_result=${resultLabel(outcome)} " +
            "last_accepted=${if (outcome.accepted) 1 else 0} " +
            "last_enabled=${if (synchronized(lock) { lastEnabled }) 1 else 0} " +
            "last_terminal=${terminal.name.lowercase()}"
    }

    private fun resultLabel(outcome: HapticsTriggerOutcome): String {
        val reason = outcome.suppressedReason
        return when {
            reason != null -> "suppressed_${reason.name.lowercase()}"
            outcome.vibrateSucceeded == true -> "vibrated"
            else -> "vibrate_failed_degraded"
        }
    }

    override fun close() {
        (vibrator as? AutoCloseable)?.close()
    }

    companion object {
        const val TAG = "Haptics"
        val NO_MOTOR_REASON = HapticsSuppressReason.NO_MOTOR
    }
}
