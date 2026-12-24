// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.StopReceipt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus

/**
 * 真实 WSS 通道与 App 内虚拟通道的路由层。
 *
 * 按目标 host 是否虚拟端点切换当前委托通道；对外 StateFlow 是当前通道的同步镜像
 * （connect 完成后立即对齐最新值），避免调用方在 connect 返回后读到旧通道状态。
 */
class RoutedControlChannel(
    val realChannel: ControlChannel,
    val virtualChannel: VirtualControlChannel
) : ControlChannel {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val active = MutableStateFlow(realChannel)

    private inner class Relay<T>(
        private val selector: (ControlChannel) -> StateFlow<T>
    ) {
        private val mirror = MutableStateFlow(selector(realChannel).value)
        val flow: StateFlow<T> = object : StateFlow<T> {
            // 直接读当前通道，避免 connect 返回后仍看到异步镜像的旧值。
            override val value: T get() = selector(active.value).value
            override val replayCache: List<T> get() = listOf(value)
            override suspend fun collect(collector: FlowCollector<T>): Nothing =
                mirror.collect(collector)
        }

        init {
            scope.launch {
                selector(realChannel).collect {
                    if (active.value === realChannel) {
                        mirror.value = selector(realChannel).value
                    }
                }
            }
            scope.launch {
                selector(virtualChannel).collect {
                    if (active.value === virtualChannel) {
                        mirror.value = selector(virtualChannel).value
                    }
                }
            }
        }

        fun syncFrom(target: ControlChannel) {
            mirror.value = selector(target).value
        }
    }

    private val isConnectedRelay = Relay { it.isConnected }
    private val connectionStatusRelay = Relay { it.connectionStatus }
    private val identityRelay = Relay { it.identity }
    private val negotiatedProtocolVersionRelay = Relay { it.negotiatedProtocolVersion }
    private val tokenRelay = Relay { it.token }
    private val isTokenValidRelay = Relay { it.isTokenValid }
    private val pendingPairingRelay = Relay { it.pendingPairing }
    private val leaseStateRelay = Relay { it.leaseState }
    private val statusRelay = Relay { it.status }
    private val noticesRelay = Relay { it.notices }
    private val featuresRelay = Relay { it.features }
    private val skillCatalogRelay = Relay { it.skillCatalog }
    private val skillStateRelay = Relay { it.skillState }
    private val takeoverRequestRelay = Relay { it.takeoverRequest }
    private val takeoverOutcomeRelay = Relay { it.takeoverOutcome }

    private val allRelays: List<Relay<*>> = listOf(
        isConnectedRelay,
        connectionStatusRelay,
        identityRelay,
        negotiatedProtocolVersionRelay,
        tokenRelay,
        isTokenValidRelay,
        pendingPairingRelay,
        leaseStateRelay,
        statusRelay,
        noticesRelay,
        featuresRelay,
        skillCatalogRelay,
        skillStateRelay,
        takeoverRequestRelay,
        takeoverOutcomeRelay
    )

    override val isConnected: StateFlow<Boolean> = isConnectedRelay.flow
    override val connectionStatus: StateFlow<ConnectionStatus> = connectionStatusRelay.flow
    override val identity: StateFlow<DeviceIdentity?> = identityRelay.flow
    override val negotiatedProtocolVersion: StateFlow<Int?> = negotiatedProtocolVersionRelay.flow
    override val token: StateFlow<String?> = tokenRelay.flow
    override val isTokenValid: StateFlow<Boolean> = isTokenValidRelay.flow
    override val pendingPairing: StateFlow<DeviceIdentity?> = pendingPairingRelay.flow
    override val leaseState: StateFlow<LeaseState> = leaseStateRelay.flow
    override val status: StateFlow<RobotStatus?> = statusRelay.flow
    override val notices: StateFlow<List<Notice>> = noticesRelay.flow
    override val features: StateFlow<Set<String>> = featuresRelay.flow
    override val skillCatalog: StateFlow<SkillCatalog?> = skillCatalogRelay.flow
    override val skillState: StateFlow<SkillState?> = skillStateRelay.flow
    override val takeoverRequest: StateFlow<TakeoverRequest?> = takeoverRequestRelay.flow
    override val takeoverOutcome: StateFlow<TakeoverOutcome?> = takeoverOutcomeRelay.flow

    private val _skillEvents = MutableSharedFlow<SkillEvent>(extraBufferCapacity = 16)
    override val skillEvents: SharedFlow<SkillEvent> = _skillEvents.asSharedFlow()
    private val _stopReceipts = MutableSharedFlow<StopReceipt>(extraBufferCapacity = 32)
    override val stopReceipts: SharedFlow<StopReceipt> = _stopReceipts.asSharedFlow()

    override val hasLease: Boolean
        get() = active.value.hasLease

    init {
        scope.launch {
            realChannel.skillEvents.collect { _skillEvents.emit(it) }
        }
        scope.launch {
            virtualChannel.skillEvents.collect { _skillEvents.emit(it) }
        }
        scope.launch {
            realChannel.stopReceipts.collect { _stopReceipts.emit(it) }
        }
        scope.launch {
            virtualChannel.stopReceipts.collect { _stopReceipts.emit(it) }
        }
    }

    private fun activate(target: ControlChannel) {
        active.value = target
        allRelays.forEach { it.syncFrom(target) }
    }

    override fun checkTokenValidity(): Boolean = active.value.checkTokenValidity()

    override suspend fun connect(host: String, port: Int) {
        val target: ControlChannel = if (VirtualTargets.isVirtualHost(host)) virtualChannel else realChannel
        if (active.value !== target) {
            val previous = active.value
            activate(target)
            runCatching { previous.disconnect() }
        }
        target.connect(host, port)
        // connect() 期间目标通道可能同步更新了状态流；返回前再对齐一次，保证
        // onConnectionEstablished/evaluateConnectionGate 立即读到新值。
        allRelays.forEach { it.syncFrom(target) }
    }

    override suspend fun probe(host: String, port: Int): Boolean {
        val target = if (VirtualTargets.isVirtualHost(host)) virtualChannel else realChannel
        return target.probe(host, port)
    }

    override fun disconnect() {
        active.value.disconnect()
        allRelays.forEach { it.syncFrom(active.value) }
    }

    override fun sendControl(packet: ControlPacket) = active.value.sendControl(packet)

    override fun requestStop(requestId: String): Boolean = active.value.requestStop(requestId)

    override fun requestStateResync(requestId: String): Boolean =
        active.value.requestStateResync(requestId)

    override suspend fun sendEstop(): Boolean = active.value.sendEstop()

    override suspend fun clearEstop(): Boolean = active.value.clearEstop()

    override fun sendPolicyStart(name: String) = active.value.sendPolicyStart(name)

    override suspend fun executeSkill(skillId: String): SkillCommandResult? =
        active.value.executeSkill(skillId)

    override suspend fun abortSkill(): SkillCommandResult? = active.value.abortSkill()

    override fun confirmPairing(): Boolean = active.value.confirmPairing()

    override fun rejectPairing() = active.value.rejectPairing()

    override fun respondTakeover(requestId: String, accept: Boolean): Boolean =
        active.value.respondTakeover(requestId, accept)

    override fun releaseControl() = active.value.releaseControl()

    override fun requestControl() = active.value.requestControl()

    override fun destroy() {
        realChannel.destroy()
        virtualChannel.destroy()
    }
}
