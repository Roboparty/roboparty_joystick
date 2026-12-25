// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import com.gamepad.controller.platform.currentEpochMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 发起配对或配对辅助操作的一方：界面弹窗或广播命令。 */
enum class PairingOwner { UI, COMMAND }

/** 进程内共享的活动配对会话。 */
data class PairingSessionInfo(
    val sessionId: String,
    val method: String,
    val owner: PairingOwner,
    val ttl: Int,
    val expiresAt: Long,
    val timing: PairTiming,
    val startedAtMs: Long
)

/** 当前正在执行的配对/设备管理任务。 */
data class PairingBusyInfo(
    val owner: PairingOwner,
    val operation: String,
    val startedAtMs: Long
)

/** 最近一次配对任务结果；供界面与广播 `pair status` 共享。 */
data class PairingOperationResult(
    val ok: Boolean,
    val source: PairingOwner,
    val message: String,
    val method: String? = null,
    val sessionId: String? = null,
    val serial: String? = null,
    val softwareSn: String? = null,
    val replaced: Int? = null,
    val appKeyId: String? = null,
    val tlsPin: String? = null,
    val host: String? = null,
    val port: Int? = null,
    val canceled: Boolean = false,
    val code: String? = null,
    val remainingSeconds: Long? = null,
    val remainingAttempts: Int? = null,
    val atMs: Long = 0L
)

data class PairingCoordinatorState(
    val activeSession: PairingSessionInfo? = null,
    val busy: PairingBusyInfo? = null,
    val lastResult: PairingOperationResult? = null
) {
    val isBusy: Boolean get() = busy != null
}

/** 灯色/6 位码配对流程用到的机器人操作，便于纯 Kotlin 流程层注入 fake。 */
interface PairingBackend {
    suspend fun startColorPairing(): PairingUseCase.Session
    suspend fun submitColors(sessionId: String, colors: List<String>): PairingUseCase.Outcome
    suspend fun replayColor(sessionId: String): PairTiming
    suspend fun startCodePairing(): PairingUseCase.Session
    suspend fun submitCode(sessionId: String, code: String): PairingUseCase.Outcome
    suspend fun cancelPairing(sessionId: String)
}

class UseCasePairingBackend(private val useCase: PairingUseCase) : PairingBackend {
    override suspend fun startColorPairing(): PairingUseCase.Session =
        useCase.startColorPairing()

    override suspend fun submitColors(sessionId: String, colors: List<String>): PairingUseCase.Outcome =
        useCase.submitColors(sessionId, colors)

    override suspend fun replayColor(sessionId: String): PairTiming =
        useCase.replayColor(sessionId)

    override suspend fun startCodePairing(): PairingUseCase.Session =
        useCase.startCodePairing()

    override suspend fun submitCode(sessionId: String, code: String): PairingUseCase.Outcome =
        useCase.submitCode(sessionId, code)

    override suspend fun cancelPairing(sessionId: String) {
        useCase.cancelPairing(sessionId)
    }
}

/**
 * 进程级配对会话协调层。
 *
 * 界面弹窗与广播命令共用同一份活动会话、忙碌标记和最近结果：同一时间只允许
 * 一个配对/设备管理任务，一边运行时另一边返回忙。广播命令后续通过
 * [tryBegin]/[finish] 与 [bindSession]/[clearSession]/[publishResult] 接入。
 */
class PairingSessionCoordinator(
    private val clock: () -> Long = { currentEpochMillis() }
) {
    private val lock = Any()
    private val _state = MutableStateFlow(PairingCoordinatorState())
    val state: StateFlow<PairingCoordinatorState> = _state.asStateFlow()

    private fun PairingSessionInfo.isExpired(nowMs: Long): Boolean =
        nowMs >= startedAtMs + ttl.coerceAtLeast(1) * 1000L

    /** 读取前先丢弃已过期的活动会话，避免过期 TTL 永久阻塞后续任务。 */
    private fun currentLocked(): PairingCoordinatorState {
        val current = _state.value
        val session = current.activeSession
        if (session == null || !session.isExpired(clock())) return current
        val updated = current.copy(activeSession = null)
        _state.value = updated
        return updated
    }

    fun snapshot(): PairingCoordinatorState = synchronized(lock) { currentLocked() }

    fun isBusy(): Boolean = snapshot().isBusy

    fun activeSession(): PairingSessionInfo? = snapshot().activeSession

    fun lastResult(): PairingOperationResult? = snapshot().lastResult

    /**
     * 尝试占用互斥忙碌位。
     *
     * `allowActiveSession = true` 用于提交/重播/取消等已有活动会话的辅助操作，
     * 以及只受忙碌任务阻塞的设备管理命令；新发起配对默认要求当前没有活动会话。
     */
    fun tryBegin(
        owner: PairingOwner,
        operation: String,
        allowActiveSession: Boolean = false
    ): Boolean = synchronized(lock) {
        val current = currentLocked()
        if (current.busy != null) return false
        if (!allowActiveSession && current.activeSession != null) return false
        _state.value = current.copy(busy = PairingBusyInfo(owner, operation, clock()))
        true
    }

    fun bindSession(session: PairingSessionInfo) = synchronized(lock) {
        val current = currentLocked()
        _state.value = current.copy(activeSession = session)
    }

    fun clearSession(sessionId: String? = null) = synchronized(lock) {
        val current = currentLocked()
        if (sessionId == null || current.activeSession?.sessionId == sessionId) {
            _state.value = current.copy(activeSession = null)
        }
    }

    fun publishResult(result: PairingOperationResult) = synchronized(lock) {
        val current = currentLocked()
        _state.value = current.copy(lastResult = result)
    }

    fun clearResult() = synchronized(lock) {
        val current = currentLocked()
        _state.value = current.copy(lastResult = null)
    }

    fun finish() = synchronized(lock) {
        val current = currentLocked()
        _state.value = current.copy(busy = null)
    }
}
