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
import com.gamepad.controller.domain.service.ControlChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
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
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager

/**
 * JSON over WebSocket 控制通道（/ws-json），支持 WSS + SPKI pin。
 *
 * 认证：App 私钥（Keystore, EC P-256）对 `<appKeyId>:<challenge>` 做
 * SHA256withECDSA；服务端验签后下发 JWT。传输安全完全交给 TLS，不手搓加密。
 */
class WssJsonControlChannel(
    private val context: Context,
    private val config: ConnectionConfig
) : ControlChannel {

    companion object {
        private const val TAG = "WssJsonControl"
        private const val RENEW_TIMEOUT_MS = 10_000L
        private const val RENEW_RETRY_BASE_MS = 5_000L
        private const val RENEW_RETRY_MAX_MS = 60_000L
        private const val RENEW_STOP_BEFORE_EXP_MS = 2_000L   // 到期前停止重试
        private const val RENEW_MIN_DELAY_MS = 1_000L        // 续期排期下界
        private const val RENEW_AWAIT_MARGIN_MS = 1_000L     // 等响应最多到到期前 1s
        private const val RENEW_MIN_AWAIT_MS = 500L
        private const val TOKEN_EXPIRY_MARGIN_MS = 1_500L    // 比停止重试晚，留给最后一搏
    }

    /** 遥控期间抑制 WiFi 省电：PS/DTIM 唤醒会把上行命令拖到 40~100ms。 */
    private var wifiLock: WifiManager.WifiLock? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; isLenient = true }
    private val appKeyStore = AppKeyStore(context)
    private val bindingStore = RobotBindingStore(context)
    private val identityClient = IdentityClient(config.auth.timeoutMs.toInt())

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    override val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()
    private val _token = MutableStateFlow<String?>(null)
    override val token: StateFlow<String?> = _token.asStateFlow()
    private val _isTokenValid = MutableStateFlow(false)
    override val isTokenValid: StateFlow<Boolean> = _isTokenValid.asStateFlow()
    private val _pendingPairing = MutableStateFlow<DeviceIdentity?>(null)
    override val pendingPairing: StateFlow<DeviceIdentity?> = _pendingPairing.asStateFlow()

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
    @Volatile private var hasControlLease = false
    @Volatile private var leaseRequested = false
    private var stopCompletable = CompletableDeferred<Boolean>()
    private var clearCompletable = CompletableDeferred<Boolean>()
    private var heartbeatJob: Job? = null
    private var renewalJob: Job? = null
    private var expiryJob: Job? = null
    @Volatile private var tokenTtlMs = 0L
    @Volatile private var renewalSupported = false
    @Volatile private var renewalCompletable: CompletableDeferred<Boolean>? = null
    @Volatile private var lastHeartbeatElapsed = 0L

    var onBatteryDataReceived: ((BatteryData) -> Unit)? = null
    var onImuDataReceived: ((ImuData) -> Unit)? = null
    var onMotorDataReceived: ((MotorStatusResponse) -> Unit)? = null
    var onSkillActionAckReceived: ((String) -> Unit)? = null
    var onSkillActionAckCompleted: ((String, String, Long) -> Unit)? = null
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
        userDisconnectRequested = false
        cleanup()
        targetHost = host
        targetPort = port
        _connectionStatus.value = ConnectionStatus.CONNECTING
        try {
            verifyRobotIdentity(host, port)
            val appKeyId = appKeyStore.appKeyId()
            if (appKeyId.isBlank()) {
                throw IllegalStateException("尚未配对：请在设置→授权与绑定中粘贴配对 URI")
            }
            client = buildClient()
            val url = "wss://$host:$port/ws-json"
            authCompletable = CompletableDeferred()
            leaseCompletable = CompletableDeferred()
            webSocket = client?.newWebSocket(Request.Builder().url(url).build(), listener)
            val authenticated = withTimeoutOrNull(config.auth.timeoutMs.toLong() * 3) {
                authCompletable.await()
            } ?: false
            if (!authenticated) {
                throw IllegalStateException("WSS 认证失败（可能已被新设备替换或凭据已撤销）")
            }
            _connectionStatus.value = ConnectionStatus.CONNECTED
            _isConnected.value = true
            scheduleTokenRenewal()
            acquireWifiLock()
            Log.i(TAG, "Connected (control lease deferred): $url")
        } catch (e: Exception) {
            Log.e(TAG, "Connect failed: ${e.message}", e)
            _connectionStatus.value = ConnectionStatus.FAILED
            cleanup()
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
        hasControlLease = false
        leaseRequested = false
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
        webSocket?.close(1000, "client disconnect")
        webSocket = null
        client = null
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
        if (!hasControlLease) {
            requestLease()
            return
        }
        socket.send(json.encodeToString(packet.copy(token = _token.value ?: "")))
    }

    private fun requestLease() {
        if (leaseRequested || hasControlLease) return
        leaseRequested = true
        scope.launch {
            try {
                ensureLease()
            } finally {
                leaseRequested = false
            }
        }
    }

    private suspend fun ensureLease(): Boolean {
        val socket = webSocket ?: return false
        if (hasControlLease) return true
        if (!_isConnected.value) return false
        leaseCompletable = CompletableDeferred()
        socket.send(buildJsonObject {
            put("type", "lease.acquire")
            put("token", _token.value ?: "")
        }.toString())
        val acquired = withTimeoutOrNull(config.auth.timeoutMs) { leaseCompletable.await() } ?: false
        if (acquired && hasControlLease) {
            startHeartbeat()
            return true
        }
        return false
    }

    override suspend fun sendEstop(): Boolean {
        val socket = webSocket ?: return false
        stopCompletable = CompletableDeferred()
        val requestId = "joy-${System.currentTimeMillis()}"
        socket.send(buildJsonObject {
            put("type", "stop")
            put("status", "request")
            put("request_id", requestId)
            put("token", _token.value ?: "")
            put("timestamp", System.currentTimeMillis())
        }.toString())
        val stopped = withTimeoutOrNull(config.auth.timeoutMs.toLong() * 3) {
            stopCompletable.await()
        } ?: false
        if (stopped) hasControlLease = false
        return stopped
    }

    override suspend fun clearEstop(): Boolean {
        val socket = webSocket ?: return false
        clearCompletable = CompletableDeferred()
        socket.send(buildJsonObject {
            put("type", "stop")
            put("status", "clear")
            put("token", _token.value ?: "")
            put("timestamp", System.currentTimeMillis())
        }.toString())
        val cleared = withTimeoutOrNull(config.auth.timeoutMs) { clearCompletable.await() } ?: false
        if (!cleared) return false

        leaseCompletable = CompletableDeferred()
        socket.send(buildJsonObject {
            put("type", "lease.acquire")
            put("token", _token.value ?: "")
        }.toString())
        val acquired = withTimeoutOrNull(config.auth.timeoutMs) { leaseCompletable.await() } ?: false
        if (acquired && hasControlLease) {
            lastHeartbeatElapsed = SystemClock.elapsedRealtime()
            startHeartbeat()
        }
        return acquired && hasControlLease
    }

    override fun sendJson(json: String) {
        if (!_isConnected.value) return
        if (!hasControlLease) {
            requestLease()
            return
        }
        webSocket?.send(json)
    }

    override fun confirmPairing(): Boolean {
        // v2 bindings are created only from a pairing URI (settings screen).
        _pendingPairing.value = null
        return false
    }

    override fun rejectPairing() {
        _pendingPairing.value = null
    }

    override fun destroy() {
        disconnect()
    }

    // ==================== 身份与绑定 ====================

    private suspend fun verifyRobotIdentity(host: String, port: Int): DeviceIdentity {
        val binding = bindingStore.load()
            ?: throw IllegalStateException("未完成安全配对：请在设置中粘贴配对 URI")
        if (binding.tlsSpkiSha256.isBlank()) {
            throw IllegalStateException("绑定缺少 TLS SPKI pin：请重新配对")
        }
        targetTlsPin = binding.tlsSpkiSha256
        val identity = try {
            identityClient.fetch(host, port, targetTlsPin)
        } catch (e: Exception) {
            throw IllegalStateException("无法在 pin 下读取机器人身份: ${e.message}")
        }
        if (identity.protocolVersion < 2 || "pair-pin-v2" !in identity.features) {
            throw IllegalStateException("机器人协议版本过旧，需要 v2 配对协议")
        }
        if (identity.tlsEnabled != true) {
            throw IllegalStateException("机器人未启用 TLS，拒绝非认证连接")
        }
        if (identity.tlsSpkiSha256.orEmpty() != binding.tlsSpkiSha256) {
            throw IllegalStateException("机器人 TLS 证书已变化；请重新配对")
        }
        val serial = identity.serial.trim()
        if (binding.serial.isNotEmpty() && serial.isNotEmpty() && binding.serial != serial) {
            throw IllegalStateException(
                "机器人 SN 已变化：${binding.serial} → $serial；请在设置中清除绑定后重新配对"
            )
        }
        val spki = identity.spkiSha256.orEmpty()
        if (binding.spkiSha256.isNotEmpty() && spki.isNotEmpty() && binding.spkiSha256 != spki) {
            throw IllegalStateException("机器人设备密钥已变化；请重新配对")
        }
        return identity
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
            if (webSocket !== this@WssJsonControlChannel.webSocket) return
            try {
                handleMessage(text)
            } catch (e: Exception) {
                Log.w(TAG, "Bad server message: ${e.message}")
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket !== this@WssJsonControlChannel.webSocket) return
            Log.w(TAG, "WebSocket failure: ${t.message}")
            failSession()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket !== this@WssJsonControlChannel.webSocket) return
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

    private fun handleMessage(text: String) {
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
                    renewalSupported = runCatching {
                        obj["features"]?.jsonArray?.any {
                            it.jsonPrimitive.contentOrNull == "token-renew-v2"
                        }
                    }.getOrNull() ?: false
                    _isTokenValid.value = true
                    lastHeartbeatElapsed = SystemClock.elapsedRealtime()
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
            "battery" -> onBatteryDataReceived?.invoke(json.decodeFromString<BatteryData>(text))
            "imu" -> onImuDataReceived?.invoke(json.decodeFromString<ImuData>(text))
            "motors" -> onMotorDataReceived?.invoke(json.decodeFromString<MotorStatusResponse>(text))
            "heartbeat" -> lastHeartbeatElapsed = SystemClock.elapsedRealtime()
            "lease" -> {
                val status = obj["status"]?.jsonPrimitive?.content
                if (status == "acquired") {
                    hasControlLease = true
                    if (!leaseCompletable.isCompleted) leaseCompletable.complete(true)
                } else if (status != "renewed" && status != "active") {
                    failSession()
                }
            }
            "stop" -> when (obj["status"]?.jsonPrimitive?.content) {
                "stopped" -> if (!stopCompletable.isCompleted) stopCompletable.complete(true)
                "failed" -> if (!stopCompletable.isCompleted) stopCompletable.complete(false)
                "cleared" -> if (!clearCompletable.isCompleted) clearCompletable.complete(true)
            }
            "skill_action_ack_received" -> {
                obj["request_id"]?.jsonPrimitive?.content?.let { onSkillActionAckReceived?.invoke(it) }
            }
            "skill_action_ack_completed" -> {
                val id = obj["request_id"]?.jsonPrimitive?.content ?: return
                val status = obj["status"]?.jsonPrimitive?.content ?: "completed"
                val elapsed = obj["execution_time_ms"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                onSkillActionAckCompleted?.invoke(id, status, elapsed)
            }
            "error" -> {
                Log.w(TAG, "server error: ${obj["message"]?.jsonPrimitive?.content}")
                if (!leaseCompletable.isCompleted) leaseCompletable.complete(false)
                failSession()
            }
        }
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
                    put("token", _token.value ?: "")
                    put("timestamp", System.currentTimeMillis())
                }.toString())
                if (lastHeartbeatElapsed > 0
                    && SystemClock.elapsedRealtime() - lastHeartbeatElapsed > config.auth.heartbeatTimeoutMs) {
                    Log.w(TAG, "Heartbeat timeout")
                    failSession()
                    break
                }
            }
        }
    }
}
