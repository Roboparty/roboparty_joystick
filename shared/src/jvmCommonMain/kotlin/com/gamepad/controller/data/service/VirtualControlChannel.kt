// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.StopReceipt
import com.gamepad.controller.domain.service.StopReceiptStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Field
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus
import roboparty.v1.Status.RouteState
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * App 内的虚拟机器人控制通道。
 *
 * 仅模拟正常主链路所需的连接/身份/能力/租约/控制帧/停止回执与控制台本体状态，
 * 不做真实的 TLS、技能动作、OTA 或完整遥测；所有状态与真实 Wss 通道完全隔离。
 */
class VirtualControlChannel(
    private val virtualRobots: VirtualRobotManager
) : ControlChannel {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val epoch = AtomicLong(0)

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    override val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()
    private val _identity = MutableStateFlow<DeviceIdentity?>(null)
    override val identity: StateFlow<DeviceIdentity?> = _identity.asStateFlow()
    private val _negotiatedProtocolVersion = MutableStateFlow<Int?>(null)
    override val negotiatedProtocolVersion: StateFlow<Int?> = _negotiatedProtocolVersion.asStateFlow()
    private val _token = MutableStateFlow<String?>(null)
    override val token: StateFlow<String?> = _token.asStateFlow()
    private val _isTokenValid = MutableStateFlow(false)
    override val isTokenValid: StateFlow<Boolean> = _isTokenValid.asStateFlow()
    private val _pendingPairing = MutableStateFlow<DeviceIdentity?>(null)
    override val pendingPairing: StateFlow<DeviceIdentity?> = _pendingPairing.asStateFlow()
    private val _leaseState = MutableStateFlow(LeaseState.IDLE)
    override val leaseState: StateFlow<LeaseState> = _leaseState.asStateFlow()
    private val _status = MutableStateFlow<RobotStatus?>(null)
    override val status: StateFlow<RobotStatus?> = _status.asStateFlow()
    private val _notices = MutableStateFlow<List<Notice>>(emptyList())
    override val notices: StateFlow<List<Notice>> = _notices.asStateFlow()
    private val _features = MutableStateFlow<Set<String>>(emptySet())
    override val features: StateFlow<Set<String>> = _features.asStateFlow()
    private val _skillCatalog = MutableStateFlow<SkillCatalog?>(null)
    override val skillCatalog: StateFlow<SkillCatalog?> = _skillCatalog.asStateFlow()
    private val _skillState = MutableStateFlow<SkillState?>(null)
    override val skillState: StateFlow<SkillState?> = _skillState.asStateFlow()
    private val _skillEvents = MutableSharedFlow<SkillEvent>(extraBufferCapacity = 8)
    override val skillEvents: SharedFlow<SkillEvent> = _skillEvents.asSharedFlow()
    private val _stopReceipts = MutableSharedFlow<StopReceipt>(extraBufferCapacity = 16)
    override val stopReceipts: SharedFlow<StopReceipt> = _stopReceipts.asSharedFlow()
    private val _takeoverRequest = MutableStateFlow<TakeoverRequest?>(null)
    override val takeoverRequest: StateFlow<TakeoverRequest?> = _takeoverRequest.asStateFlow()
    private val _takeoverOutcome = MutableStateFlow<TakeoverOutcome?>(null)
    override val takeoverOutcome: StateFlow<TakeoverOutcome?> = _takeoverOutcome.asStateFlow()

    @Volatile private var hasControlLease = false
    override val hasLease: Boolean get() = hasControlLease

    @Volatile private var robotId: String = ""
    @Volatile private var controlReleased = false
    @Volatile private var stopLatched = false
    @Volatile private var bodyState: String = "disabled"
    @Volatile private var activePolicy: String = ""
    @Volatile private var previousBtnA = false
    @Volatile private var previousBtnB = false
    @Volatile private var previousBtnX = false
    @Volatile private var lastStopRequestId: String = ""
    private val statusSeq = AtomicLong(0)
    private val startedAtMs = System.currentTimeMillis()

    override fun checkTokenValidity(): Boolean {
        val valid = _isConnected.value && !_token.value.isNullOrBlank()
        _isTokenValid.value = valid
        return valid
    }

    override suspend fun connect(host: String, port: Int) {
        val id = VirtualTargets.idFromHost(host)
            ?: throw IllegalStateException("不是虚拟机器人地址: $host")
        virtualRobots.get(id)
            ?: throw IllegalStateException("未知的虚拟机器人: $id")
        val sessionEpoch = epoch.incrementAndGet()
        cleanup()
        robotId = id
        _connectionStatus.value = ConnectionStatus.CONNECTING
        val identity = virtualRobots.identity(host)
            ?: throw IllegalStateException("未知的虚拟机器人: $id")
        _identity.value = identity
        _negotiatedProtocolVersion.value = VirtualRobotManager.PROTOCOL_VERSION
        _features.value = VirtualTargets.FEATURES.toSet()
        _token.value = "virtual-token-$id-$sessionEpoch"
        _isTokenValid.value = true
        _leaseState.value = LeaseState.IDLE
        hasControlLease = false
        controlReleased = false
        stopLatched = false
        _notices.value = emptyList()
        _skillCatalog.value = null
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        previousBtnA = false
        previousBtnB = false
        previousBtnX = false
        lastStopRequestId = ""
        updateBodyState("inference", "default")
        _connectionStatus.value = ConnectionStatus.CONNECTED
        _isConnected.value = true
        virtualRobots.updateDebug(id) {
            it.copy(
                connected = true,
                lease = LeaseState.IDLE.name,
                bodyState = "inference",
                lastInput = "-",
                frameCount = 0L,
                lastStopReceipt = "-"
            )
        }
    }

    override suspend fun probe(host: String, port: Int): Boolean =
        VirtualTargets.idFromHost(host)?.let { virtualRobots.get(it) != null } == true

    override fun disconnect() {
        epoch.incrementAndGet()
        cleanup()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
        val id = robotId
        if (id.isNotBlank()) {
            val connected = _isConnected.value
            if (!connected) {
                virtualRobots.updateDebug(id) {
                    it.copy(connected = false, lease = LeaseState.IDLE.name)
                }
            }
        }
    }

    private fun cleanup() {
        hasControlLease = false
        controlReleased = false
        stopLatched = false
        _leaseState.value = LeaseState.IDLE
        _status.value = null
        _identity.value = null
        _negotiatedProtocolVersion.value = null
        _features.value = emptySet()
        _skillState.value = null
        _pendingPairing.value = null
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        _token.value = null
        _isTokenValid.value = false
        _isConnected.value = false
    }

    override fun sendControl(packet: ControlPacket) {
        if (!_isConnected.value || robotId.isBlank()) return
        if (controlReleased) return
        if (!hasControlLease) acquireLease()
        val id = robotId
        handleButtonEdges(packet)
        val summary = inputSummary(packet)
        virtualRobots.updateDebug(id) {
            it.copy(
                lastInput = summary,
                frameCount = it.frameCount + 1
            )
        }
    }

    private fun inputSummary(packet: ControlPacket): String {
        val keys = buildList {
            if (packet.btnA) add("A")
            if (packet.btnB) add("B")
            if (packet.btnX) add("X")
            if (packet.btnY) add("Y")
            if (packet.btnLb) add("LB")
            if (packet.btnRb) add("RB")
            if (packet.dpadUp) add("UP")
            if (packet.dpadDown) add("DOWN")
            if (packet.dpadLeft) add("LEFT")
            if (packet.dpadRight) add("RIGHT")
        }
        return String.format(
            Locale.ROOT,
            "lx=%.2f ly=%.2f lt=%.2f rt=%.2f keys=%s",
            packet.leftStickX,
            packet.leftStickY,
            packet.lt,
            packet.rt,
            keys.joinToString("+").ifBlank { "-" }
        )
    }

    /**
     * 最小本体状态响应：只为让控制工作台与结束控制的现有按钮脉冲闭环；
     * 与真实机器人四态协议保持相同按钮语义（X=使能/失能，A=复位，B=推理切换）。
     */
    private fun handleButtonEdges(packet: ControlPacket) {
        val aUp = packet.btnA && !previousBtnA
        val bUp = packet.btnB && !previousBtnB
        val xUp = packet.btnX && !previousBtnX
        previousBtnA = packet.btnA
        previousBtnB = packet.btnB
        previousBtnX = packet.btnX
        if (_status.value == null) return
        when {
            xUp -> {
                if (bodyState == "disabled") updateBodyState("enabled", "")
                else updateBodyState("disabled", "")
            }
            aUp -> {
                if (bodyState == "enabled") updateBodyState("reset", "")
            }
            bUp -> {
                when (bodyState) {
                    "reset" -> updateBodyState("inference", "default")
                    "inference" -> updateBodyState("reset", "")
                }
            }
        }
    }

    private fun updateBodyState(state: String, policy: String) {
        bodyState = state
        activePolicy = policy
        val now = System.currentTimeMillis()
        _skillState.value = SkillState.newBuilder()
            .setTimestampMs(now)
            .setState(state)
            .setActivePolicy(policy)
            .addAllAvailablePolicies(listOf("default", "amp", "soft"))
            .setStale(false)
            .setMissing(false)
            .build()
        publishStatus(now)
        val id = robotId
        if (id.isNotBlank()) {
            virtualRobots.updateDebug(id) { it.copy(bodyState = state) }
        }
    }

    private fun publishStatus(nowMs: Long = System.currentTimeMillis()) {
        val inferenceState = if (bodyState == "inference") {
            InferenceStatus.State.STATE_RUNNING
        } else {
            InferenceStatus.State.STATE_STOPPED
        }
        val status = RobotStatus.newBuilder()
            .setSeq(statusSeq.incrementAndGet())
            .setUpdatedAtMs(nowMs)
            .setRoute(RouteState.ROUTE_STATE_APP)
            .setInference(
                InferenceStatus.newBuilder()
                    .setState(inferenceState)
                    .setPolicy(activePolicy)
                    .setPid(1)
                    .setStartedAtMs(startedAtMs)
                    .build()
            )
            .addFields(Field.newBuilder().setKey("inference_ready").setValue("true").build())
            .addFields(
                Field.newBuilder()
                    .setKey("control_stop_latched")
                    .setValue(if (stopLatched) "1" else "0")
                    .build()
            )
            .build()
        _status.value = status
    }

    private fun acquireLease() {
        if (!_isConnected.value || controlReleased) return
        if (hasControlLease) return
        hasControlLease = true
        _leaseState.value = LeaseState.HELD
        val id = robotId
        if (id.isNotBlank()) {
            virtualRobots.updateDebug(id) { it.copy(lease = LeaseState.HELD.name) }
        }
    }

    override fun requestStop(requestId: String): Boolean {
        if (!_isConnected.value) return false
        lastStopRequestId = requestId
        stopLatched = true
        hasControlLease = false
        _leaseState.value = LeaseState.IDLE
        publishStatus()
        val id = robotId
        val sessionEpoch = epoch.get()
        if (id.isNotBlank()) {
            virtualRobots.updateDebug(id) {
                it.copy(lease = LeaseState.IDLE.name, lastStopReceipt = "sent:$requestId")
            }
        }
        scope.launch {
            delay(40)
            if (epoch.get() != sessionEpoch) return@launch
            _stopReceipts.emit(
                StopReceipt(
                    requestId = requestId,
                    stage = StopReceiptStage.RECEIVED,
                    status = "received",
                    receivedAtMs = System.currentTimeMillis()
                )
            )
            delay(100)
            if (epoch.get() != sessionEpoch) return@launch
            _stopReceipts.emit(
                StopReceipt(
                    requestId = requestId,
                    stage = StopReceiptStage.STOPPED,
                    status = "stopped",
                    confirmed = true,
                    softwareStopped = true,
                    motorState = "stopped",
                    estopState = "latched",
                    receivedAtMs = System.currentTimeMillis(),
                    confirmedAtMs = System.currentTimeMillis()
                )
            )
            if (id.isNotBlank()) {
                virtualRobots.updateDebug(id) {
                    it.copy(lastStopReceipt = "stopped:$requestId")
                }
            }
        }
        return true
    }

    override fun requestStateResync(requestId: String): Boolean {
        if (!_isConnected.value) return false
        val current = _skillState.value
        _skillState.value = (current ?: SkillState.newBuilder().setState(bodyState).setActivePolicy(activePolicy).build())
            .toBuilder()
            .setTimestampMs(System.currentTimeMillis())
            .setStale(false)
            .setMissing(false)
            .build()
        publishStatus()
        return true
    }

    override suspend fun sendEstop(): Boolean {
        if (!_isConnected.value) return false
        val requestId = "virtual-estop-${System.currentTimeMillis()}"
        if (!requestStop(requestId)) return false
        delay(180)
        return true
    }

    override suspend fun clearEstop(): Boolean {
        if (!_isConnected.value) return false
        stopLatched = false
        publishStatus()
        _stopReceipts.tryEmit(
            StopReceipt(
                requestId = lastStopRequestId,
                stage = StopReceiptStage.CLEARED,
                status = "cleared",
                confirmed = true,
                motorState = bodyState,
                estopState = "clear",
                reason = "virtual_clear",
                receivedAtMs = System.currentTimeMillis(),
                confirmedAtMs = System.currentTimeMillis()
            )
        )
        controlReleased = false
        acquireLease()
        return true
    }

    override fun sendPolicyStart(name: String) {
        if (!_isConnected.value) return
        updateBodyState("inference", name.takeIf { it.isNotBlank() } ?: "default")
    }

    override suspend fun executeSkill(skillId: String): SkillCommandResult? = null

    override suspend fun abortSkill(): SkillCommandResult? = null

    override fun confirmPairing(): Boolean {
        _pendingPairing.value = null
        return false
    }

    override fun rejectPairing() {
        _pendingPairing.value = null
    }

    override fun respondTakeover(requestId: String, accept: Boolean): Boolean = false

    override fun releaseControl() {
        if (!_isConnected.value) return
        controlReleased = true
        hasControlLease = false
        _leaseState.value = LeaseState.IDLE
        val id = robotId
        if (id.isNotBlank()) {
            virtualRobots.updateDebug(id) { it.copy(lease = LeaseState.IDLE.name) }
        }
    }

    override fun requestControl() {
        if (!_isConnected.value) return
        controlReleased = false
        acquireLease()
    }

    override fun destroy() {
        disconnect()
        scope.cancel()
    }
}
