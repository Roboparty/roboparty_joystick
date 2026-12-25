// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotSimConfig
import com.gamepad.controller.data.virtual.VirtualRobotSimMath
import com.gamepad.controller.data.virtual.VirtualRobotSimSnapshot
import com.gamepad.controller.data.virtual.VirtualRobotTelemetry
import com.gamepad.controller.data.virtual.VirtualStateFault
import com.gamepad.controller.data.virtual.VirtualStopMode
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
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
import roboparty.v1.Skill.SkillEntry
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Field
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus
import roboparty.v1.Status.RouteState
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * App 内的虚拟机器人控制通道。
 *
 * 默认保持正常主链路（连接/身份/能力/租约/控制帧/停止回执/本体状态切换）；
 * 遥测、技能、断连、租约、状态异常、停止失败、保护与推理等特殊状态只能由共享
 * `virtual ...` 显式调试命令注入，不随机伪造、不区分 Android/桌面实现。
 */
class VirtualControlChannel(
    private val virtualRobots: VirtualRobotManager
) : ControlChannel {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val epoch = AtomicLong(0)
    private val skillSeq = AtomicLong(0)
    private val simConfigs = ConcurrentHashMap<String, VirtualRobotSimConfig>()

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

    /** 当前连接注入的虚拟遥测（未注入或未连接时为 null）。 */
    private val _telemetry = MutableStateFlow<VirtualRobotTelemetry?>(null)
    val telemetry: StateFlow<VirtualRobotTelemetry?> = _telemetry.asStateFlow()

    @Volatile private var hasControlLease = false
    override val hasLease: Boolean get() = hasControlLease

    @Volatile private var robotId: String = ""
    @Volatile private var currentHost: String = ""
    @Volatile private var linkDropped = false
    @Volatile private var injectedLease: LeaseState? = null
    @Volatile private var controlReleased = false
    @Volatile private var stopLatched = false
    @Volatile private var bodyState: String = "disabled"
    @Volatile private var activePolicy: String = ""
    @Volatile private var resetting = false
    @Volatile private var selectedSkill: String = ""
    @Volatile private var activeSkill: String = ""
    @Volatile private var playbackProgress: Float = 0f
    @Volatile private var canReturn: Boolean = true
    @Volatile private var stateFault: VirtualStateFault = VirtualStateFault.NONE
    @Volatile private var protectState: String = ""
    @Volatile private var stopMode: VirtualStopMode = VirtualStopMode.NORMAL
    @Volatile private var previousBtnA = false
    @Volatile private var previousBtnB = false
    @Volatile private var previousBtnX = false
    @Volatile private var lastStopRequestId: String = ""
    private val statusSeq = AtomicLong(0)
    @Volatile private var lastSkillTimestampMs = 0L
    @Volatile private var startedAtMs = System.currentTimeMillis()

    init {
        virtualRobots.addRemovalListener { ids ->
            ids.forEach { simConfigs.remove(it) }
        }
    }

    /** 当前通道连接的虚拟机器人 id；未连接时为 null。 */
    val activeRobotId: String?
        get() = robotId.takeIf { it.isNotBlank() && _isConnected.value && !linkDropped }

    // ==================== 连接/断开 ====================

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
        connectInternal(id, host)
    }

    private fun connectInternal(id: String, host: String) {
        val sessionEpoch = epoch.incrementAndGet()
        cleanup()
        robotId = id
        currentHost = host
        linkDropped = false
        val config = configFor(id)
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
        injectedLease = null
        controlReleased = false
        stopLatched = false
        linkDropped = false
        _notices.value = emptyList()
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        previousBtnA = false
        previousBtnB = false
        previousBtnX = false
        lastStopRequestId = ""
        stateFault = config.stateFault
        protectState = config.protectState
        stopMode = config.stopMode
        _telemetry.value = config.telemetry.takeIf { it.hasAny }
        _skillCatalog.value = config.skillCatalogIds?.let(::buildCatalog)
        selectedSkill = ""
        activeSkill = ""
        playbackProgress = 0f
        canReturn = true
        resetting = false
        bodyState = if (config.protectState == "disabled") "disabled" else "inference"
        activePolicy = if (bodyState == "inference") "default" else ""
        startedAtMs = nextStartedAtMs()
        val now = System.currentTimeMillis()
        publishSkillState(now)
        publishStatus(now)
        // 先置连接标志再发布 CONNECTED，避免观察者在回调里调用 requestStateResync 时
        // 仍看到未连接而丢帧。
        _isConnected.value = true
        _connectionStatus.value = ConnectionStatus.CONNECTED
        virtualRobots.updateDebug(id) {
            it.copy(
                connected = true,
                lease = LeaseState.IDLE.name,
                bodyState = bodyState,
                lastInput = "-",
                frameCount = 0L,
                lastStopReceipt = "-"
            )
        }
        refreshDebug()
    }

    override suspend fun probe(host: String, port: Int): Boolean =
        VirtualTargets.idFromHost(host)?.let { virtualRobots.get(it) != null } == true

    override fun disconnect() {
        epoch.incrementAndGet()
        cleanup()
        linkDropped = false
        currentHost = ""
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
        val id = robotId
        if (id.isNotBlank()) {
            val connected = _isConnected.value
            if (!connected) {
                virtualRobots.updateDebug(id) {
                    it.copy(connected = false, lease = LeaseState.IDLE.name)
                }
                refreshDebug()
            }
        }
    }

    private fun cleanup() {
        hasControlLease = false
        injectedLease = null
        controlReleased = false
        stopLatched = false
        _leaseState.value = LeaseState.IDLE
        _status.value = null
        _identity.value = null
        _negotiatedProtocolVersion.value = null
        _features.value = emptySet()
        _skillCatalog.value = null
        _skillState.value = null
        _telemetry.value = null
        _pendingPairing.value = null
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        _token.value = null
        _isTokenValid.value = false
        _isConnected.value = false
        selectedSkill = ""
        activeSkill = ""
        playbackProgress = 0f
        canReturn = true
        resetting = false
        stateFault = VirtualStateFault.NONE
        protectState = ""
        stopMode = VirtualStopMode.NORMAL
    }

    // ==================== 控制帧/本体状态 ====================

    override fun sendControl(packet: ControlPacket) {
        if (!_isConnected.value || robotId.isBlank() || linkDropped) return
        if (controlReleased) return
        // 注入的租约故障保持到显式 requestControl/held/重置，不被 50Hz 控制帧自动抢回覆盖。
        if (injectedLease != null) return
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
     * 最小本体状态响应：与真实机器人四态协议保持相同按钮语义
     * （X=使能/失能，A=复位，B=推理切换）。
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
        resetting = false
        publishLiveState()
    }

    private fun publishLiveState() {
        val now = System.currentTimeMillis()
        publishSkillState(now)
        publishStatus(now)
        refreshDebug()
    }

    private fun publishSkillState(nowMs: Long) {
        val config = configFor(robotId)
        val effectiveState = if (stateFault == VirtualStateFault.UNKNOWN) "unknown" else bodyState
        val timestamp = synchronized(this) {
            val next = maxOf(nowMs, lastSkillTimestampMs + 1L)
            lastSkillTimestampMs = next
            next
        }
        _skillState.value = SkillState.newBuilder()
            .setTimestampMs(timestamp)
            .setState(effectiveState)
            .setResetting(resetting)
            .setSelectedSkill(selectedSkill)
            .setActiveSkill(activeSkill)
            .setPlaybackProgress(playbackProgress)
            .addAllExecutableSkills(config.skillCatalogIds.orEmpty())
            .setCanReturn(canReturn)
            .setStale(stateFault == VirtualStateFault.STALE)
            .setMissing(false)
            .setActivePolicy(activePolicy)
            .addAllAvailablePolicies(listOf("default", "amp", "soft"))
            .setProtectState(protectState)
            .build()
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
        if (!_isConnected.value || linkDropped || controlReleased) return
        if (hasControlLease) return
        if (injectedLease != null) return
        hasControlLease = true
        _leaseState.value = LeaseState.HELD
        refreshDebug()
    }

    // ==================== 停止/重同步/急停/推理 ====================

    override fun requestStop(requestId: String): Boolean {
        if (!_isConnected.value || linkDropped) return false
        if (stopMode == VirtualStopMode.UNREACHABLE) return false
        lastStopRequestId = requestId
        hasControlLease = false
        injectedLease = null
        _leaseState.value = LeaseState.IDLE
        if (stopMode == VirtualStopMode.NORMAL) {
            stopLatched = true
        } else {
            stopLatched = false
        }
        publishStatus()
        val id = robotId
        val sessionEpoch = epoch.get()
        if (id.isNotBlank()) {
            virtualRobots.updateDebug(id) {
                it.copy(lease = LeaseState.IDLE.name, lastStopReceipt = "sent:$requestId")
            }
            refreshDebug()
        }
        if (stopMode == VirtualStopMode.FAIL) {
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
                delay(60)
                if (epoch.get() != sessionEpoch) return@launch
                _stopReceipts.emit(
                    StopReceipt(
                        requestId = requestId,
                        stage = StopReceiptStage.FAILED,
                        status = "failed",
                        reason = "virtual_stop_failed",
                        receivedAtMs = System.currentTimeMillis(),
                        confirmedAtMs = System.currentTimeMillis()
                    )
                )
                if (id.isNotBlank()) {
                    virtualRobots.updateDebug(id) {
                        it.copy(lastStopReceipt = "failed:$requestId")
                    }
                    refreshDebug()
                }
            }
            return true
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
                refreshDebug()
            }
        }
        return true
    }

    override fun requestStateResync(requestId: String): Boolean {
        if (!_isConnected.value || linkDropped) return false
        // 保留显式注入的 stale/unknown 故障，只刷新时间戳；正常状态下即新鲜状态。
        val now = System.currentTimeMillis()
        publishSkillState(now)
        publishStatus(now)
        refreshDebug()
        return true
    }

    override suspend fun sendEstop(): Boolean {
        if (!_isConnected.value || stopMode != VirtualStopMode.NORMAL) return false
        val requestId = "virtual-estop-${System.currentTimeMillis()}"
        if (!requestStop(requestId)) return false
        delay(180)
        return true
    }

    override suspend fun clearEstop(): Boolean {
        if (!_isConnected.value || linkDropped) return false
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
        injectedLease = null
        acquireLease()
        refreshDebug()
        return true
    }

    override fun sendPolicyStart(name: String) {
        if (!_isConnected.value || linkDropped) return
        startedAtMs = nextStartedAtMs()
        updateBodyState("inference", name.trim().ifBlank { "default" })
    }

    private fun nextStartedAtMs(): Long =
        maxOf(System.currentTimeMillis(), startedAtMs + 1L)

    // ==================== 技能 ====================

    override suspend fun executeSkill(skillId: String): SkillCommandResult? =
        executeSkillInternal(skillId)

    override suspend fun abortSkill(): SkillCommandResult? = abortSkillInternal()

    private fun executeSkillInternal(skillId: String, initialProgress: Float? = null): SkillCommandResult? {
        if (!_isConnected.value || linkDropped) return null
        val id = robotId
        val requestId = "virtual-skill-${skillSeq.incrementAndGet()}"
        val config = configFor(id)
        val catalog = config.skillCatalogIds
        val reject: Pair<Int, String>? = when {
            catalog == null -> 21 to "技能目录为空"
            skillId.isBlank() -> 14 to "动作无效"
            skillId !in catalog -> 20 to "不是可用技能"
            stateFault != VirtualStateFault.NONE -> 22 to "状态过期或桥不可用"
            protectState.isNotBlank() -> 1 to "当前状态不允许"
            bodyState != "inference" -> 1 to "机器人未处于推理状态"
            activeSkill.isNotBlank() -> 23 to "已有动作执行中或保持末帧"
            else -> null
        }
        if (reject != null) {
            return SkillCommandResult.newBuilder()
                .setRequestId(requestId)
                .setSkillId(skillId)
                .setOperation("execute")
                .setAccepted(false)
                .setCode(reject.first)
                .setMessage(reject.second)
                .build()
        }
        selectedSkill = skillId
        activeSkill = skillId
        playbackProgress = (initialProgress ?: 0f).coerceIn(0f, 1f)
        canReturn = true
        publishLiveState()
        return SkillCommandResult.newBuilder()
            .setRequestId(requestId)
            .setSkillId(skillId)
            .setOperation("execute")
            .setAccepted(true)
            .setCode(0)
            .setMessage("virtual skill started")
            .build()
    }

    private fun abortSkillInternal(): SkillCommandResult? {
        if (!_isConnected.value || linkDropped) return null
        val requestId = "virtual-skill-${skillSeq.incrementAndGet()}"
        val reject: Pair<Int, String>? = when {
            stateFault != VirtualStateFault.NONE -> 22 to "状态过期或桥不可用"
            activeSkill.isBlank() -> 21 to "当前没有活动动作"
            !canReturn -> 1 to "当前状态不允许返回初始策略"
            else -> null
        }
        if (reject != null) {
            return SkillCommandResult.newBuilder()
                .setRequestId(requestId)
                .setOperation("abort")
                .setAccepted(false)
                .setCode(reject.first)
                .setMessage(reject.second)
                .build()
        }
        activeSkill = ""
        selectedSkill = ""
        playbackProgress = 0f
        canReturn = true
        publishLiveState()
        _skillEvents.tryEmit(
            SkillEvent.newBuilder()
                .setOperation("return_to_initial")
                .setOutcome("succeeded")
                .setFinalResult(true)
                .setCode(0)
                .setState(bodyState)
                .setTimestampMs(System.currentTimeMillis())
                .build()
        )
        return SkillCommandResult.newBuilder()
            .setRequestId(requestId)
            .setOperation("abort")
            .setAccepted(true)
            .setCode(0)
            .setMessage("virtual skill returned")
            .build()
    }

    // ==================== 接管/控制权 ====================

    override fun confirmPairing(): Boolean {
        _pendingPairing.value = null
        return false
    }

    override fun rejectPairing() {
        _pendingPairing.value = null
    }

    override fun respondTakeover(requestId: String, accept: Boolean): Boolean {
        if (!_isConnected.value || linkDropped) return false
        val current = _takeoverRequest.value ?: return false
        if (current.requestId != requestId) return false
        _takeoverRequest.value = null
        if (accept) {
            controlReleased = true
            injectedLease = null
            hasControlLease = false
            _leaseState.value = LeaseState.IDLE
            _takeoverOutcome.value = TakeoverOutcome(
                requestId = requestId,
                status = TakeoverStatus.ACCEPTED,
                message = "已确认让出控制权，下一个掌机可以接管"
            )
        }
        refreshDebug()
        return true
    }

    override fun releaseControl() {
        if (!_isConnected.value) return
        controlReleased = true
        injectedLease = null
        hasControlLease = false
        _leaseState.value = LeaseState.IDLE
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        refreshDebug()
    }

    override fun requestControl() {
        if (!_isConnected.value || linkDropped) return
        controlReleased = false
        injectedLease = null
        _takeoverOutcome.value = null
        acquireLease()
        refreshDebug()
    }

    // ==================== 可控模拟：配置/快照 ====================

    private fun configFor(robotId: String): VirtualRobotSimConfig =
        simConfigs[robotId] ?: VirtualRobotSimConfig()

    private fun updateConfig(
        robotId: String,
        transform: (VirtualRobotSimConfig) -> VirtualRobotSimConfig
    ): VirtualRobotSimConfig {
        val current = configFor(robotId)
        val next = transform(current)
        simConfigs[robotId] = next
        applyConfigToLive(robotId, next)
        syncDebugFor(robotId)
        return next
    }

    private fun isActiveRobot(robotId: String): Boolean =
        _isConnected.value && !linkDropped && robotId == this.robotId

    private fun applyConfigToLive(id: String, config: VirtualRobotSimConfig) {
        if (!isActiveRobot(id)) return
        val telemetryChanged = config.telemetry != _telemetry.value
        if (telemetryChanged) _telemetry.value = config.telemetry.takeIf { it.hasAny }
        val catalogChanged =
            config.skillCatalogIds.orEmpty() != _skillState.value?.executableSkillsList.orEmpty()
        if (catalogChanged) {
            _skillCatalog.value = config.skillCatalogIds?.let(::buildCatalog)
        }
        val faultChanged = config.stateFault != stateFault
        val protectChanged = config.protectState != protectState
        val stopChanged = config.stopMode != stopMode
        stateFault = config.stateFault
        protectState = config.protectState
        stopMode = config.stopMode
        if (protectChanged && protectState == "disabled") {
            bodyState = "disabled"
            activePolicy = ""
        }
        if (faultChanged || protectChanged || catalogChanged) {
            publishLiveState()
        } else if (stopChanged) {
            publishStatus()
            refreshDebug()
        }
    }

    fun simSnapshot(robotId: String): VirtualRobotSimSnapshot {
        val config = configFor(robotId)
        val debug = virtualRobots.debug(robotId)
        val active = isActiveRobot(robotId)
        if (active) {
            val ss = _skillState.value
            val st = _status.value
            return VirtualRobotSimSnapshot(
                robotId = robotId,
                connected = true,
                connectionStatus = _connectionStatus.value,
                bodyState = if (stateFault == VirtualStateFault.UNKNOWN) "unknown" else bodyState,
                activePolicy = activePolicy,
                stale = ss?.stale ?: false,
                missing = ss?.missing ?: false,
                protectState = protectState,
                inferenceState = st?.inference?.state?.name?.removePrefix("STATE_") ?: "UNKNOWN",
                telemetry = config.telemetry,
                skillCatalogIds = config.skillCatalogIds,
                activeSkill = activeSkill,
                selectedSkill = selectedSkill,
                playbackProgress = playbackProgress,
                canReturn = canReturn,
                leaseState = _leaseState.value,
                hasLease = hasControlLease,
                takeoverRequest = _takeoverRequest.value,
                takeoverOutcome = _takeoverOutcome.value,
                stopMode = stopMode,
                stateFault = stateFault,
                linkDropped = false
            )
        }
        val linked = linkDropped && robotId == this.robotId
        return VirtualRobotSimSnapshot(
            robotId = robotId,
            connected = false,
            connectionStatus = if (robotId == this.robotId) _connectionStatus.value else ConnectionStatus.DISCONNECTED,
            bodyState = if (config.protectState == "disabled") "disabled" else debug.bodyState,
            activePolicy = debug.policy,
            stale = config.stateFault == VirtualStateFault.STALE,
            missing = false,
            protectState = config.protectState,
            inferenceState = if (debug.bodyState == "inference" && config.stateFault != VirtualStateFault.UNKNOWN) {
                "RUNNING"
            } else {
                "STOPPED"
            },
            telemetry = config.telemetry,
            skillCatalogIds = config.skillCatalogIds,
            activeSkill = "",
            selectedSkill = "",
            playbackProgress = 0f,
            canReturn = true,
            leaseState = LeaseState.IDLE,
            hasLease = false,
            takeoverRequest = null,
            takeoverOutcome = null,
            stopMode = config.stopMode,
            stateFault = config.stateFault,
            linkDropped = linked
        )
    }

    fun simSetBattery(
        robotId: String,
        soc: Float,
        voltage: Float = VirtualRobotSimMath.DEFAULT_BATTERY_VOLTAGE,
        current: Float = VirtualRobotSimMath.DEFAULT_BATTERY_CURRENT,
        temp: Float = VirtualRobotSimMath.DEFAULT_TEMPERATURE
    ): VirtualRobotTelemetry = updateConfig(robotId) { config ->
        config.copy(
            telemetry = config.telemetry.copy(
                battery = VirtualRobotSimMath.battery(soc, voltage, current, temp)
            )
        )
    }.telemetry

    fun simSetImu(
        robotId: String,
        roll: Float = 0f,
        pitch: Float = 0f,
        yaw: Float = 0f,
        temp: Float = VirtualRobotSimMath.DEFAULT_IMU_TEMP
    ): VirtualRobotTelemetry = updateConfig(robotId) { config ->
        config.copy(
            telemetry = config.telemetry.copy(
                imu = VirtualRobotSimMath.imu(roll, pitch, yaw, temp)
            )
        )
    }.telemetry

    fun simSetMotors(
        robotId: String,
        count: Int,
        temp: Float = VirtualRobotSimMath.DEFAULT_TEMPERATURE,
        errorCode: Int = 0,
        mode: Int = 1
    ): VirtualRobotTelemetry = updateConfig(robotId) { config ->
        config.copy(
            telemetry = config.telemetry.copy(
                motors = VirtualRobotSimMath.motors(count, temp, errorCode, mode),
                motorCount = count
            )
        )
    }.telemetry

    fun simClearTelemetry(robotId: String): VirtualRobotTelemetry =
        updateConfig(robotId) { it.copy(telemetry = VirtualRobotTelemetry()) }.telemetry

    fun simSetSkillCatalog(robotId: String, ids: List<String>?): List<String>? =
        updateConfig(robotId) { it.copy(skillCatalogIds = ids) }.skillCatalogIds

    fun simResetSkill(robotId: String): Boolean {
        if (virtualRobots.get(robotId) == null) return false
        updateConfig(robotId) { it.copy(skillCatalogIds = null) }
        if (isActiveRobot(robotId)) {
            selectedSkill = ""
            activeSkill = ""
            playbackProgress = 0f
            canReturn = true
            _skillCatalog.value = null
            publishLiveState()
        }
        syncDebugFor(robotId)
        return true
    }

    fun simSetStateFault(robotId: String, fault: VirtualStateFault): VirtualStateFault =
        updateConfig(robotId) { it.copy(stateFault = fault) }.stateFault

    fun simSetProtection(robotId: String, protect: String): String {
        val normalized = when (protect.trim().lowercase(Locale.ROOT)) {
            "", "none", "normal" -> ""
            else -> protect.trim().lowercase(Locale.ROOT)
        }
        return updateConfig(robotId) { it.copy(protectState = normalized) }.protectState
    }

    fun simSetStopMode(robotId: String, mode: VirtualStopMode): VirtualStopMode =
        updateConfig(robotId) { it.copy(stopMode = mode) }.stopMode

    fun simSetBodyState(robotId: String, state: String, policy: String?): Boolean {
        if (!isActiveRobot(robotId)) return false
        val normalized = state.trim().lowercase(Locale.ROOT)
        val nextPolicy = if (normalized == "inference") {
            policy?.trim()?.takeIf { it.isNotEmpty() } ?: "default"
        } else {
            policy?.trim().orEmpty()
        }
        resetting = false
        updateBodyState(normalized, nextPolicy)
        return true
    }

    fun simInferenceStart(robotId: String, policy: String?): Boolean {
        if (!isActiveRobot(robotId)) return false
        val next = policy?.trim()?.takeIf { it.isNotEmpty() }
            ?: activePolicy.trim().ifBlank { "default" }
        startedAtMs = nextStartedAtMs()
        updateBodyState("inference", next)
        return true
    }

    fun simInferenceStop(robotId: String): Boolean {
        if (!isActiveRobot(robotId)) return false
        updateBodyState("reset", "")
        return true
    }

    fun simInferencePolicy(robotId: String, policy: String): Boolean {
        if (!isActiveRobot(robotId)) return false
        val next = policy.trim()
        if (next.isEmpty()) return false
        if (bodyState != "inference") return false
        activePolicy = next
        publishLiveState()
        return true
    }

    fun simExecuteSkill(robotId: String, skillId: String, initialProgress: Float? = null): SkillCommandResult? {
        if (!isActiveRobot(robotId)) return null
        return executeSkillInternal(skillId, initialProgress)
    }

    fun simSkillProgress(robotId: String, progress: Float): Boolean {
        if (!isActiveRobot(robotId) || activeSkill.isBlank()) return false
        playbackProgress = progress.coerceIn(0f, 1f)
        publishLiveState()
        return true
    }

    fun simSkillComplete(robotId: String): Boolean = simSkillProgress(robotId, 1f)

    fun simAbortSkill(robotId: String): SkillCommandResult? {
        if (!isActiveRobot(robotId)) return null
        return abortSkillInternal()
    }

    fun simDropLink(robotId: String): Boolean {
        if (!isActiveRobot(robotId)) return false
        linkDropped = true
        epoch.incrementAndGet()
        cleanup()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
        refreshDebug()
        return true
    }

    fun simRestoreLink(robotId: String): Boolean {
        if (robotId != this.robotId || !linkDropped) return false
        val host = currentHost.ifBlank { VirtualTargets.host(robotId) }
        linkDropped = false
        connectInternal(robotId, host)
        return true
    }

    fun simLease(robotId: String, mode: String): Boolean {
        if (!isActiveRobot(robotId)) return false
        when (mode.trim().uppercase(Locale.ROOT)) {
            "LOST" -> {
                controlReleased = false
                hasControlLease = false
                injectedLease = LeaseState.LOST
                _leaseState.value = LeaseState.LOST
            }
            "BUSY" -> {
                controlReleased = false
                hasControlLease = false
                injectedLease = LeaseState.BUSY
                _leaseState.value = LeaseState.BUSY
            }
            "HELD" -> {
                controlReleased = false
                injectedLease = null
                hasControlLease = false
                _leaseState.value = LeaseState.IDLE
                acquireLease()
            }
            "RELEASE", "IDLE" -> {
                releaseControl()
            }
            else -> return false
        }
        refreshDebug()
        return true
    }

    fun simTakeoverRequest(
        robotId: String,
        fromDeviceName: String,
        requestId: String? = null
    ): TakeoverRequest? {
        if (!isActiveRobot(robotId)) return null
        val id = requestId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "virtual-takeover-${System.currentTimeMillis()}"
        val request = TakeoverRequest(
            requestId = id,
            fromAppKeyId = "virtual-app-$id",
            fromDeviceName = fromDeviceName.trim().ifBlank { "另一台掌机" }
        )
        _takeoverRequest.value = request
        refreshDebug()
        return request
    }

    fun simTakeoverOutcome(
        robotId: String,
        status: TakeoverStatus,
        requestId: String? = null,
        message: String? = null
    ): TakeoverOutcome? {
        if (!isActiveRobot(robotId)) return null
        val id = requestId?.trim()?.takeIf { it.isNotEmpty() }
            ?: "virtual-takeover-result-${System.currentTimeMillis()}"
        val outcome = TakeoverOutcome(
            requestId = id,
            status = status,
            message = message?.trim().orEmpty()
        )
        _takeoverOutcome.value = outcome
        refreshDebug()
        return outcome
    }

    fun simClearTakeover(robotId: String): Boolean {
        if (!isActiveRobot(robotId)) return false
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        refreshDebug()
        return true
    }

    fun simReset(robotId: String): Boolean {
        val existed = virtualRobots.get(robotId) != null
        simConfigs.remove(robotId)
        if (!existed && robotId != this.robotId) return false
        if (robotId == this.robotId && linkDropped) {
            val host = currentHost.ifBlank { VirtualTargets.host(robotId) }
            linkDropped = false
            connectInternal(robotId, host)
            return true
        }
        if (isActiveRobot(robotId)) {
            stateFault = VirtualStateFault.NONE
            protectState = ""
            stopMode = VirtualStopMode.NORMAL
            bodyState = "inference"
            activePolicy = "default"
            resetting = false
            stopLatched = false
            controlReleased = false
            injectedLease = null
            selectedSkill = ""
            activeSkill = ""
            playbackProgress = 0f
            canReturn = true
            _takeoverRequest.value = null
            _takeoverOutcome.value = null
            _skillCatalog.value = null
            _telemetry.value = null
            startedAtMs = System.currentTimeMillis()
            hasControlLease = false
            _leaseState.value = LeaseState.IDLE
            publishLiveState()
            acquireLease()
            refreshDebug()
        } else {
            if (robotId == this.robotId) {
                _leaseState.value = LeaseState.IDLE
                hasControlLease = false
            }
            virtualRobots.updateDebug(robotId) { VirtualRobotDebugState(robotId = robotId) }
        }
        return true
    }

    // ==================== 调试摘要 ====================

    private fun refreshDebug() {
        val id = robotId
        if (id.isBlank()) return
        syncDebugFor(id)
    }

    private fun syncDebugFor(id: String) {
        if (virtualRobots.get(id) == null && id != robotId) return
        val config = configFor(id)
        val active = isActiveRobot(id)
        val linked = linkDropped && id == robotId
        val snapshotTelemetry = config.telemetry
        val telemetrySummary = buildString {
            val parts = buildList {
                snapshotTelemetry.battery?.let { b ->
                    add(
                        String.format(
                            Locale.ROOT,
                            "battery=soc=%.1f,voltage=%.2f,current=%.2f,temp=%.1f",
                            b.soc,
                            b.voltage,
                            b.current,
                            b.temp
                        )
                    )
                }
                snapshotTelemetry.imu?.let { imu ->
                    add(
                        String.format(
                            Locale.ROOT,
                            "imu=roll=%.1f,pitch=%.1f,yaw=%.1f",
                            imu.euler.roll,
                            imu.euler.pitch,
                            imu.euler.yaw
                        )
                    )
                }
                if (snapshotTelemetry.motors.isNotEmpty() || snapshotTelemetry.motorCount > 0) {
                    add("motors=${snapshotTelemetry.motors.size}/${snapshotTelemetry.motorCount}")
                }
            }
            append(parts.joinToString(",").ifEmpty { "none" })
        }
        val catalogCount = if (active) {
            _skillState.value?.executableSkillsCount ?: 0
        } else {
            config.skillCatalogIds?.size ?: 0
        }
        val skillSummary = when {
            active && activeSkill.isNotBlank() -> String.format(
                Locale.ROOT,
                "catalog=%d active=%s progress=%.2f locked=1",
                catalogCount,
                activeSkill,
                playbackProgress
            )
            active -> "catalog=$catalogCount idle"
            else -> "catalog=$catalogCount"
        }
        val takeoverSummary = when {
            active && _takeoverRequest.value != null ->
                "request:${_takeoverRequest.value?.requestId}"
            active && _takeoverOutcome.value != null ->
                "outcome:${_takeoverOutcome.value?.status?.wire}"
            else -> "none"
        }
        virtualRobots.updateDebug(id) { previous ->
            previous.copy(
                connected = active,
                lease = if (active) _leaseState.value.name else previous.lease.takeIf { it != "HELD" } ?: "IDLE",
                bodyState = if (active) bodyState else previous.bodyState,
                policy = if (active) activePolicy.ifBlank { "-" } else previous.policy,
                telemetry = telemetrySummary,
                skill = skillSummary,
                protection = (if (active) protectState else config.protectState).ifBlank { "none" },
                stateFault = (if (active) stateFault else config.stateFault).wire,
                stopMode = (if (active) stopMode else config.stopMode).wire,
                link = if (linked) "dropped" else "up",
                takeover = takeoverSummary
            )
        }
    }

    private fun buildCatalog(ids: List<String>): SkillCatalog = SkillCatalog.newBuilder().apply {
        ids.forEach { id ->
            if (id.isNotBlank()) {
                addEntries(SkillEntry.newBuilder().setId(id).setKind("motion").build())
            }
        }
    }.build()

    override fun destroy() {
        disconnect()
        scope.cancel()
    }
}
