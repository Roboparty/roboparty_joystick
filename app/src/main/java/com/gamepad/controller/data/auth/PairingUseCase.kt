// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import android.content.Context
import android.os.Build
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.settings.EndpointStore
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.data.virtual.VirtualVerifyResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** 配对错误码分类：颜色/配对码可重试，其余会结束当前会话需清理本地状态。 */
object PairFailureCodes {
    val TERMINAL: Set<String> = setOf(
        "PAIR_SESSION_EXPIRED",
        "PAIR_SESSION_INVALID",
        "PAIR_SESSION_MISMATCH",
        "PAIR_BLOCKED",
        "PAIR_CODE_LOCKED",
        "PAIR_COLOR_LOCKED",
        "PAIR_METHOD_UNSUPPORTED",
        "PAIR_COLOR_UNAVAILABLE"
    )

    /** 把剩余秒数格式化为便于现场阅读的“X小时Y分Z秒”。 */
    fun formatRemaining(seconds: Long): String {
        val total = seconds.coerceAtLeast(0L)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return when {
            hours > 0 -> "${hours}小时${minutes}分${secs}秒"
            minutes > 0 -> "${minutes}分${secs}秒"
            else -> "${secs}秒"
        }
    }
}

/** 配对业务失败：保留服务端错误码、封禁剩余时间与剩余尝试次数。 */
class PairingFailure(
    val code: String,
    baseMessage: String,
    val remainingSeconds: Long? = null,
    val blockedUntil: Double? = null,
    val remainingAttempts: Int? = null
) : IllegalStateException(
    if (code.isNotBlank()) "$baseMessage ($code)" else baseMessage
)

internal interface PairingKeyAccess {
    fun ensurePublicKeyBase64(): String
    fun appKeyId(): String
    fun setAppKeyId(value: String)
    fun signBase64(message: String): String
}

private class AppKeyAccess(private val store: AppKeyStore) : PairingKeyAccess {
    override fun ensurePublicKeyBase64(): String = store.ensurePublicKeyBase64()
    override fun appKeyId(): String = store.appKeyId()
    override fun setAppKeyId(value: String) = store.setAppKeyId(value)
    override fun signBase64(message: String): String = store.signBase64(message)
}

internal interface PairingEndpointAccess {
    val serverHost: String
    val serverPort: Int
    fun setServerHost(value: String?)
    fun setServerPort(value: Int?)
}

private class EndpointAccess(private val endpoints: EndpointStore) : PairingEndpointAccess {
    override val serverHost: String get() = endpoints.serverHost
    override val serverPort: Int get() = endpoints.serverPort
    override fun setServerHost(value: String?) = endpoints.setServerHost(value)
    override fun setServerPort(value: Int?) = endpoints.setServerPort(value)
}

/**
 * 掌机发起的 6 位码 / 灯色序列配对用例。
 *
 * 界面和 `pair` 命令都走这里：公钥在 Android Keystore 里，配对请求必须由
 * 本进程发出，脚本无法代劳。目标地址取 [EndpointStore]，与界面配置共用一份。
 * 配对成功后自动保存服务端返回的 TLS pin、设备身份和 appKeyId。
 */
@Singleton
class PairingUseCase internal constructor(
    private val keys: PairingKeyAccess,
    private val bindingStore: RobotBindingStore,
    private val endpoints: PairingEndpointAccess,
    private val client: PairingClient,
    private val aboutClient: RobotAboutClient,
    private val trustClient: RobotTrustClient,
    private val deviceName: String,
    private val identityProbe: suspend (String, Int, String) -> Boolean,
    private val virtualRobots: VirtualRobotManager? = null
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        endpoints: EndpointStore,
        config: ConnectionConfig,
        virtualRobots: VirtualRobotManager
    ) : this(
        keys = AppKeyAccess(AppKeyStore(context)),
        bindingStore = RobotBindingStore(context),
        endpoints = EndpointAccess(endpoints),
        client = PairingClient(config.auth.timeoutMs.toInt()),
        aboutClient = RobotAboutClient(config.auth.timeoutMs.toInt(), virtualRobots),
        trustClient = RobotTrustClient(config.auth.timeoutMs.toInt()),
        deviceName = Build.MODEL,
        identityProbe = { host, port, pin ->
            try {
                IdentityClient(config.auth.timeoutMs.toInt()).fetch(host, port, pin)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        },
        virtualRobots = virtualRobots
    )

    internal constructor(
        keys: PairingKeyAccess,
        bindingStore: RobotBindingStore,
        endpoints: PairingEndpointAccess,
        client: PairingClient,
        deviceName: String,
        identityProbe: suspend (String, Int, String) -> Boolean = { host, port, pin ->
            try {
                IdentityClient().fetch(host, port, pin)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        },
        virtualRobots: VirtualRobotManager? = null
    ) : this(
        keys = keys,
        bindingStore = bindingStore,
        endpoints = endpoints,
        client = client,
        aboutClient = RobotAboutClient(5000, virtualRobots),
        trustClient = RobotTrustClient(),
        deviceName = deviceName,
        identityProbe = identityProbe,
        virtualRobots = virtualRobots
    )

    data class Session(
        val sessionId: String,
        val method: String,
        val expiresAt: Long,
        val ttl: Int,
        val timing: PairTiming = PairTiming()
    )

    data class Outcome(
        val serial: String,
        val softwareSn: String,
        val appKeyId: String,
        val replaced: Int,
        val tlsSpkiSha256: String,
        val host: String,
        val port: Int
    )

    /** 当前本机 App 密钥标识（用于信任列表区分“本机”）。 */
    fun appKeyId(): String = keys.appKeyId()

    /** 本机已配对机器人列表；每台各自保存 host/port/TLS pin。 */
    fun bindings(): List<RobotBindingStore.Binding> = bindingStore.loadAll()

    fun activeBinding(): RobotBindingStore.Binding? = bindingStore.load()

    fun findBinding(ref: String): RobotBindingStore.Binding? = bindingStore.find(ref)

    /** 切换当前机器人，并把配对/控制/控制台地址切到该机器人的 host:port。 */
    fun selectBinding(ref: String): RobotBindingStore.Binding? {
        val binding = bindingStore.select(ref) ?: return null
        endpoints.setServerHost(binding.host)
        endpoints.setServerPort(binding.port)
        return binding
    }

    /**
     * 检查当前（或指定）地址上的机器人是否已有本机信任绑定。
     *
     * 用每条绑定保存的 TLS SPKI pin 读取 `/identity`，成功即证明该机器人
     * 就是绑定过的设备；优先匹配当前 host:port，其次最新绑定。用于 AP 连接
     * 后决定直接连接还是进入 T-03c 配对。
     */
    suspend fun probeTrustedBinding(
        host: String,
        port: Int
    ): RobotBindingStore.Binding? {
        if (host.isBlank() || port <= 0) return null
        if (VirtualTargets.isVirtualHost(host)) {
            return bindingStore.loadAll().firstOrNull {
                it.host == host && (port <= 0 || it.port == port) && it.virtualId.isNotBlank()
            }
        }
        val ordered = bindingStore.loadAll()
            .filter { it.tlsSpkiSha256.isNotBlank() }
            .sortedWith(
                compareByDescending<RobotBindingStore.Binding> {
                    it.host == host && it.port == port
                }.thenByDescending { it.boundAt }
            )
        for (binding in ordered) {
            if (identityProbe(host, port, binding.tlsSpkiSha256)) return binding
        }
        return null
    }

    /** 选用已探测到的信任绑定，并让配对/控制地址指向当前实际可达地址。 */
    fun activateBinding(
        binding: RobotBindingStore.Binding,
        host: String = binding.host,
        port: Int = binding.port
    ): RobotBindingStore.Binding? {
        val selected = bindingStore.select(RobotBindingStore.bindingKey(binding)) ?: return null
        endpoints.setServerHost(host.takeIf { it.isNotBlank() } ?: selected.host)
        endpoints.setServerPort(port.takeIf { it > 0 } ?: selected.port)
        return selected
    }

    /** 仅解除本机某台机器人的绑定，不清除 App 密钥，不影响其他机器人。 */
    fun removeBinding(ref: String): Boolean {
        val removed = bindingStore.remove(ref)
        bindingStore.load()?.let {
            endpoints.setServerHost(it.host)
            endpoints.setServerPort(it.port)
        }
        return removed
    }

    /** 读取当前（或指定）机器人上的已配对设备列表。 */
    suspend fun listPairedDevices(
        target: RobotBindingStore.Binding? = bindingStore.load()
    ): List<PairedApp> {
        val binding = target ?: throw IllegalStateException("当前没有已绑定机器人")
        if (VirtualTargets.isVirtualHost(binding.host)) {
            return listOf(
                PairedApp(
                    appKeyId = keys.appKeyId().ifBlank { VIRTUAL_APP_KEY_ID },
                    deviceName = deviceName,
                    scopes = listOf("read", "control"),
                    createdAt = ""
                )
            )
        }
        val appKeyId = keys.appKeyId()
        if (appKeyId.isBlank()) throw IllegalStateException("尚未配对：缺少本机 App 密钥")
        try {
            val token = trustClient.authenticate(
                binding.host, binding.port, binding.tlsSpkiSha256, appKeyId
            ) { message -> keys.signBase64(message) }
            return trustClient.listApps(
                binding.host, binding.port, binding.tlsSpkiSha256, token
            )
        } catch (e: RobotTrustException) {
            throw mapTrustError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
    }

    /** 吊销当前（或指定）机器人上的一台已配对设备；返回更新后的设备记录。 */
    suspend fun revokePairedDevice(
        appKeyId: String,
        target: RobotBindingStore.Binding? = bindingStore.load()
    ): PairedApp? {
        val binding = target ?: throw IllegalStateException("当前没有已绑定机器人")
        if (VirtualTargets.isVirtualHost(binding.host)) {
            return PairedApp(
                appKeyId = appKeyId.trim(),
                deviceName = deviceName,
                scopes = listOf("read", "control"),
                createdAt = "",
                revoked = true,
                revokedAt = "",
                revokedReason = "virtual"
            )
        }
        val ownKeyId = keys.appKeyId()
        if (ownKeyId.isBlank()) throw IllegalStateException("尚未配对：缺少本机 App 密钥")
        val keyId = appKeyId.trim()
        if (keyId.isBlank()) throw IllegalArgumentException("appKeyId 不能为空")
        try {
            val token = trustClient.authenticate(
                binding.host, binding.port, binding.tlsSpkiSha256, ownKeyId
            ) { message -> keys.signBase64(message) }
            val result = trustClient.revokeApp(
                binding.host, binding.port, binding.tlsSpkiSha256, token, keyId
            )
            if (!result.ok) throw IllegalStateException("机器人未确认吊销设备")
            return result.app
        } catch (e: RobotTrustException) {
            throw mapTrustError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
    }

    private fun mapTrustError(e: RobotTrustException): IllegalStateException {
        val message = when (e.code) {
            "UNAUTHORIZED", "AUTH_CHALLENGE_REQUIRED", "AUTH_CHALLENGE_EXPIRED",
            "INVALID_SIGNATURE" -> "机器人拒绝认证：当前 App 密钥未配对或已被吊销"
            "FORBIDDEN" -> "当前 App 密钥权限不足，无法管理已配对设备"
            "PAIR_APP_NOT_FOUND" -> "机器人上未找到该已配对设备"
            else -> "已配对设备操作失败: ${e.message}"
        }
        return PairingFailure(e.code, message)
    }

    /** 探测机器人是否声明灯色配对能力（无灯板/旧固件回退 6 位码）。 */
    suspend fun supportsColorPairing(): Boolean =
        supportsColorPairing(endpoints.serverHost, endpoints.serverPort)

    suspend fun supportsColorPairing(host: String, port: Int): Boolean {
        if (host.isBlank() || port <= 0) return false
        if (VirtualTargets.isVirtualHost(host)) return virtualRobots?.get(VirtualTargets.idFromHost(host).orEmpty()) != null
        return try {
            aboutClient.fetchPublic(host, port).features.contains("pair-color-v1")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** 在掌机发起 6 位配对码会话；机器人随后只把 6 位码打印到服务日志。 */
    suspend fun startCodePairing(): Session = startSession("code")

    /** 发起灯色序列会话；机器人接管灯板并显示 4 次颜色，序列本身不返回给 App。 */
    suspend fun startColorPairing(): Session = startSession("color")

    private suspend fun startSession(method: String): Session {
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        if (VirtualTargets.isVirtualHost(host)) {
            val manager = virtualRobots
                ?: throw IllegalStateException("虚拟机器人后端不可用")
            val session = manager.startSession(host, method)
                ?: throw IllegalStateException("未知的虚拟机器人")
            return Session(
                sessionId = session.sessionId,
                method = session.method,
                expiresAt = session.expiresAt,
                ttl = session.ttl,
                timing = manager.replayTiming()
            )
        }
        val result = try {
            client.startSession(
                host,
                port,
                keys.ensurePublicKeyBase64(),
                deviceName,
                method
            )
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
        if (result.sessionId.isBlank()) {
            throw IllegalStateException("机器人未返回配对会话")
        }
        return Session(
            sessionId = result.sessionId,
            method = result.method,
            expiresAt = result.expiresAt,
            ttl = result.ttl,
            timing = result.timing
        )
    }

    /** 提交 6 位配对码；成功时校验设备签名并自动保存 TLS pin/绑定。 */
    suspend fun submitCode(sessionId: String, rawCode: String): Outcome {
        val code = PairingCode.normalize(rawCode)
            ?: throw IllegalArgumentException("请输入 6 位数字配对码")
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        if (VirtualTargets.isVirtualHost(host)) {
            val manager = virtualRobots ?: throw IllegalStateException("虚拟机器人后端不可用")
            val verified = manager.verifyCode(host, sessionId, code)
            return completeVirtualVerification(verified, port)
        }
        val result = try {
            client.verifyCode(
                host,
                port,
                sessionId,
                code,
                keys.ensurePublicKeyBase64(),
                deviceName
            )
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
        return completeVerification(result, host, port)
    }

    /** 提交按顺序选择的 4 次颜色；成功时同样校验身份并自动保存 TLS pin/绑定。 */
    suspend fun submitColors(sessionId: String, colors: List<String>): Outcome {
        val normalized = PairingColors.normalizeSequence(colors)
            ?: throw IllegalArgumentException("请按顺序选择 4 次颜色")
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        if (VirtualTargets.isVirtualHost(host)) {
            val manager = virtualRobots ?: throw IllegalStateException("虚拟机器人后端不可用")
            val verified = manager.verifyColors(host, sessionId, normalized)
            return completeVirtualVerification(verified, port)
        }
        val result = try {
            client.verifyColors(
                host,
                port,
                sessionId,
                normalized,
                keys.ensurePublicKeyBase64(),
                deviceName
            )
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
        return completeVerification(result, host, port)
    }

    /** 请求机器人灯板再次显示同一 4 色序列（不会泄露序列内容）。 */
    suspend fun replayColor(sessionId: String): PairTiming {
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        if (VirtualTargets.isVirtualHost(host)) {
            val manager = virtualRobots ?: throw IllegalStateException("虚拟机器人后端不可用")
            if (manager.profileForHost(host) == null) throw IllegalStateException("未知的虚拟机器人")
            return manager.replayTiming()
        }
        val result = try {
            client.replay(host, port, sessionId, keys.ensurePublicKeyBase64())
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
        if (!result.ok) {
            throw IllegalStateException("机器人未确认重播")
        }
        return result.timing
    }

    /** 取消当前配对会话，机器人据此停止灯控并恢复开机默认灯色。 */
    suspend fun cancelPairing(sessionId: String) {
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        if (VirtualTargets.isVirtualHost(host)) {
            virtualRobots?.cancelPairing(host)
            return
        }
        val result = try {
            client.cancel(host, port, sessionId, keys.ensurePublicKeyBase64())
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
        if (!result.ok) {
            throw IllegalStateException("机器人未确认取消配对")
        }
    }

    private fun completeVirtualVerification(
        verified: VirtualVerifyResult,
        port: Int
    ): Outcome {
        when (verified) {
            is VirtualVerifyResult.Failure -> {
                val suffix = verified.remainingAttempts
                    ?.takeIf { it > 0 }
                    ?.let { "，剩余 $it 次尝试" }
                    .orEmpty()
                val message = when (verified.code) {
                    "PAIR_CODE_INVALID" -> "配对码错误，请检查后重试$suffix"
                    "PAIR_COLOR_INVALID" -> "颜色序列错误，请重新查看虚拟配对提示后再试$suffix"
                    "PAIR_SESSION_MISMATCH" -> "配对会话与当前虚拟机器人不匹配，请重新发起配对"
                    else -> "虚拟配对失败"
                }
                throw PairingFailure(
                    code = verified.code,
                    baseMessage = message,
                    remainingAttempts = verified.remainingAttempts
                )
            }
            is VirtualVerifyResult.Ok -> {
                val profile = verified.profile
                val virtualId = profile.id
                val canonicalHost = VirtualTargets.host(virtualId)
                val targetPort = port.takeIf { it > 0 } ?: RobotBindingStore.DEFAULT_PORT
                val appKeyId = keys.appKeyId().ifBlank { VIRTUAL_APP_KEY_ID }
                if (keys.appKeyId().isBlank()) keys.setAppKeyId(appKeyId)
                bindingStore.savePairing(
                    serial = VirtualTargets.serial(virtualId),
                    machineId = VirtualTargets.machineId(virtualId),
                    deviceSpkiSha256 = VirtualTargets.deviceSpki(virtualId),
                    tlsSpkiSha256 = VirtualTargets.tlsSpki(virtualId),
                    host = canonicalHost,
                    port = targetPort,
                    softwareSn = VirtualTargets.softwareSn(virtualId),
                    hostname = VirtualTargets.displayName(profile.name),
                    model = profile.model,
                    virtualId = virtualId
                )
                endpoints.setServerHost(canonicalHost)
                endpoints.setServerPort(targetPort)
                return Outcome(
                    serial = VirtualTargets.serial(virtualId),
                    softwareSn = VirtualTargets.softwareSn(virtualId),
                    appKeyId = appKeyId,
                    replaced = 0,
                    tlsSpkiSha256 = VirtualTargets.tlsSpki(virtualId),
                    host = canonicalHost,
                    port = targetPort
                )
            }
        }
    }

    private fun completeVerification(result: PairResult, host: String, port: Int): Outcome {
        if (!result.ok || result.appKeyId.isBlank()) {
            throw IllegalStateException("机器人拒绝配对")
        }
        val rawIdentity = result.identity
            ?: throw IllegalStateException("配对响应缺少设备身份负载")
        val identity = try {
            PairingIdentityVerifier.verify(rawIdentity)
        } catch (e: Exception) {
            throw IllegalStateException("配对负载校验失败: ${e.message}", e)
        }
        keys.setAppKeyId(result.appKeyId)
        bindingStore.savePairing(
            serial = identity.serial,
            machineId = identity.machineId,
            deviceSpkiSha256 = identity.deviceSpkiSha256,
            tlsSpkiSha256 = identity.tlsSpkiSha256,
            host = host,
            port = port,
            softwareSn = identity.softwareSn
        )
        endpoints.setServerHost(host)
        endpoints.setServerPort(port)
        return Outcome(
            serial = identity.serial,
            softwareSn = identity.softwareSn,
            appKeyId = result.appKeyId,
            replaced = result.replaced.size,
            tlsSpkiSha256 = identity.tlsSpkiSha256,
            host = host,
            port = port
        )
    }

    private companion object {
        const val VIRTUAL_APP_KEY_ID = "virtual-app-key"
    }

    private fun mapPairingError(e: PairingException): PairingFailure {
        val remainingSuffix = e.remainingAttempts
            ?.takeIf { it > 0 }
            ?.let { "，剩余 $it 次尝试" }
            .orEmpty()
        val message = when (e.code) {
            "PAIR_BLOCKED" -> {
                val remaining = e.remainingSeconds
                if (remaining != null && remaining > 0) {
                    "该设备公钥已被禁止配对，封禁剩余时间 ${PairFailureCodes.formatRemaining(remaining)}"
                } else {
                    "该设备公钥已被禁止配对，请稍后再试"
                }
            }
            "PAIR_CODE_INVALID" -> "配对码错误，请检查后重试$remainingSuffix"
            "PAIR_CODE_LOCKED" -> "尝试次数过多，请重新发起配对"
            "PAIR_COLOR_INVALID" ->
                "颜色序列错误，请重新观察灯板（可点“重播”）后再试$remainingSuffix"
            "PAIR_COLOR_LOCKED" -> "颜色错误次数过多，配对已结束，请重新发起配对"
            "PAIR_COLOR_UNAVAILABLE" -> "机器人灯板不可用"
            "PAIR_SESSION_EXPIRED", "PAIR_SESSION_INVALID" ->
                "配对会话已过期或失效，请重新发起配对"
            "PAIR_SESSION_MISMATCH" -> "配对会话与当前设备不匹配，请重新发起配对"
            "PAIR_SESSION_ACTIVE" -> "已有其他设备正在配对，请稍后重试"
            "PAIR_BUSY_CONTROLLING" ->
                "上一个掌机正在操控机器人，请先在上一个掌机上手动取消操控或断连后再配对"
            "PAIR_METHOD_UNSUPPORTED" -> "机器人不支持该配对方式"
            "INVALID_PUBLIC_KEY" -> "App 公钥无效"
            else -> e.message?.takeIf { it.isNotBlank() } ?: "配对失败"
        }
        return PairingFailure(
            e.code,
            message,
            e.remainingSeconds,
            e.blockedUntil,
            e.remainingAttempts
        )
    }
}
