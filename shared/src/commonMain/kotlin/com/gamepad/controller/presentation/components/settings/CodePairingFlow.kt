// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings

import com.gamepad.controller.data.auth.PairFailureCodes
import com.gamepad.controller.platform.currentEpochMillis
import com.gamepad.controller.data.auth.PairingBackend
import com.gamepad.controller.data.auth.PairingCode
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

enum class CodePairingStage {
    IDLE,
    STARTING,
    ENTERING,
    SUBMITTING,
    CANCELING,
    SUCCESS,
    ERROR,
    CLOSED
}

data class CodePairingState(
    val stage: CodePairingStage = CodePairingStage.IDLE,
    val session: PairingUseCase.Session? = null,
    val code: String = "",
    val message: String = "",
    val error: String? = null,
    val errorCode: String? = null,
    val remainingSeconds: Long? = null,
    val remainingAttempts: Int? = null,
    val blockedUntilMs: Long? = null,
    val outcome: PairingUseCase.Outcome? = null,
    val deadlineMs: Long? = null
) {
    val busy: Boolean
        get() = stage in setOf(
            CodePairingStage.STARTING,
            CodePairingStage.SUBMITTING,
            CodePairingStage.CANCELING
        )

    val canClose: Boolean get() = !busy && stage != CodePairingStage.CLOSED

    val canStart: Boolean
        get() = stage == CodePairingStage.IDLE || stage == CodePairingStage.ERROR

    val canEdit: Boolean
        get() = stage == CodePairingStage.ENTERING && !busy

    val canSubmit: Boolean
        get() = stage == CodePairingStage.ENTERING && !busy && session != null &&
            PairingCode.normalize(code) != null
}

data class CodePairingCloseResult(
    val closed: Boolean,
    val message: String = "",
    val refresh: Boolean = false
)

/**
 * 6 位配对码流程的纯 Kotlin 状态层（无灯板/备用入口）。
 *
 * 复用 [PairingUseCase] 的 6 位码会话接口与进程级 [PairingSessionCoordinator]，
 * 处理输入过滤、失败剩余次数、6 次封禁 2 小时提示、超时与取消清理。
 */
class CodePairingFlow(
    private val backend: PairingBackend,
    private val coordinator: PairingSessionCoordinator,
    private val clock: () -> Long = { currentEpochMillis() }
) {
    private val _state = MutableStateFlow(CodePairingState())
    val state: StateFlow<CodePairingState> = _state.asStateFlow()

    fun nowMs(): Long = clock()

    suspend fun startPairing() {
        val current = _state.value
        if (!current.canStart || current.busy) return
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-code-start")) {
            val message = "已有配对任务正在进行，请稍后再试"
            _state.value = current.copy(
                stage = CodePairingStage.ERROR,
                session = null,
                code = "",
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
            stage = CodePairingStage.STARTING,
            session = null,
            code = "",
            outcome = null,
            deadlineMs = null,
            message = "正在发起配对...",
            error = null,
            errorCode = null,
            remainingSeconds = null,
            remainingAttempts = null,
            blockedUntilMs = null
        )
        try {
            val session = backend.startCodePairing()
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
                stage = CodePairingStage.ENTERING,
                session = session,
                code = "",
                deadlineMs = deadline,
                message = "请输入机器人显示的 6 位配对码",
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
            val failure = e as? PairingFailure
            val message = "发起配对失败: ${e.message}"
            coordinator.clearSession()
            publishFailure(message, e, prefix = "发起配对失败")
            _state.value = _state.value.copy(
                stage = CodePairingStage.ERROR,
                session = null,
                code = "",
                outcome = null,
                deadlineMs = null,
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

    /** 仅保留最多 6 位数字；界面输入和广播/粘贴都走这里。 */
    fun updateCode(raw: String) {
        val current = _state.value
        if (!current.canEdit) return
        val filtered = raw.filter { it in '0'..'9' }.take(6)
        if (filtered == current.code) return
        _state.value = current.copy(code = filtered, error = null, errorCode = null)
    }

    suspend fun submit() {
        val current = _state.value
        val session = current.session ?: return
        if (!current.canSubmit) return
        val code = PairingCode.normalize(current.code) ?: return
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-code-submit", allowActiveSession = true)) {
            _state.value = current.copy(error = "已有配对任务正在进行，请稍后再试", errorCode = null)
            return
        }
        _state.value = current.copy(
            stage = CodePairingStage.SUBMITTING,
            message = "正在验证配对码...",
            error = null,
            errorCode = null
        )
        try {
            val outcome = backend.submitCode(session.sessionId, code)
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
                stage = CodePairingStage.SUCCESS,
                session = null,
                code = "",
                deadlineMs = null,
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

    suspend fun checkTimeout(nowMs: Long = clock()): Boolean {
        val current = _state.value
        val session = current.session ?: return false
        val deadline = current.deadlineMs ?: return false
        if (current.stage != CodePairingStage.ENTERING || current.busy || nowMs < deadline) {
            return false
        }
        if (!coordinator.tryBegin(PairingOwner.UI, "pair-code-timeout", allowActiveSession = true)) {
            return false
        }
        _state.value = current.copy(
            stage = CodePairingStage.CANCELING,
            message = "配对超时，正在清理配对会话...",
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
            append("配对超时，配对会话已结束，请重新发起配对")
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
            stage = CodePairingStage.ERROR,
            session = null,
            code = "",
            deadlineMs = null,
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

    suspend fun dismiss(): CodePairingCloseResult {
        val current = _state.value
        if (current.stage == CodePairingStage.CLOSED) {
            return CodePairingCloseResult(closed = true)
        }
        if (current.busy) {
            return CodePairingCloseResult(closed = false)
        }
        if (current.stage == CodePairingStage.SUCCESS) {
            _state.value = current.copy(stage = CodePairingStage.CLOSED)
            return CodePairingCloseResult(
                closed = true,
                message = current.message,
                refresh = true
            )
        }
        val session = current.session
        if (current.stage == CodePairingStage.ENTERING && session != null) {
            if (!coordinator.tryBegin(PairingOwner.UI, "pair-code-cancel", allowActiveSession = true)) {
                val message = "已有配对任务正在进行，请稍后再试"
                _state.value = current.copy(error = message, errorCode = null)
                return CodePairingCloseResult(closed = false, message = message)
            }
            _state.value = current.copy(
                stage = CodePairingStage.CANCELING,
                message = "正在取消配对...",
                error = null
            )
            var message = "已取消配对，配对会话已结束"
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
                stage = CodePairingStage.CLOSED,
                session = null,
                code = "",
                deadlineMs = null,
                message = message,
                error = null,
                errorCode = null,
                remainingSeconds = null,
                remainingAttempts = null,
                blockedUntilMs = null
            )
            return CodePairingCloseResult(closed = true, message = message, refresh = false)
        }
        val message = current.message
        _state.value = current.copy(
            stage = CodePairingStage.CLOSED,
            session = null,
            code = "",
            deadlineMs = null,
            error = null,
            errorCode = null
        )
        return CodePairingCloseResult(closed = true, message = message, refresh = false)
    }

    fun reset() {
        if (_state.value.busy) return
        _state.value = CodePairingState()
    }

    private fun handleSessionFailure(
        previous: CodePairingState,
        error: Exception,
        prefix: String
    ) {
        val session = previous.session
        val failure = error as? PairingFailure
        val code = failure?.code.orEmpty()
        val message = "$prefix: ${error.message}"
        if (code == "PAIR_CODE_INVALID") {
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
                stage = CodePairingStage.ENTERING,
                code = "",
                message = message,
                error = message,
                errorCode = code,
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts
            )
            return
        }
        if (code in PairFailureCodes.TERMINAL) {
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
                stage = CodePairingStage.ERROR,
                session = null,
                code = "",
                deadlineMs = null,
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
            stage = CodePairingStage.ENTERING,
            session = session,
            message = message,
            error = message,
            errorCode = code.takeIf { it.isNotBlank() },
            remainingSeconds = failure?.remainingSeconds,
            remainingAttempts = failure?.remainingAttempts
        )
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
                method = "code",
                code = failure?.code,
                remainingSeconds = failure?.remainingSeconds,
                remainingAttempts = failure?.remainingAttempts,
                atMs = clock()
            )
        )
    }

    private fun blockedUntil(failure: PairingFailure?): Long? {
        if (failure == null) return null
        val untilMs = failure.blockedUntil?.let { (it * 1000.0).toLong() }
        if (untilMs != null && untilMs > 0) return untilMs
        val remaining = failure.remainingSeconds ?: return null
        return clock() + remaining * 1000L
    }
}
