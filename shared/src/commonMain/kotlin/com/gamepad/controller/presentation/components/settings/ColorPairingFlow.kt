// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import com.gamepad.controller.data.auth.PairFailureCodes
import com.gamepad.controller.platform.currentEpochMillis
import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingBackend
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.PairingFailure
import com.gamepad.controller.data.auth.PairingOperationResult
import com.gamepad.controller.data.auth.PairingOwner
import com.gamepad.controller.data.auth.PairingSessionCoordinator
import com.gamepad.controller.data.auth.PairingSessionInfo
import com.gamepad.controller.data.auth.PairingUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ColorPairingStage {
    INTRO,
    STARTING,
    SELECTING,
    SUBMITTING,
    REPLAYING,
    CANCELING,
    SUCCESS,
    ERROR,
    CLOSED
}

data class ColorPairingState(
    val stage: ColorPairingStage = ColorPairingStage.INTRO,
    val session: PairingUseCase.Session? = null,
    val selectedColors: List<String> = emptyList(),
    val message: String = "",
    val error: String? = null,
    val errorCode: String? = null,
    val remainingSeconds: Long? = null,
    val remainingAttempts: Int? = null,
    val blockedUntilMs: Long? = null,
    val outcome: PairingUseCase.Outcome? = null,
    val deadlineMs: Long? = null,
    val flashStartedAtMs: Long? = null,
    val flashTiming: PairTiming = PairTiming()
) {
    val busy: Boolean
        get() = stage in setOf(
            ColorPairingStage.STARTING,
            ColorPairingStage.SUBMITTING,
            ColorPairingStage.REPLAYING,
            ColorPairingStage.CANCELING
        )

    val canClose: Boolean get() = !busy && stage != ColorPairingStage.CLOSED

    val canStart: Boolean
        get() = stage == ColorPairingStage.INTRO || stage == ColorPairingStage.ERROR

    val canAddColor: Boolean
        get() = stage == ColorPairingStage.SELECTING && !busy &&
            selectedColors.size < PairingColors.ROUNDS

    val canUndo: Boolean
        get() = stage == ColorPairingStage.SELECTING && !busy && selectedColors.isNotEmpty()

    val canClear: Boolean get() = canUndo

    val canReplay: Boolean
        get() = stage == ColorPairingStage.SELECTING && !busy && session != null

    val canSubmit: Boolean
        get() = stage == ColorPairingStage.SELECTING && !busy && session != null &&
            selectedColors.size == PairingColors.ROUNDS
}

data class ColorPairingCloseResult(
    val closed: Boolean,
    val message: String = "",
    val refresh: Boolean = false
)

private fun formatSeconds(value: Double): String {
    if (value == value.toLong().toDouble()) return value.toLong().toString()
    val tenths = kotlin.math.round(value * 10.0).toLong()
    return "${tenths / 10}.${(tenths % 10 + 10) % 10}"
}

/**
 * 灯色配对弹窗的纯 Kotlin 状态层（不依赖 Compose / Android）。
 *
 * 只负责状态流转和调用注入的 [PairingBackend]，并同步进程级
 * [PairingSessionCoordinator]；界面只渲染 [state] 和派发动作。
 * 超时通过注入的时钟与 [checkTimeout] 驱动，测试无需真实等待。
 */
class ColorPairingFlow(
    private val backend: PairingBackend,
    private val coordinator: PairingSessionCoordinator,
    private val clock: () -> Long = { currentEpochMillis() }
) {
    private val _state = MutableStateFlow(ColorPairingState())
    val state: StateFlow<ColorPairingState> = _state.asStateFlow()

    fun nowMs(): Long = clock()

    suspend fun startPairing() {
        val current = _state.value
        if (!current.canStart || current.busy) return
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-color-start")) {
            val message = "已有配对任务正在进行，请稍后再试"
            _state.value = current.copy(
                stage = ColorPairingStage.ERROR,
                session = null,
                selectedColors = emptyList(),
                outcome = null,
                deadlineMs = null,
                flashStartedAtMs = null,
                message = message,
                error = message,
                errorCode = "PAIR_BUSY",
                remainingSeconds = null,
                remainingAttempts = null,
                blockedUntilMs = null
            )
            publishFailure(message = message)
            return
        }
        _state.value = current.copy(
            stage = ColorPairingStage.STARTING,
            session = null,
            selectedColors = emptyList(),
            outcome = null,
            deadlineMs = null,
            flashStartedAtMs = null,
            message = "正在发起配对...",
            error = null,
            errorCode = null,
            remainingSeconds = null,
            remainingAttempts = null,
            blockedUntilMs = null
        )
        try {
            val session = backend.startColorPairing()
            val startedAt = clock()
            val deadline = startedAt + session.ttl.coerceAtLeast(1) * 1000L
            coordinator.bindSession(
                PairingSessionInfo(
                    sessionId = session.sessionId,
                    method = session.method,
                    owner = PairingOwner.UI,
                    ttl = session.ttl,
                    expiresAt = session.expiresAt,
                    timing = session.timing,
                    startedAtMs = startedAt
                )
            )
            coordinator.publishResult(
                PairingOperationResult(
                    ok = true,
                    source = PairingOwner.UI,
                    message = "session=${session.sessionId} method=${session.method} ttl=${session.ttl}s",
                    method = session.method,
                    sessionId = session.sessionId,
                    atMs = startedAt
                )
            )
            _state.value = _state.value.copy(
                stage = ColorPairingStage.SELECTING,
                session = session,
                selectedColors = emptyList(),
                deadlineMs = deadline,
                flashStartedAtMs = startedAt,
                flashTiming = session.timing,
                message = "请按灯板显示顺序点选 ${PairingColors.ROUNDS} 次颜色",
                error = null,
                errorCode = null,
                remainingSeconds = null,
                remainingAttempts = null,
                blockedUntilMs = null
            )
        } catch (e: CancellationException) {
            coordinator.finish()
            throw e
        } catch (e: Exception) {
            val message = "发起配对失败: ${e.message}"
            val failure = e as? PairingFailure
            coordinator.clearSession()
            publishFailure(message, e, prefix = "发起配对失败")
            _state.value = _state.value.copy(
                stage = ColorPairingStage.ERROR,
                session = null,
                selectedColors = emptyList(),
                outcome = null,
                deadlineMs = null,
                flashStartedAtMs = null,
                message = message,
                error = message,
                errorCode = failure?.code?.takeIf { it.isNotBlank() } ?: "PAIR_START_FAILED",
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts,
                blockedUntilMs = blockedUntil(failure)
            )
        } finally {
            coordinator.finish()
        }
    }

    fun addColor(color: String) {
        val current = _state.value
        if (!current.canAddColor) return
        val updated = PairingColors.append(current.selectedColors, color) ?: return
        _state.value = current.copy(selectedColors = updated, error = null)
    }

    /** 点选颜色；选满 4 次后自动提交，不需要单独的提交按钮。 */
    suspend fun addColorAndAutoSubmit(color: String) {
        addColor(color)
        if (_state.value.selectedColors.size == PairingColors.ROUNDS) {
            submit()
        }
    }

    fun undoColor() {
        val current = _state.value
        if (!current.canUndo) return
        _state.value = current.copy(
            selectedColors = PairingColors.undo(current.selectedColors),
            error = null,
            errorCode = null
        )
    }

    fun clearColors() {
        val current = _state.value
        if (!current.canClear) return
        _state.value = current.copy(
            selectedColors = emptyList(),
            error = null,
            errorCode = null
        )
    }

    /** 重新回到可发起状态（页面重新进入/切换配对方式时复用同一流程实例）。 */
    fun reset() {
        if (_state.value.busy) return
        _state.value = ColorPairingState()
    }

    suspend fun replay() {
        val current = _state.value
        val session = current.session ?: return
        if (!current.canReplay) return
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-color-replay", allowActiveSession = true)) {
            _state.value = current.copy(error = "已有配对任务正在进行，请稍后再试")
            return
        }
        _state.value = current.copy(
            stage = ColorPairingStage.REPLAYING,
            message = "正在请求重播灯色序列...",
            error = null,
            errorCode = null
        )
        try {
            val timing = backend.replayColor(session.sessionId)
            val at = clock()
            coordinator.publishResult(
                PairingOperationResult(
                    ok = true,
                    source = PairingOwner.UI,
                    message = "replayed session=${session.sessionId} method=${session.method}",
                    method = session.method,
                    sessionId = session.sessionId,
                    atMs = at
                )
            )
            _state.value = _state.value.copy(
                stage = ColorPairingStage.SELECTING,
                selectedColors = emptyList(),
                message = "已请求重播：灯板将在约 ${formatSeconds(timing.prepareS)} 秒后再次显示 " +
                    "${timing.count} 次颜色，请重新按顺序点选",
                error = null,
                errorCode = null,
                remainingAttempts = null,
                flashStartedAtMs = at,
                flashTiming = timing
            )
        } catch (e: CancellationException) {
            coordinator.finish()
            throw e
        } catch (e: Exception) {
            handleSessionFailure(current, e, "配对失败")
        } finally {
            coordinator.finish()
        }
    }

    suspend fun submit() {
        val current = _state.value
        val session = current.session ?: return
        if (!current.canSubmit) return
        val colors = PairingColors.normalizeSequence(current.selectedColors) ?: return
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-color-submit", allowActiveSession = true)) {
            _state.value = current.copy(error = "已有配对任务正在进行，请稍后再试")
            return
        }
        _state.value = current.copy(
            stage = ColorPairingStage.SUBMITTING,
            message = "正在提交颜色序列...",
            error = null
        )
        try {
            val outcome = backend.submitColors(session.sessionId, colors)
            val at = clock()
            coordinator.clearSession(session.sessionId)
            val message = if (outcome.replaced > 0) {
                "配对成功；已解除 ${outcome.replaced} 台旧设备绑定"
            } else {
                "配对成功，已保存该机器人绑定"
            }
            coordinator.publishResult(
                PairingOperationResult(
                    ok = true,
                    source = PairingOwner.UI,
                    message = message,
                    method = session.method,
                    sessionId = session.sessionId,
                    serial = outcome.serial,
                    softwareSn = outcome.softwareSn,
                    replaced = outcome.replaced,
                    appKeyId = outcome.appKeyId,
                    tlsPin = outcome.tlsSpkiSha256,
                    host = outcome.host,
                    port = outcome.port,
                    atMs = at
                )
            )
            _state.value = _state.value.copy(
                stage = ColorPairingStage.SUCCESS,
                session = null,
                selectedColors = emptyList(),
                deadlineMs = null,
                flashStartedAtMs = null,
                outcome = outcome,
                message = message,
                error = null,
                errorCode = null,
                remainingSeconds = null,
                remainingAttempts = null,
                blockedUntilMs = null
            )
        } catch (e: CancellationException) {
            coordinator.finish()
            throw e
        } catch (e: Exception) {
            handleSessionFailure(current, e, "配对失败")
        } finally {
            coordinator.finish()
        }
    }

    /**
     * 配对会话超时检查：到期后清理本地会话并通知机器人恢复灯板。
     *
     * 返回 true 表示本次调用触发了超时。界面用 [ColorPairingState.deadlineMs]
     * 和 [nowMs] 安排到期调用；测试可直接传入时间。
     */
    suspend fun checkTimeout(nowMs: Long = clock()): Boolean {
        val current = _state.value
        val session = current.session ?: return false
        val deadline = current.deadlineMs ?: return false
        if (current.stage != ColorPairingStage.SELECTING || current.busy || nowMs < deadline) {
            return false
        }
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-color-timeout", allowActiveSession = true)) {
            return false
        }
        _state.value = current.copy(
            stage = ColorPairingStage.CANCELING,
            message = "配对超时，正在恢复机器人灯板...",
            error = null
        )
        val cleanupError = try {
            backend.cancelPairing(session.sessionId)
            null
        } catch (e: CancellationException) {
            coordinator.finish()
            throw e
        } catch (e: Exception) {
            e
        }
        val message = buildString {
            append("配对超时，机器人灯板已恢复默认灯色，请重新发起配对")
            if (cleanupError != null) {
                append("（机器人清理请求失败: ${cleanupError.message}）")
            }
        }
        coordinator.clearSession(session.sessionId)
        coordinator.publishResult(
            PairingOperationResult(
                ok = false,
                source = PairingOwner.UI,
                message = message,
                method = session.method,
                sessionId = session.sessionId,
                code = "PAIR_TIMEOUT",
                atMs = clock()
            )
        )
        coordinator.finish()
        _state.value = _state.value.copy(
            stage = ColorPairingStage.ERROR,
            session = null,
            selectedColors = emptyList(),
            deadlineMs = null,
            flashStartedAtMs = null,
            outcome = null,
            message = message,
            error = message,
            errorCode = "PAIR_TIMEOUT",
            remainingSeconds = null,
            remainingAttempts = null,
            blockedUntilMs = null
        )
        return true
    }

    /**
     * 关闭/取消弹窗：忙碌时拒绝；有活动会话时先调用取消接口再关闭，
     * 取消请求自身失败也允许关闭并返回提示。
     */
    suspend fun dismiss(): ColorPairingCloseResult {
        val current = _state.value
        if (current.stage == ColorPairingStage.CLOSED) {
            return ColorPairingCloseResult(closed = true)
        }
        if (current.busy) {
            return ColorPairingCloseResult(closed = false)
        }
        if (current.stage == ColorPairingStage.SUCCESS) {
            _state.value = current.copy(stage = ColorPairingStage.CLOSED)
            return ColorPairingCloseResult(
                closed = true,
                message = current.message,
                refresh = true
            )
        }
        val session = current.session
        if (current.stage == ColorPairingStage.SELECTING && session != null) {
            if (!coordinator.tryBegin(PairingOwner.UI, "pair-color-cancel", allowActiveSession = true)) {
                val message = "已有配对任务正在进行，请稍后再试"
                _state.value = current.copy(error = message)
                return ColorPairingCloseResult(closed = false, message = message)
            }
            _state.value = current.copy(
                stage = ColorPairingStage.CANCELING,
                message = "正在取消配对...",
                error = null
            )
            var message = "已取消配对，机器人灯板将恢复默认灯色"
            var cancelError: Exception? = null
            try {
                backend.cancelPairing(session.sessionId)
            } catch (e: CancellationException) {
                coordinator.finish()
                throw e
            } catch (e: Exception) {
                cancelError = e
                message = "已取消配对（机器人清理请求失败: ${e.message}）"
            } finally {
                coordinator.clearSession(session.sessionId)
                coordinator.publishResult(
                    PairingOperationResult(
                        ok = cancelError == null,
                        source = PairingOwner.UI,
                        message = message,
                        method = session.method,
                        sessionId = session.sessionId,
                        canceled = true,
                        code = (cancelError as? PairingFailure)?.code,
                        remainingSeconds = (cancelError as? PairingFailure)?.remainingSeconds,
                        remainingAttempts = (cancelError as? PairingFailure)?.remainingAttempts,
                        atMs = clock()
                    )
                )
                coordinator.finish()
            }
            _state.value = _state.value.copy(
                stage = ColorPairingStage.CLOSED,
                session = null,
                selectedColors = emptyList(),
                deadlineMs = null,
                flashStartedAtMs = null,
                message = message,
                error = null,
                errorCode = null,
                remainingSeconds = null,
                remainingAttempts = null,
                blockedUntilMs = null
            )
            return ColorPairingCloseResult(closed = true, message = message, refresh = false)
        }
        val message = current.message
        _state.value = current.copy(
            stage = ColorPairingStage.CLOSED,
            session = null,
            selectedColors = emptyList(),
            deadlineMs = null,
            flashStartedAtMs = null,
            error = null,
            errorCode = null
        )
        return ColorPairingCloseResult(closed = true, message = message, refresh = false)
    }

    private fun handleSessionFailure(
        previous: ColorPairingState,
        error: Exception,
        prefix: String
    ) {
        val session = previous.session
        val failure = error as? PairingFailure
        val code = failure?.code.orEmpty()
        if (code == "PAIR_COLOR_INVALID") {
            val message = "$prefix: ${error.message}"
            coordinator.publishResult(
                PairingOperationResult(
                    ok = false,
                    source = PairingOwner.UI,
                    message = message,
                    method = session?.method,
                    sessionId = session?.sessionId,
                    code = code,
                    remainingSeconds = failure?.remainingSeconds,
                    remainingAttempts = failure?.remainingAttempts,
                    atMs = clock()
                )
            )
            _state.value = previous.copy(
                stage = ColorPairingStage.SELECTING,
                selectedColors = emptyList(),
                message = message,
                error = message,
                errorCode = code,
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts
            )
            return
        }
        if (code in PairFailureCodes.TERMINAL) {
            val message = "$prefix: ${error.message}；灯板已恢复默认灯色"
            coordinator.clearSession(session?.sessionId)
            coordinator.publishResult(
                PairingOperationResult(
                    ok = false,
                    source = PairingOwner.UI,
                    message = message,
                    method = session?.method,
                    sessionId = session?.sessionId,
                    code = code,
                    remainingSeconds = failure?.remainingSeconds,
                    remainingAttempts = failure?.remainingAttempts,
                    atMs = clock()
                )
            )
            _state.value = previous.copy(
                stage = ColorPairingStage.ERROR,
                session = null,
                selectedColors = emptyList(),
                deadlineMs = null,
                flashStartedAtMs = null,
                outcome = null,
                message = message,
                error = message,
                errorCode = code.takeIf { it.isNotBlank() },
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts,
                blockedUntilMs = blockedUntil(failure)
            )
            return
        }
        val message = "$prefix: ${error.message}"
        coordinator.publishResult(
            PairingOperationResult(
                ok = false,
                source = PairingOwner.UI,
                message = message,
                method = session?.method,
                sessionId = session?.sessionId,
                code = code.takeIf { it.isNotBlank() },
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts,
                atMs = clock()
            )
        )
        _state.value = previous.copy(
            stage = ColorPairingStage.SELECTING,
            session = session,
            message = message,
            error = message,
            errorCode = code.takeIf { it.isNotBlank() },
            remainingSeconds = failure?.remainingSeconds,
            remainingAttempts = failure?.remainingAttempts
        )
    }

    private fun blockedUntil(failure: PairingFailure?): Long? {
        if (failure == null) return null
        val untilMs = failure.blockedUntil?.let { (it * 1000.0).toLong() }
        if (untilMs != null && untilMs > 0) return untilMs
        val remaining = failure.remainingSeconds ?: return null
        return clock() + remaining * 1000L
    }

    private fun publishFailure(
        message: String,
        error: Throwable? = null,
        prefix: String = ""
    ) {
        val failure = error as? PairingFailure
        coordinator.publishResult(
            PairingOperationResult(
                ok = false,
                source = PairingOwner.UI,
                message = if (prefix.isBlank()) message else "$prefix: ${error?.message}",
                method = "color",
                code = failure?.code,
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts,
                atMs = clock()
            )
        )
    }
}
