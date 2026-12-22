// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

@Serializable
private data class PairStartRequest(
    val appPublicKey: String,
    val deviceName: String,
    val method: String = "code"
)

@Serializable
data class PairTiming(
    @SerialName("prepareS") val prepareS: Double = 3.0,
    @SerialName("onS") val onS: Double = 1.5,
    @SerialName("gapS") val gapS: Double = 0.5,
    @SerialName("count") val count: Int = 4
)

@Serializable
data class PairStartSession(
    val sessionId: String = "",
    val method: String = "code",
    val expiresAt: Long = 0L,
    val ttl: Int = 0,
    val timing: PairTiming = PairTiming()
)

@Serializable
private data class PairVerifyRequest(
    val sessionId: String,
    val code: String,
    val appPublicKey: String,
    val deviceName: String
)

@Serializable
private data class PairVerifyColorsRequest(
    val sessionId: String,
    val colors: List<String>,
    val appPublicKey: String,
    val deviceName: String
)

@Serializable
private data class PairSessionRequest(
    val sessionId: String,
    val appPublicKey: String
)

@Serializable
data class PairReplayResult(
    val ok: Boolean = false,
    val timing: PairTiming = PairTiming()
)

@Serializable
data class PairCancelResult(
    val ok: Boolean = false
)

@Serializable
data class PairError(
    val code: String = "",
    val message: String = "",
    val remainingSeconds: Long? = null,
    val blockedUntil: Double? = null,
    val remainingAttempts: Int? = null
)

@Serializable
private data class PairErrorEnvelope(
    val error: PairError = PairError()
)

@Serializable
data class PairResult(
    val ok: Boolean = false,
    val appKeyId: String = "",
    val scopes: List<String> = emptyList(),
    val replaced: List<String> = emptyList(),
    val identity: PairingIdentity? = null
)

/** 配对接口返回的业务错误（保留服务端错误码与封禁/剩余次数信息，便于 UI 映射提示）。 */
class PairingException(
    val code: String,
    message: String,
    val remainingSeconds: Long? = null,
    val blockedUntil: Double? = null,
    val remainingAttempts: Int? = null
) : IOException(message)

/** 可注入的配对 HTTP 传输层（JVM 测试用 fake，正式走配对引导 HTTPS）。 */
interface PairingTransport {
    fun post(host: String, port: Int, path: String, body: String): String
}

/**
 * 掌机发起的 6 位码 / 灯色序列配对 HTTP 客户端。
 *
 * 首次配对时 App 还没有绑定 TLS pin，因此只有本客户端的配对引导请求使用
 * 配对外临时 trust-all（基于机器人 AP 的受控本地连接）；配对成功后保存返回的
 * `tlsSpkiSha256`，之后 IdentityClient/WssControlChannel 仍严格按 pin 校验，
 * 不存在全局关闭 TLS 校验的路径。
 */
class PairingClient(
    private val timeoutMs: Int = 5000,
    private val transport: PairingTransport = HttpPairingTransport(timeoutMs)
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun startSession(
        host: String,
        port: Int,
        appPublicKey: String,
        deviceName: String,
        method: String = "code"
    ): PairStartSession = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PairStartRequest(appPublicKey, deviceName, method))
        val text = transport.post(host, port, "/pair/session/start", body)
        json.decodeFromString<PairStartSession>(text)
    }

    suspend fun verifyCode(
        host: String,
        port: Int,
        sessionId: String,
        code: String,
        appPublicKey: String,
        deviceName: String
    ): PairResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PairVerifyRequest(sessionId, code, appPublicKey, deviceName))
        val text = transport.post(host, port, "/pair/session/verify", body)
        json.decodeFromString<PairResult>(text)
    }

    suspend fun verifyColors(
        host: String,
        port: Int,
        sessionId: String,
        colors: List<String>,
        appPublicKey: String,
        deviceName: String
    ): PairResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            PairVerifyColorsRequest(sessionId, colors, appPublicKey, deviceName)
        )
        val text = transport.post(host, port, "/pair/session/verify", body)
        json.decodeFromString<PairResult>(text)
    }

    suspend fun replay(
        host: String,
        port: Int,
        sessionId: String,
        appPublicKey: String
    ): PairReplayResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PairSessionRequest(sessionId, appPublicKey))
        val text = transport.post(host, port, "/pair/session/replay", body)
        json.decodeFromString<PairReplayResult>(text)
    }

    suspend fun cancel(
        host: String,
        port: Int,
        sessionId: String,
        appPublicKey: String
    ): PairCancelResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PairSessionRequest(sessionId, appPublicKey))
        val text = transport.post(host, port, "/pair/session/cancel", body)
        json.decodeFromString<PairCancelResult>(text)
    }
}

/** 正式配对引导请求：临时 trust-all，仅用于 /pair/session 下的配对路由。 */
class HttpPairingTransport(private val timeoutMs: Int = 5000) : PairingTransport {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override fun post(host: String, port: Int, path: String, body: String): String {
        val connection = (URL("https://$host:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        if (connection is HttpsURLConnection) {
            val trust = pairingBootstrapTrustManager
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(trust), SecureRandom())
            connection.sslSocketFactory = context.socketFactory
            connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val responseCode = connection.responseCode
            val stream = if (responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (responseCode !in 200..299) {
                val error = runCatching {
                    json.decodeFromString<PairErrorEnvelope>(text).error
                }.getOrNull()
                val message = error?.message?.takeIf { it.isNotBlank() }
                    ?: "pairing HTTP $responseCode"
                throw PairingException(
                    error?.code.orEmpty(),
                    message,
                    error?.remainingSeconds,
                    error?.blockedUntil,
                    error?.remainingAttempts
                )
            }
            return text
        } finally {
            connection.disconnect()
        }
    }

    /** 仅用于配对外引导请求；普通接口仍由 SpkiPinTrustManager 严格校验 pin。 */
    private val pairingBootstrapTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
