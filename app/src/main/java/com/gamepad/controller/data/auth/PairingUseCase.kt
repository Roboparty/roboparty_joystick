// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import android.content.Context
import android.os.Build
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.settings.EndpointStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 掌机发起的 6 位码配对用例。
 *
 * 界面和 `pair` 命令都走这里：公钥在 Android Keystore 里，配对请求必须由
 * 本进程发出，脚本无法代劳。目标地址取 [EndpointStore]，与界面配置共用一份。
 * 配对成功后自动保存服务端返回的 TLS pin、设备身份和 appKeyId。
 */
@Singleton
class PairingUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val endpoints: EndpointStore,
    private val config: ConnectionConfig
) {

    data class Session(
        val sessionId: String,
        val method: String,
        val expiresAt: Long,
        val ttl: Int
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

    private val appKeyStore = AppKeyStore(context)
    private val bindingStore = RobotBindingStore(context)
    private val client = PairingClient(config.auth.timeoutMs.toInt())

    /** 在掌机发起 6 位配对码会话；机器人随后只把 6 位码打印到服务日志。 */
    suspend fun startCodePairing(): Session {
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        val result = try {
            client.startSession(
                host,
                port,
                appKeyStore.ensurePublicKeyBase64(),
                Build.MODEL,
                "code"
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
            ttl = result.ttl
        )
    }

    /** 提交 6 位配对码；成功时校验设备签名并自动保存 TLS pin/绑定。 */
    suspend fun submitCode(sessionId: String, rawCode: String): Outcome {
        val code = PairingCode.normalize(rawCode)
            ?: throw IllegalArgumentException("请输入 6 位数字配对码")
        val host = endpoints.serverHost
        val port = endpoints.serverPort
        val result = try {
            client.verifyCode(
                host,
                port,
                sessionId,
                code,
                appKeyStore.ensurePublicKeyBase64(),
                Build.MODEL
            )
        } catch (e: PairingException) {
            throw mapPairingError(e)
        } catch (e: IOException) {
            throw IllegalStateException("无法连接机器人: ${e.message}", e)
        }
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
        appKeyStore.setAppKeyId(result.appKeyId)
        bindingStore.savePairing(
            serial = identity.serial,
            machineId = identity.machineId,
            deviceSpkiSha256 = identity.deviceSpkiSha256,
            tlsSpkiSha256 = identity.tlsSpkiSha256,
            host = host,
            softwareSn = identity.softwareSn
        )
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

    private fun mapPairingError(e: PairingException): IllegalStateException {
        val message = when (e.code) {
            "PAIR_CODE_INVALID" -> "配对码错误，请检查后重试"
            "PAIR_CODE_LOCKED" -> "尝试次数过多，请重新发起配对"
            "PAIR_SESSION_EXPIRED", "PAIR_SESSION_INVALID" ->
                "配对会话已过期或失效，请重新发起配对"
            "PAIR_SESSION_MISMATCH" -> "配对会话与当前设备不匹配，请重新发起配对"
            "PAIR_SESSION_ACTIVE" -> "已有其他设备正在配对，请稍后重试"
            "PAIR_METHOD_UNSUPPORTED" -> "机器人不支持该配对方式"
            "INVALID_PUBLIC_KEY" -> "App 公钥无效"
            else -> e.message?.takeIf { it.isNotBlank() } ?: "配对失败"
        }
        val suffix = if (e.code.isNotBlank()) " (${e.code})" else ""
        return IllegalStateException(message + suffix, e)
    }
}
