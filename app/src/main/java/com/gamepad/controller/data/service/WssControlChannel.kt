// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.service

import com.gamepad.controller.data.auth.AppKeyStore
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.auth.SpkiPinTrustManager
import com.gamepad.controller.data.auth.IdentityClient

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.proto.EnvelopeMapping
import com.gamepad.controller.data.proto.ServerEnvelopeDispatcher
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.RobotGateException
import com.gamepad.controller.domain.model.RobotGateFailures
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.StopReceipt
import com.gamepad.controller.domain.model.StopSafetyPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import roboparty.v1.Auth.StopAck
import roboparty.v1.EnvelopeOuterClass.Envelope
import roboparty.v1.Responses.ConnResponse
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus
import roboparty.v1.Status.RouteState
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager

/**
 * 控制通道（rp_server /ws），支持 WSS + SPKI pin。
 *
 * 控制帧、遥测与技能目录/状态/命令走 protobuf 二进制帧；认证、续期、租约、
 * 心跳仍走 JSON 文本帧——这些消息低频且服务器契约里本就如此。
 *
 * 认证：App 私钥（Keystore, EC P-256）对 `<appKeyId>:<challenge>` 做
 * SHA256withECDSA；服务端验签后下发 JWT。传输安全完全交给 TLS，不手搓加密。
 */
class WssControlChannel(
    private val context: Context,
    private val config: ConnectionConfig
) : ControlChannel {

    companion object {
        private const val TAG = "WssControl"
        private const val SUBPROTOCOL = "roboparty.v2.proto"
        private const val MIN_PROTOCOL_VERSION = 2
        private const val RENEW_TIMEOUT_MS = 10_000L
        private const val RENEW_RETRY_BASE_MS = 5_000L
        private const val RENEW_RETRY_MAX_MS = 60_000L
        private const val PAD_BLOCKED_BY_GAMEPAD = "PAD_BLOCKED_BY_GAMEPAD"
        private const val RENEW_STOP_BEFORE_EXP_MS = 2_000L   // 到期前停止重试
        private const val RENEW_MIN_DELAY_MS = 1_000L        // 续期排期下界
        private const val RENEW_AWAIT_MARGIN_MS = 1_000L     // 等响应最多到到期前 1s
        private const val RENEW_MIN_AWAIT_MS = 500L
        private const val TOKEN_EXPIRY_MARGIN_MS = 1_500L    // 比停止重试晚，留给最后一搏
        private const val PROBE_TIMEOUT_MS = 1_500           // 单次探测上限，别拖住连接
        private const val LEASE_BUSY_RETRY_MS = 2_000L       // busy 后等这么久再要一次
        private val AUTH_ERROR_CODES = setOf("UNAUTHORIZED", "FORBIDDEN", "INVALID_TOKEN")
    }

    /** 遥控期间抑制 WiFi 省电：PS/DTIM 唤醒会把上行命令拖到 40~100ms。 */
    private var wifiLock: WifiManager.WifiLock? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true }
    private val appKeyStore = AppKeyStore(context)
    private val bindingStore = RobotBindingStore(context)
    private val identityClient = IdentityClient(config.auth.timeoutMs.toInt())
    private val probeClient = IdentityClient(PROBE_TIMEOUT_MS)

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
    private val noticeHistory = NoticeHistory()
    private val _notices = MutableStateFlow<List<Notice>>(emptyList())
    override val notices: StateFlow<List<Notice>> = _notices.asStateFlow()
    private val _features = MutableStateFlow<Set<String>>(emptySet())
    override val features: StateFlow<Set<String>> = _features.asStateFlow()
    private val _skillCatalog = MutableStateFlow<SkillCatalog?>(null)
    override val skillCatalog: StateFlow<SkillCatalog?> = _skillCatalog.asStateFlow()
    private val _skillState = MutableStateFlow<SkillState?>(null)
    override val skillState: StateFlow<SkillState?> = _skillState.asStateFlow()
    private val _skillEvents = MutableSharedFlow<SkillEvent>(extraBufferCapacity = 16)
    override val skillEvents: SharedFlow<SkillEvent> = _skillEvents.asSharedFlow()
    private val _stopReceipts = MutableSharedFlow<StopReceipt>(extraBufferCapacity = 32)
    override val stopReceipts: SharedFlow<StopReceipt> = _stopReceipts.asSharedFlow()
    private val skillPending = ConcurrentHashMap<String, CompletableDeferred<SkillCommandResult?>>()
    private val skillRequestSeq = AtomicInteger(0)
    private val _takeoverRequest = MutableStateFlow<TakeoverRequest?>(null)
    override val takeoverRequest: StateFlow<TakeoverRequest?> = _takeoverRequest.asStateFlow()
    private val _takeoverOutcome = MutableStateFlow<TakeoverOutcome?>(null)
    override val takeoverOutcome: StateFlow<TakeoverOutcome?> = _takeoverOutcome.asStateFlow()
    private val takeoverGate = ControlTakeoverGate()
    private val leaseMode = ControlLeaseMode()
    override val hasLease: Boolean get() = hasControlLease

    @Volatile private var tokenExpiresAtElapsed = 0L
    @Volatile private var userDisconnectRequested = false
    private var targetHost = ""
    private var targetPort = 0
    private var pendingPairingHost = ""
    private var targetTlsPin = ""
    @Volatile private var webSocket: WebSocket? = null
    private var client: OkHttpClient? = null
    private var authCompletable = CompletableDeferred<Boolean>()
    private var leaseCompletable = CompletableDeferred<Boolean>()
    @Volatile private var leaseJob: Job? = null
    private var leaseRetryJob: Job? = null
    private val leaseMutex = Mutex()
    @Volatile private var hasControlLease = false
    private val connectEpoch = AtomicInteger(0)
    private val leaseBackoff = LeaseBackoff()
    private var stopCompletable = CompletableDeferred<Boolean>()
    private var clearCompletable = CompletableDeferred<Boolean>()
    private var heartbeatJob: Job? = null
    private var renewalJob: Job? = null
    private var expiryJob: Job? = null
    @Volatile private var tokenTtlMs = 0L
    @Volatile private var renewalSupported = false
    @Volatile private var renewalCompletable: CompletableDeferred<Boolean>? = null
    private val heartbeatClock = HeartbeatClock(config.auth.heartbeatTimeoutMs)
    private val loggedUnhandledBodies = ConcurrentHashMap.newKeySet<Envelope.BodyCase>()

    var onBatteryDataReceived: ((BatteryData) -> Unit)? = null
    var onImuDataReceived: ((ImuData) -> Unit)? = null
    var onMotorDataReceived: ((MotorStatusResponse) -> Unit)? = null
    @Volatile var onSessionLost: (() -> Unit)? = null

    override fun checkTokenValidity(): Boolean {
        if (_token.value == null) {
            _isTokenValid.value = false
            return false
        }
        if (tokenExpiresAtElapsed > 0 && SystemClock.elapsedRealtime() >= tokenExpiresAtElapsed) {
            _isTokenValid.value = false
            return false
        }
        _isTokenValid.value = true
        return true
    }

    override suspend fun connect(host: String, port: Int): Unit = withContext(Dispatchers.IO) {
        val epoch = connectEpoch.incrementAndGet()
        userDisconnectRequested = false
        cleanup()
        targetHost = host
        targetPort = port
        _connectionStatus.value = ConnectionStatus.CONNECTING
        try {
            val verifiedIdentity = verifyRobotIdentity(host, port)
            _identity.value = verifiedIdentity
            _negotiatedProtocolVersion.value = verifiedIdentity.protocolVersion
            val appKeyId = appKeyStore.appKeyId()
            if (appKeyId.isBlank()) {
                throw IllegalStateException("尚未配对：请在设置→授权与绑定中发起配对")
            }
            client = buildClient()
            val url = "wss://$host:$port/ws"
            authCompletable = CompletableDeferred()
            leaseCompletable = CompletableDeferred()
            webSocket = client?.newWebSocket(
                Request.Builder()
                    .url(url)
                    .header("Sec-WebSocket-Protocol", SUBPROTOCOL)
                    .build(),
                listener
            )
            val authenticated = withTimeoutOrNull(config.auth.timeoutMs.toLong() * 3) {
                authCompletable.await()
            } ?: false
            if (!authenticated) {
                throw IllegalStateException("WSS 认证失败（可能已解除配对或凭据已吊销）")
            }
            _connectionStatus.value = ConnectionStatus.CONNECTED
            _isConnected.value = true
            scheduleTokenRenewal()
            acquireWifiLock()
            Log.i(TAG, "Connected (control lease deferred): $url")
        } catch (e: CancellationException) {
            // 只有仍是最新一轮连接时才收尾，旧协程不能碰新会话。
            if (epoch == connectEpoch.get()) {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
                cleanup()
            }
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Connect failed: ${e.message}", e)
            if (epoch == connectEpoch.get()) {
                _connectionStatus.value = ConnectionStatus.FAILED
                cleanup()
            }
            throw e
        }
    }

    override fun disconnect() {
        userDisconnectRequested = true
        cleanup()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
        _pendingPairing.value = null
        Log.i(TAG, "Disconnected")
    }

    private fun cleanup() {
        releaseWifiLock()
        // 先让 socket 失效：旧协程和回调看到 null 就不会改新会话的状态。
        val socket = webSocket
        webSocket = null
        client = null
        socket?.close(1000, "client disconnect")

        hasControlLease = false
        leaseMode.reset()
        takeoverGate.reset()
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        leaseJob?.cancel()
        leaseJob = null
        leaseRetryJob?.cancel()
        leaseRetryJob = null
        leaseBackoff.reset()
        _leaseState.value = LeaseState.IDLE
        // 断线后机器人状态、连接能力与技能目录都不再可信；重连时服务端会整份重推。
        _status.value = null
        _identity.value = null
        _negotiatedProtocolVersion.value = null
        _features.value = emptySet()
        _skillCatalog.value = null
        _skillState.value = null
        skillPending.values.forEach { if (!it.isCompleted) it.complete(null) }
        skillPending.clear()
        // 通知历史跨重连保留：服务端会重放尾部，seq 水位让重复的那些不再弹。
        _notices.value = noticeHistory.snapshot()
        loggedUnhandledBodies.clear()
        _isConnected.value = false
        heartbeatJob?.cancel()
        heartbeatJob = null
        renewalJob?.cancel()
        renewalJob = null
        expiryJob?.cancel()
        expiryJob = null
        renewalCompletable?.complete(false)
        renewalCompletable = null
        if (!authCompletable.isCompleted) authCompletable.complete(false)
        if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
        if (!stopCompletable.isCompleted) stopCompletable.complete(false)
        if (!clearCompletable.isCompleted) clearCompletable.complete(false)
        _token.value = null
        tokenExpiresAtElapsed = 0L
        tokenTtlMs = 0L
        renewalSupported = false
        _isTokenValid.value = false
    }

    private fun acquireWifiLock() {
        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return
            val lock = wifiLock ?: run {
                val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "roboparty-control")
                } else {
                    @Suppress("DEPRECATION")
                    wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "roboparty-control")
                }
                created.setReferenceCounted(false)
                wifiLock = created
                created
            }
            if (!lock.isHeld) {
                lock.acquire()
                Log.i(TAG, "WiFi lock acquired (${
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "low-latency" else "high-perf"
                })")
            }
        } catch (e: Exception) {
            // 缺 WAKE_LOCK 或被 ROM 拒绝时不能让连接失败。
            Log.w(TAG, "WiFi lock unavailable: ${e.message}")
        }
    }

    private fun releaseWifiLock() {
        try {
            val lock = wifiLock ?: return
            if (lock.isHeld) {
                lock.release()
                Log.i(TAG, "WiFi lock released")
            }
        } catch (e: Exception) {
            Log.w(TAG, "WiFi lock release failed: ${e.message}")
        }
    }

    override fun sendControl(packet: ControlPacket) {
        val socket = webSocket ?: return
        if (!_isConnected.value) return
        if (!leaseMode.canSendControl) return
        if (!hasControlLease) {
            requestLease()
            return
        }
        socket.send(EnvelopeMapping.controlEnvelope(packet).toWire())
    }

    private fun requestLease() {
        if (hasControlLease || leaseJob?.isActive == true) return
        if (!leaseMode.canAutoAcquire || !takeoverGate.allowAutoAcquire()) return
        if (!leaseBackoff.mayRetry(SystemClock.elapsedRealtime())) return
        leaseJob = scope.launch { acquireLease() }
    }

    /**
     * 申请控制租约。[leaseMutex] 让控制循环和急停清除两条入口串行，
     * 不会各等各的 deferred。
     *
     * 退避只在 [requestLease] 里判断，所以 [clearEstop] 直接调这里是立刻重取。
     */
    private suspend fun acquireLease(): Boolean = leaseMutex.withLock {
        if (hasControlLease) return@withLock true
        if (!_isConnected.value) return@withLock false
        if (!leaseMode.canAutoAcquire) return@withLock false
        val socket = webSocket ?: return@withLock false
        val deferred = CompletableDeferred<Boolean>()
        leaseCompletable = deferred
        socket.send(buildJsonObject { put("type", "lease.acquire") }.toString())
        withTimeoutOrNull(config.auth.timeoutMs) { deferred.await() }
        // 用 hasControlLease 而不是 await 的结果：租约可能在超时之后才到手。
        if (hasControlLease) return@withLock true
        // 只在还是同一条连接时记退避：cleanup 之后的旧协程不能改新会话的状态。
        if (webSocket === socket) leaseBackoff.recordFailure(SystemClock.elapsedRealtime())
        return@withLock false
    }

    override fun requestStop(requestId: String): Boolean {
        val socket = webSocket ?: return false
        if (!_isConnected.value) return false
        val sent = socket.send(EnvelopeMapping.stopEnvelope("request", requestId).toWire())
        if (sent) {
            // Server latches software stop and drops the control lease synchronously.
            hasControlLease = false
            leaseJob?.cancel()
            leaseJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            _leaseState.value = LeaseState.IDLE
        }
        return sent
    }

    override fun requestStateResync(requestId: String): Boolean {
        val socket = webSocket ?: return false
        if (!_isConnected.value) return false
        return socket.send(EnvelopeMapping.stateSyncEnvelope(requestId).toWire())
    }

    override suspend fun sendEstop(): Boolean {
        val requestId = "joy-${System.currentTimeMillis()}"
        stopCompletable = CompletableDeferred()
        if (!requestStop(requestId)) return false
        val stopped = withTimeoutOrNull(StopSafetyPolicy.STOP_CONFIRM_TIMEOUT_MS) {
            stopCompletable.await()
        } ?: false
        if (stopped) {
            hasControlLease = false
            _leaseState.value = LeaseState.IDLE
        }
        return stopped
    }

    override suspend fun clearEstop(): Boolean {
        val socket = webSocket ?: return false
        clearCompletable = CompletableDeferred()
        socket.send(
            EnvelopeMapping.stopEnvelope("clear", "joy-${System.currentTimeMillis()}").toWire()
        )
        val cleared = withTimeoutOrNull(config.auth.timeoutMs) { clearCompletable.await() } ?: false
        if (!cleared) return false
        // 结束在途的获取，免得排队等一个服务端会以 CONTROL_STOPPED 回绝的尝试。
        // 句柄留着：清空它可能抹掉这期间新起的那一次。
        leaseMode.request()
        takeoverGate.onManualRetry()
        leaseBackoff.reset()
        leaseJob?.cancelAndJoin()
        return acquireLease()
    }

    /** 启动推理不属于控制帧：不需要租约，只要求会话已认证。 */
    override fun sendPolicyStart(name: String) {
        if (!_isConnected.value) return
        val socket = webSocket ?: return
        socket.send(EnvelopeMapping.policyStartEnvelope(name).toWire())
    }

    override suspend fun executeSkill(skillId: String): SkillCommandResult? {
        if (!_isConnected.value) return null
        val requestId = "skill-${skillRequestSeq.incrementAndGet()}"
        return sendSkillCommand(requestId,
            EnvelopeMapping.skillExecuteEnvelope(requestId, skillId))
    }

    override suspend fun abortSkill(): SkillCommandResult? {
        if (!_isConnected.value) return null
        val requestId = "skill-${skillRequestSeq.incrementAndGet()}"
        return sendSkillCommand(requestId,
            EnvelopeMapping.skillAbortEnvelope(requestId))
    }

    private suspend fun sendSkillCommand(
        requestId: String,
        envelope: Envelope
    ): SkillCommandResult? {
        val socket = webSocket ?: return null
        val deferred = CompletableDeferred<SkillCommandResult?>()
        skillPending[requestId] = deferred
        if (!socket.send(envelope.toWire())) {
            skillPending.remove(requestId)
            return null
        }
        return try {
            withTimeoutOrNull(config.auth.timeoutMs) { deferred.await() }
        } finally {
            skillPending.remove(requestId)
        }
    }

    override fun confirmPairing(): Boolean {
        // v2 bindings are created only from a successful pairing session (settings screen).
        _pendingPairing.value = null
        return false
    }

    override fun rejectPairing() {
        _pendingPairing.value = null
    }

    override fun respondTakeover(requestId: String, accept: Boolean): Boolean {
        val socket = webSocket ?: return false
        if (!_isConnected.value) return false
        val current = _takeoverRequest.value ?: return false
        if (current.requestId != requestId) return false
        val sent = socket.send(buildJsonObject {
            put("type", "takeover_response")
            put("request_id", requestId)
            put("accept", accept)
        }.toString())
        if (!sent) return false
        _takeoverRequest.value = null
        if (accept) {
            // 已同意让出：停止发控制帧和心跳，等服务端释放回执；不自动抢回。
            leaseMode.release()
            takeoverGate.onManualRelease()
           leaseRetryJob?.cancel()
            leaseRetryJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            _takeoverOutcome.value = TakeoverOutcome(
                requestId = requestId,
                status = TakeoverStatus.ACCEPTED,
                message = "已确认让出控制权，下一个掌机可以接管"
            )
            Log.i(TAG, "Takeover request accepted: $requestId")
        } else {
            Log.i(TAG, "Takeover request rejected: $requestId")
        }
        return true
    }

    override fun releaseControl() {
        val socket = webSocket ?: return
        if (!_isConnected.value) return
        leaseMode.release()
        takeoverGate.onManualRelease()
        leaseRetryJob?.cancel()
        leaseRetryJob = null
        leaseJob?.cancel()
        leaseJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        hasControlLease = false
        _leaseState.value = LeaseState.IDLE
        _takeoverRequest.value = null
        _takeoverOutcome.value = null
        socket.send(buildJsonObject { put("type", "lease.release") }.toString())
        Log.i(TAG, "Control released by user")
    }

    override fun requestControl() {
        leaseMode.request()
        takeoverGate.onManualRetry()
        leaseRetryJob?.cancel()
        leaseRetryJob = null
        leaseBackoff.reset()
        if (!_isConnected.value) return
        leaseJob?.cancel()
        leaseJob = scope.launch { acquireLease() }
        Log.i(TAG, "Control requested by user")
    }

    override fun destroy() {
        disconnect()
    }

    // ==================== 身份与绑定 ====================

    override suspend fun probe(host: String, port: Int): Boolean = withContext(Dispatchers.IO) {
        val pin = bindingStore.bindingFor(host, port)?.tlsSpkiSha256.orEmpty()
        if (pin.isBlank()) return@withContext false
        try {
            probeClient.fetch(host, port, pin)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "probe $host:$port failed: ${e.message}")
            false
        }
    }

    private suspend fun verifyRobotIdentity(host: String, port: Int): DeviceIdentity {
        val binding = bindingStore.bindingFor(host, port)
            ?: throw RobotGateException(RobotGateFailures.identityNotBound())
        if (binding.tlsSpkiSha256.isBlank()) {
            throw RobotGateException(RobotGateFailures.identityNotBound())
        }
        targetTlsPin = binding.tlsSpkiSha256
        val identity = try {
            identityClient.fetch(host, port, targetTlsPin)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPinMismatch(e)) {
                throw RobotGateException(RobotGateFailures.identityTlsMismatch())
            }
            throw IllegalStateException("无法在 pin 下读取机器人身份: ${e.message}")
        }
        if (identity.protocolVersion < MIN_PROTOCOL_VERSION) {
            throw RobotGateException(
                RobotGateFailures.protocolIncompatible(
                    actual = identity.protocolVersion,
                    required = MIN_PROTOCOL_VERSION
                )
            )
        }
        if ("pair-pin-v2" !in identity.features) {
            throw RobotGateException(
                RobotGateFailures.protocolIncompatible(
                    actual = identity.protocolVersion,
                    required = MIN_PROTOCOL_VERSION,
                    missingFeatures = listOf("pair-pin-v2")
                )
            )
        }
        if (identity.tlsEnabled != true) {
            throw RobotGateException(RobotGateFailures.identityTlsDisabled())
        }
        if (identity.tlsSpkiSha256.orEmpty() != binding.tlsSpkiSha256) {
            throw RobotGateException(RobotGateFailures.identityTlsMismatch())
        }
        // SN 只作为展示信息，身份判定以 TLS pin + 设备公钥 SPKI 为准。
        val spki = identity.spkiSha256.orEmpty()
        if (binding.spkiSha256.isNotEmpty() && spki.isNotEmpty() && binding.spkiSha256 != spki) {
            throw RobotGateException(RobotGateFailures.identitySpkiMismatch())
        }
        return identity
    }

    private fun isPinMismatch(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            val message = current.message.orEmpty()
            if (message.contains("SPKI pin mismatch", ignoreCase = true) ||
                message.contains("pin mismatch", ignoreCase = true)
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    // ==================== TLS ====================

    private fun buildClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(config.auth.timeoutMs, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
        if (targetTlsPin.isBlank()) {
            throw IllegalStateException("缺少已钉住的 TLS SPKI pin，拒绝连接")
        }
        val trust = SpkiPinTrustManager(targetTlsPin)
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf<TrustManager>(trust), SecureRandom())
        builder.sslSocketFactory(ssl.socketFactory, trust)
        // 身份由 pin 决定：机器人换热点/IP 后仍应能连上，地址不参与校验。
        builder.hostnameVerifier { _, _ -> true }
        return builder.build()
    }

    // ==================== WebSocket ====================

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val appKeyId = appKeyStore.appKeyId()
            webSocket.send(buildJsonObject {
                put("type", "auth_request")
                put("device_id", appKeyId)
                put("device_name", Build.MODEL)
                put("timestamp", System.currentTimeMillis())
            }.toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket !== this@WssControlChannel.webSocket) return
            try {
                handleText(text)
            } catch (e: Exception) {
                Log.w(TAG, "Bad server text message: ${e.message}")
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (webSocket !== this@WssControlChannel.webSocket) return
            try {
                handleBinary(bytes)
            } catch (e: Exception) {
                Log.w(TAG, "Bad server protobuf frame (${bytes.size} bytes): ${e.message}")
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== this@WssControlChannel.webSocket) return
            Log.w(TAG, "WebSocket failure: ${t.message}")
            failSession()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket !== this@WssControlChannel.webSocket) return
            val wasConnected = _isConnected.value
            cleanup()
            _isConnected.value = false
            if (_connectionStatus.value != ConnectionStatus.FAILED) {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
            }
            if (wasConnected && !userDisconnectRequested) onSessionLost?.invoke()
        }
    }

    /** 已建立的会话本地判定失败：清状态并通知上层重连。 */
    private fun failSession() {
        val wasConnected = _isConnected.value
        cleanup()
        _isConnected.value = false
        _connectionStatus.value = ConnectionStatus.FAILED
        if (wasConnected && !userDisconnectRequested) onSessionLost?.invoke()
    }

    private fun handleBinary(bytes: ByteString) {
        ServerEnvelopeDispatcher.dispatch(Envelope.parseFrom(bytes.toByteArray()), binarySink)
    }

    private val binarySink = object : ServerEnvelopeDispatcher.Sink {
        override fun onConn(conn: ConnResponse) = handleConn(conn)
        override fun onImu(data: ImuData) {
            onImuDataReceived?.invoke(data)
        }

        override fun onBattery(data: BatteryData) {
            onBatteryDataReceived?.invoke(data)
        }

        override fun onMotors(data: MotorStatusResponse) {
            onMotorDataReceived?.invoke(data)
        }

        override fun onStopAck(ack: StopAck) = handleStopAck(ack)
        override fun onStatus(status: RobotStatus) {
            // 服务端清了 events.json 时会从头计数：本地水位跟着回退，别把新事件当旧的丢掉。
            _notices.value = noticeHistory.realign(status.seq)
            val wasBlocked = _status.value?.route == RouteState.ROUTE_STATE_GAMEPAD
            _status.value = status
            if (wasBlocked && status.route != RouteState.ROUTE_STATE_GAMEPAD &&
                !hasControlLease && _isConnected.value &&
                leaseMode.canAutoAcquire && takeoverGate.allowAutoAcquire()) {
                // 手柄让出来了，把控制权要回来；用户主动释放控制权时不抢回。
                scope.launch { acquireLease() }
            }
            // 粘性通知表达的是条件：条件没了就撤掉，否则横幅会一直回落显示它。
            if (status.route != RouteState.ROUTE_STATE_GAMEPAD) {
                _notices.value = noticeHistory.dropSticky(PAD_BLOCKED_BY_GAMEPAD)
            }
        }

        override fun onNotice(notice: Notice) {
            // 单个 StateFlow 承载整份历史：读的一方永远看到一致的列表。
            _notices.value = noticeHistory.add(notice)
        }

        override fun onSkillCatalog(catalog: SkillCatalog) {
            _skillCatalog.value = catalog
        }

        override fun onSkillState(state: SkillState) {
            _skillState.value = state
        }

        override fun onSkillCommandResult(result: SkillCommandResult) {
            val pending = skillPending.remove(result.requestId)
            if (pending != null && !pending.isCompleted) {
                pending.complete(result)
            } else {
                Log.w(TAG, "Unmatched skill command result: ${result.requestId}")
            }
        }

        override fun onSkillEvent(event: SkillEvent) {
            // 辅助异步结果：不写 skillState，由 ViewModel 映射为错误/提示展示。
            _skillEvents.tryEmit(event)
        }

        override fun onError(message: String) {
            Log.w(TAG, "server error: $message")
        }

        override fun onUnhandled(body: Envelope.BodyCase) {
            // An unsupported telemetry body can repeat at its own rate; log the
            // shape once per session instead of once per frame.
            if (loggedUnhandledBodies.add(body)) {
                Log.d(TAG, "Unhandled envelope body: $body")
            }
        }
    }

    private fun handleConn(conn: ConnResponse) {
        if (conn.protocolVersion < MIN_PROTOCOL_VERSION) {
            Log.e(TAG, "Server protocol v${conn.protocolVersion} < $MIN_PROTOCOL_VERSION")
            failSession()
            return
        }
        _features.value = conn.featuresList.toSet()
        _negotiatedProtocolVersion.value = conn.protocolVersion
        Log.i(TAG, "Server conn: v${conn.protocolVersion} hw_ok=${conn.hardwareOk} " +
            "features=${conn.featuresList}")
    }

    /**
     * 租约回执。只有 acquired 是拿到控制权；其余都是「暂时发不了控制帧」，
     * 会话照常活着——把它们当故障去重连，就是之前那个无限重连的 bug。
     */
    private fun handleLease(status: String?, reason: String? = null) {
        when (status) {
            "acquired" -> {
                // 拿到租约的唯一入口：即使等它的协程已经超时，心跳也必须在这里启动。
                hasControlLease = true
                leaseMode.onLeaseAcquired()
                takeoverGate.onHeld()
                leaseBackoff.reset()
                leaseRetryJob?.cancel()
                leaseRetryJob = null
                _takeoverRequest.value = null
                _takeoverOutcome.value = null
                // 定时重试不用在这里取消：它醒来会看到 hasControlLease 自己退出。
                _leaseState.value = LeaseState.HELD
                heartbeatClock.mark(SystemClock.elapsedRealtime())
                startHeartbeat()
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(true)
            }
            "released", "expired" -> {
                hasControlLease = false
                val intentional = status == "released" &&
                    (leaseMode.released || reason == "manual_release" ||
                        reason == "takeover_accepted")
                if (intentional) {
                    // 自己释放控制权或确认让渡：不自动抢回，等用户手动请求。
                    leaseMode.release()
                    takeoverGate.onManualRelease()
                    leaseRetryJob?.cancel()
                    leaseRetryJob = null
                    _leaseState.value = LeaseState.IDLE
                    if (reason == "manual_release") _takeoverOutcome.value = null
                } else {
                    // 服务端回收了控制权：等后续控制帧自动重取，不拆会话。
                    _leaseState.value = LeaseState.LOST
                    leaseBackoff.recordFailure(SystemClock.elapsedRealtime())
                }
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
            }
            "busy" -> {
                hasControlLease = false
                _leaseState.value = LeaseState.BUSY
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
                scheduleLeaseRetry()
            }
            "cleared" -> {
                // 自己释放/急停后清空：没控制权，但不是故障。
                hasControlLease = false
                _leaseState.value = LeaseState.IDLE
                leaseRetryJob?.cancel()
                leaseRetryJob = null
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
            }
            else -> Log.w(TAG, "Unknown lease status: $status")
        }
    }

    /**
     * busy 后的一次定时重试。控制帧那条路径也在重试，两者都过 [leaseMutex]，
     * 不会并发发 acquire；拿不到就等下一次 busy 回执再排一轮。
     */
    private fun scheduleLeaseRetry() {
        leaseRetryJob?.cancel()
        // 手柄占着路由时重试必然一直 busy：等它交回来再要，别整夜空转。
        if (_status.value?.route == RouteState.ROUTE_STATE_GAMEPAD) return
        if (!leaseMode.canAutoAcquire) return
        leaseRetryJob = scope.launch {
            delay(LEASE_BUSY_RETRY_MS)
            if (_isConnected.value && !hasControlLease && leaseMode.canAutoAcquire) acquireLease()
        }
    }

    private fun handleStopAck(ack: StopAck) {
        com.gamepad.controller.data.proto.StopAckMapping.receipt(ack)?.let {
            _stopReceipts.tryEmit(it)
        }
        when (ack.status) {
            "received" -> Unit
            "stopped" -> if (!stopCompletable.isCompleted) stopCompletable.complete(true)
            "failed" -> if (!stopCompletable.isCompleted) stopCompletable.complete(false)
            "cleared" -> if (!clearCompletable.isCompleted) clearCompletable.complete(true)
            else -> if (ack.received && !ack.confirmed) Unit else if (!stopCompletable.isCompleted) {
                stopCompletable.complete(ack.confirmed || ack.status == "stopped")
            }
        }
    }

    private fun handleText(text: String) {
        val obj = json.parseToJsonElement(text).jsonObject
        when (obj["type"]?.jsonPrimitive?.content) {
            "challenge" -> {
                val challenge = obj["challenge_code"]?.jsonPrimitive?.content ?: return
                val socket = webSocket ?: return
                scope.launch {
                    // Keystore 签名放到 IO 上，别占 OkHttp 的读线程。
                    val appKeyId = appKeyStore.appKeyId()
                    val signature = runCatching {
                        appKeyStore.signBase64("$appKeyId:$challenge")
                    }.onFailure {
                        Log.e(TAG, "Keystore signing failed", it)
                    }.getOrNull()
                    if (signature == null) {
                        renewalCompletable?.complete(false)
                        if (!authCompletable.isCompleted) authCompletable.complete(false)
                        return@launch
                    }
                    if (webSocket !== socket) return@launch
                    socket.send(buildJsonObject {
                        put("type", "challenge_response")
                        put("device_id", appKeyId)
                        put("signature", signature)
                    }.toString())
                }
            }
            "auth_result" -> {
                val ok = obj["ok"]?.jsonPrimitive?.content == "true"
                if (ok) {
                    _token.value = obj["token"]?.jsonPrimitive?.content
                    val expiresAt = obj["expires_at"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    // 优先用相对 TTL，避免机器人时钟不准时把续期/过期算错。
                    tokenTtlMs = obj["expires_in_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                        ?: if (expiresAt > 0) {
                            (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
                        } else {
                            0L
                        }
                    tokenExpiresAtElapsed = SystemClock.elapsedRealtime() + tokenTtlMs
                    // A malformed `features` must not discard the whole
                    // auth_result (that would leave connect() waiting).
                    val announcedFeatures = runCatching {
                        obj["features"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull
                        }?.toSet()
                    }.getOrNull()
                    renewalSupported = announcedFeatures?.contains("token-renew-v2") ?: false
                    if (announcedFeatures != null) _features.value = announcedFeatures
                    val announcedProtocol = obj["protocol_version"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    if (announcedProtocol != null) _negotiatedProtocolVersion.value = announcedProtocol
                    _isTokenValid.value = true
                    heartbeatClock.mark(SystemClock.elapsedRealtime())
                    val waiting = renewalCompletable
                    if (waiting != null) {
                        waiting.complete(true)
                    } else if (_isConnected.value) {
                        // 迟到的续期响应：没人在等它，按新 token 重新排期。
                        scheduleTokenRenewal()
                    }
                    scheduleTokenExpiry()
                } else {
                    val reason = obj["reason"]?.jsonPrimitive?.content
                    if (renewalCompletable != null) {
                        Log.w(TAG, "Token renewal refused: $reason")
                    } else {
                        Log.w(TAG, "Auth failed: $reason")
                    }
                    renewalCompletable?.complete(false)
                }
                if (!authCompletable.isCompleted) authCompletable.complete(ok)
            }
            "heartbeat" -> heartbeatClock.mark(SystemClock.elapsedRealtime())
            "lease" -> handleLease(
                obj["status"]?.jsonPrimitive?.contentOrNull,
                obj["reason"]?.jsonPrimitive?.contentOrNull
            )
            "takeover_request" -> handleTakeoverRequest(obj)
            "takeover_result" -> handleTakeoverResult(obj)
            "error" -> {
                // 服务器对无法识别的文本帧也回 error；连接本身没坏，只记日志。
                val code = obj["code"]?.jsonPrimitive?.content.orEmpty()
                Log.w(TAG, "server error: $code ${obj["message"]?.jsonPrimitive?.content}")
                // 服务端用 JSON error 表达"拿不到控制权"：手柄占用 / 别的会话在控。
                when (code) {
                    "CONTROL_BUSY" -> handleControlBusy(obj)
                    "LEASE_REQUIRED" -> {
                        hasControlLease = false
                        _leaseState.value = LeaseState.LOST
                    }
                }
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
                // 这三个码都说明这条会话拿不到 control scope，而 stop/clear/lease
                // 都要 control scope，所以挂起的急停必然失败，让它立刻返回而不是干等超时。
                // ControlError 码不能这么判：错误不带 request id，无从知道是哪一次操作。
                if (code in AUTH_ERROR_CODES) {
                    if (!stopCompletable.isCompleted) stopCompletable.complete(false)
                    if (!clearCompletable.isCompleted) clearCompletable.complete(false)
                }
            }
        }
    }

    private fun handleControlBusy(obj: kotlinx.serialization.json.JsonObject) {
        hasControlLease = false
        _leaseState.value = LeaseState.BUSY
        val reason = obj["reason"]?.jsonPrimitive?.contentOrNull
        val message = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (reason == "CONTROL_BUSY_BY_OTHER") {
            val takeover = runCatching { obj["takeover"]?.jsonObject }.getOrNull()
            val requestId = takeover?.get("request_id")?.jsonPrimitive?.contentOrNull
            if (!requestId.isNullOrBlank()) {
                takeoverGate.onBusyWithTakeover(requestId)
                leaseRetryJob?.cancel()
                leaseRetryJob = null
                _takeoverOutcome.value = TakeoverOutcome(
                    requestId = requestId,
                    status = TakeoverStatus.WAITING,
                    message = message.ifBlank { TakeoverStatus.WAITING.defaultMessage }
                )
                Log.i(TAG, "Control busy by another handheld; takeover requested id=$requestId")
            } else {
                takeoverGate.onBusyWithoutTakeover()
                _takeoverOutcome.value = TakeoverOutcome(
                    requestId = "",
                    status = TakeoverStatus.WAITING,
                    message = message.ifBlank {
                        "上一个掌机正在操控，请先在上一个掌机上释放控制权后再连接"
                    }
                )
                scheduleLeaseRetry()
            }
        } else {
            // 手柄占用或旧服务端：保持既有退避重试与手柄提示逻辑。
            scheduleLeaseRetry()
        }
    }

    private fun handleTakeoverRequest(obj: kotlinx.serialization.json.JsonObject) {
        val requestId = obj["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (requestId.isBlank()) return
        val request = TakeoverRequest(
            requestId = requestId,
            fromAppKeyId = obj["from_app_key_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            fromDeviceName = obj["from_device_name"]?.jsonPrimitive?.contentOrNull
                ?: obj["from_device"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            expiresInMs = obj["expires_in_ms"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: 15_000L
        )
        _takeoverRequest.value = request
        Log.i(TAG, "Takeover request id=$requestId from=${request.displayName}")
    }

    private fun handleTakeoverResult(obj: kotlinx.serialization.json.JsonObject) {
        val requestId = obj["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val status = TakeoverStatus.fromWire(obj["status"]?.jsonPrimitive?.contentOrNull)
            ?: return
        val message = obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val wasPending = takeoverGate.isPending(requestId)
        if (_takeoverRequest.value?.requestId == requestId) {
            _takeoverRequest.value = null
        }
        if (wasPending) {
            val acquireNow = takeoverGate.onTakeoverResult(status)
            _takeoverOutcome.value = TakeoverOutcome(requestId, status, message)
            when (status) {
                TakeoverStatus.ACCEPTED, TakeoverStatus.RELEASED -> {
                    leaseMode.request()
                    leaseRetryJob?.cancel()
                    leaseRetryJob = null
                    leaseBackoff.reset()
                    if (acquireNow && _isConnected.value && !hasControlLease) {
                        leaseJob?.cancel()
                        leaseJob = scope.launch { acquireLease() }
                    }
                }
                TakeoverStatus.REJECTED, TakeoverStatus.EXPIRED,
                TakeoverStatus.SUPERSEDED, TakeoverStatus.CANCELLED -> {
                    leaseRetryJob?.cancel()
                    leaseRetryJob = null
                }
                TakeoverStatus.WAITING -> Unit
            }
        } else if (status == TakeoverStatus.ACCEPTED) {
            // 上一台确认让出后的回执：本地已停止控制，提示已让出。
            _takeoverOutcome.value = TakeoverOutcome(
                requestId = requestId,
                status = status,
                message = message.ifBlank { "已确认让出控制权，下一个掌机可以接管" }
            )
        }
        Log.i(TAG, "Takeover result id=$requestId status=${status.wire} pending=$wasPending")
    }

    /**
     * 在 TTL 的 2/3 处续期：原地重跑挑战-响应换新 JWT，连接和 control lease
     * 都不动。仅对声明 `token-renew-v2` 的服务端启用；否则不续期，到期前由
     * `scheduleTokenExpiry` 报 invalid，交给上层重连。
     */
    private fun scheduleTokenRenewal() {
        renewalJob?.cancel()
        renewalJob = null
        if (tokenTtlMs <= 0 || !renewalSupported) return
        val delayMs = (tokenTtlMs * 2 / 3).coerceAtLeast(RENEW_MIN_DELAY_MS)
        renewalJob = scope.launch {
            delay(delayMs)
            renewToken()
        }
    }

    private suspend fun renewToken() {
        var backoff = RENEW_RETRY_BASE_MS
        while (_isConnected.value) {
            if (tryRenewOnce()) {
                Log.i(TAG, "Token renewed")
                // 重排下一轮：scheduleTokenRenewal 会取消当前 job，这里紧接着返回。
                scheduleTokenRenewal()
                return
            }
            val remaining = tokenExpiresAtElapsed - SystemClock.elapsedRealtime()
            if (remaining <= RENEW_STOP_BEFORE_EXP_MS) break
            val waitMs = minOf(backoff, remaining - RENEW_STOP_BEFORE_EXP_MS)
            Log.w(TAG, "Token renewal failed, retry in ${waitMs}ms (${remaining}ms left)")
            delay(waitMs)
            backoff = (backoff * 2).coerceAtMost(RENEW_RETRY_MAX_MS)
        }
        Log.w(TAG, "Token renewal gave up near expiry; reconnect fallback takes over")
    }

    private suspend fun tryRenewOnce(): Boolean {
        val socket = webSocket ?: return false
        if (!_isConnected.value) return false
        val deferred = CompletableDeferred<Boolean>()
        renewalCompletable = deferred
        socket.send(buildJsonObject {
            put("type", "auth_request")
            put("device_id", appKeyStore.appKeyId())
            // 带上当前 token：服务端据此判断是否早续。
            put("token", _token.value ?: "")
            put("timestamp", System.currentTimeMillis())
        }.toString())
        // 别把一次续期等成过期：最多等到 token 到期前 1 秒。
        val remaining = if (tokenExpiresAtElapsed > 0) {
            tokenExpiresAtElapsed - SystemClock.elapsedRealtime() - RENEW_AWAIT_MARGIN_MS
        } else {
            RENEW_TIMEOUT_MS
        }
        val timeout = remaining.coerceIn(RENEW_MIN_AWAIT_MS, RENEW_TIMEOUT_MS)
        val renewed = withTimeoutOrNull(timeout) { deferred.await() } ?: false
        renewalCompletable = null
        return renewed
    }

    private fun scheduleTokenExpiry() {
        expiryJob?.cancel()
        expiryJob = null
        val remaining = tokenExpiresAtElapsed - SystemClock.elapsedRealtime()
        if (remaining <= 0) return
        // 留 1.5 秒余量：服务端看门狗一到 exp 就 1008 断连并停 policy，
        // 必须抢在它前面把 invalid 报给上层，才能触发重连。
        val delayMs = (remaining - TOKEN_EXPIRY_MARGIN_MS).coerceAtLeast(0L)
        expiryJob = scope.launch {
            delay(delayMs)
            if (_isTokenValid.value
                && SystemClock.elapsedRealtime() >= tokenExpiresAtElapsed - TOKEN_EXPIRY_MARGIN_MS) {
                Log.w(TAG, "Token near expiry after failed renewal")
                _isTokenValid.value = false
            }
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(minOf(config.auth.heartbeatIntervalMs, 500L))
                if (!hasControlLease) break
                webSocket?.send(buildJsonObject {
                    put("type", "heartbeat")
                    put("timestamp", System.currentTimeMillis())
                }.toString())
                if (heartbeatClock.isTimedOut(SystemClock.elapsedRealtime())) {
                    Log.w(TAG, "Heartbeat timeout")
                    failSession()
                    break
                }
            }
        }
    }

    private fun Envelope.toWire(): ByteString = toByteArray().toByteString()
}
