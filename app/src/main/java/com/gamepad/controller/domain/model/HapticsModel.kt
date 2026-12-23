// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * 掌机四类高价值振动事件（HTML 原型 §8 / 23 文档）。
 *
 * [timingsMs] 沿用 Web `navigator.vibrate` 语义：依次为“振动、停顿、振动…”的毫秒数；
 * Android 播放前在开头补 0ms 延迟，不改变时长比例。
 */
enum class HapticsEvent(
    val wire: String,
    val label: String,
    val timingsMs: LongArray,
    val cooldownMs: Long
) {
    CONNECT_SUCCESS(
        wire = "connect_success",
        label = "连接成功 · 单次轻快短振",
        timingsMs = longArrayOf(40L),
        cooldownMs = 1_200L
    ),
    STOP_CONFIRMED(
        wire = "stop_confirmed",
        label = "停止已确认 · 清晰双短振",
        timingsMs = longArrayOf(45L, 55L, 45L),
        cooldownMs = 1_200L
    ),
    DISCONNECT(
        wire = "disconnect",
        label = "连接中断 · 较长警示振",
        timingsMs = longArrayOf(220L),
        cooldownMs = 1_500L
    ),
    FAIL_OR_BLOCK(
        wire = "state_fail_or_block",
        label = "请求失败/安全拦截 · 短促提示振",
        timingsMs = longArrayOf(65L),
        cooldownMs = 650L
    )
}

/** 平台振动能力抽象：无马达、调用异常均返回 false，由调用方静默降级。 */
interface HapticsVibrator {
    fun hasVibrator(): Boolean
    fun vibrate(timingsMs: LongArray): Boolean
}

enum class HapticsSuppressReason {
    DISABLED,
    TABLET,
    NO_MOTOR,
    COOLDOWN
}

data class HapticsTriggerOutcome(
    val event: HapticsEvent,
    val vibrateRequested: Boolean,
    val vibrateSucceeded: Boolean? = null,
    val suppressedReason: HapticsSuppressReason? = null
) {
    val accepted: Boolean get() = vibrateRequested
}

data class HapticsRuntimeState(
    val lastTriggeredAtMs: Map<HapticsEvent, Long> = emptyMap()
)

/**
 * 振动策略与触发状态：仅掌机 + 开关开启 + 有马达才请求振动；
 * 同事件冷却期内重复触发被抑制，避免重复事件造成连续振动；调用失败静默降级。
 */
class HapticsEngine(
    private val vibrator: HapticsVibrator,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val lock = Any()
    private var state = HapticsRuntimeState()

    fun currentState(): HapticsRuntimeState = synchronized(lock) { state }

    fun reset() {
        synchronized(lock) { state = HapticsRuntimeState() }
    }

    fun trigger(
        event: HapticsEvent,
        enabled: Boolean,
        terminal: TerminalType,
        nowMs: Long = clock()
    ): HapticsTriggerOutcome = synchronized(lock) {
        if (!enabled) {
            return HapticsTriggerOutcome(
                event = event,
                vibrateRequested = false,
                suppressedReason = HapticsSuppressReason.DISABLED
            )
        }
        if (terminal != TerminalType.HANDHELD) {
            return HapticsTriggerOutcome(
                event = event,
                vibrateRequested = false,
                suppressedReason = HapticsSuppressReason.TABLET
            )
        }
        val hasMotor = runCatching { vibrator.hasVibrator() }.getOrDefault(false)
        if (!hasMotor) {
            return HapticsTriggerOutcome(
                event = event,
                vibrateRequested = false,
                suppressedReason = HapticsSuppressReason.NO_MOTOR
            )
        }
        val last = state.lastTriggeredAtMs[event]
        if (last != null && nowMs >= last && nowMs - last < event.cooldownMs) {
            return HapticsTriggerOutcome(
                event = event,
                vibrateRequested = false,
                suppressedReason = HapticsSuppressReason.COOLDOWN
            )
        }
        state = state.copy(lastTriggeredAtMs = state.lastTriggeredAtMs + (event to nowMs))
        val succeeded = runCatching { vibrator.vibrate(event.timingsMs) }.getOrDefault(false)
        HapticsTriggerOutcome(
            event = event,
            vibrateRequested = true,
            vibrateSucceeded = succeeded
        )
    }
}

/**
 * 我的设备切换/断开的阻断操作反馈映射：
 * 与 HTML `requestSwitchToRobot` / `handleDisconnectClick` 一致，仅安全门禁拦截时
 * 触发短促 `FAIL_OR_BLOCK`；正常确认框/直接连接不触发，避免与对话框重复振动。
 */
object MyDevicesHapticPolicy {
    fun eventFor(decision: DeviceSwitchDecision): HapticsEvent? = when (decision) {
        DeviceSwitchDecision.BLOCK_DISCONNECTED,
        DeviceSwitchDecision.BLOCK_UNSAFE,
        DeviceSwitchDecision.BLOCK_NOT_DISABLED -> HapticsEvent.FAIL_OR_BLOCK
        DeviceSwitchDecision.CONNECT,
        DeviceSwitchDecision.CONFIRM_SWITCH -> null
    }

    fun eventFor(decision: DeviceDisconnectDecision): HapticsEvent? = when (decision) {
        DeviceDisconnectDecision.BLOCK_DISCONNECTED,
        DeviceDisconnectDecision.BLOCK_UNSAFE,
        DeviceDisconnectDecision.BLOCK_NOT_DISABLED -> HapticsEvent.FAIL_OR_BLOCK
        DeviceDisconnectDecision.NONE,
        DeviceDisconnectDecision.CONFIRM -> null
    }
}
