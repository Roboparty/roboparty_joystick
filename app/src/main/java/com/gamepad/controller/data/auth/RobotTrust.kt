// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager

/** 机器人信任列表中的一台已配对掌机（来自 /api/pairing/apps）。 */
@Serializable
data class PairedApp(
    val appKeyId: String = "",
    val deviceName: String = "",
    val scopes: List<String> = emptyList(),
    val createdAt: String = "",
    val revoked: Boolean = false,
    val revokedAt: String? = null,
    val revokedReason: String? = null
)

@Serializable
data class PairedAppsResponse(
    val apps: List<PairedApp> = emptyList()
)

@Serializable
private data class TrustChallengeRequest(val appKeyId: String)

@Serializable
data class TrustChallengeResponse(
    val challenge: String = "",
    val expiresIn: Int = 0
)

@Serializable
private data class TrustTokenRequest(
    val appKeyId: String,
    val signature: String
)

@Serializable
data class TrustTokenResponse(
    val ok: Boolean = false,
    val token: String = "",
    val scopes: List<String> = emptyList()
)

@Serializable
data class TrustRevokeResponse(
    val ok: Boolean = false,
    val app: PairedApp? = null
)

@Serializable
private data class TrustError(
    val code: String = "",
    val message: String = ""
)

@Serializable
private data class TrustErrorEnvelope(
    val error: TrustError = TrustError()
)

/** 已配对设备管理接口的业务错误（保留服务端错误码）。 */
class RobotTrustException(
    val code: String,
    baseMessage: String,
    val status: Int = 0
) : IllegalStateException(
    if (code.isNotBlank()) "$baseMessage ($code)" else baseMessage
)

/** 一次带 pin 校验的 HTTPS 响应；JVM 测试可注入 fake transport。 */
data class TrustHttpResponse(
    val status: Int,
    val body: String
)

/** 可注入的信任管理 HTTP 传输层（正式实现使用 SpkiPinTrustManager）。 */
interface TrustTransport {
    fun request(
        method: String,
        host: String,
        port: Int,
        path: String,
        body: String?,
        token: String?,
        pinSha256: String
    ): TrustHttpResponse
}

/**
 * 已配对设备管理客户端：先用 App 密钥完成 HTTP 挑战换取短时 JWT，
 * 再查询/吊销机器人上的信任列表。所有请求都严格校验首次配对保存的 TLS pin，
 * 不复用配对引导时的临时 trust-all。
 */
class RobotTrustClient(
    private val timeoutMs: Int = 5000,
    private val transport: TrustTransport = HttpsTrustTransport(timeoutMs)
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    suspend fun authenticate(
        host: String,
        port: Int,
        pinSha256: String,
        appKeyId: String,
        sign: (String) -> String
    ): String = withContext(Dispatchers.IO) {
        require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
        require(appKeyId.isNotBlank()) { "appKeyId is required" }
        val challengeBody = json.encodeToString(TrustChallengeRequest(appKeyId))
        val challengeResponse = transport.request(
            "POST", host, port, "/auth/challenge", challengeBody, null, pinSha256
        )
        val challengeText = ensureOk(challengeResponse, "/auth/challenge")
        val challenge = json.decodeFromString<TrustChallengeResponse>(challengeText).challenge
        require(challenge.isNotBlank()) { "机器人未返回认证挑战" }
        val signature = sign("$appKeyId:$challenge")
        val tokenBody = json.encodeToString(TrustTokenRequest(appKeyId, signature))
        val tokenResponse = transport.request(
            "POST", host, port, "/auth/token", tokenBody, null, pinSha256
        )
        val tokenText = ensureOk(tokenResponse, "/auth/token")
        val token = json.decodeFromString<TrustTokenResponse>(tokenText)
        require(token.ok && token.token.isNotBlank()) { "机器人未返回认证 token" }
        token.token
    }

    suspend fun listApps(
        host: String,
        port: Int,
        pinSha256: String,
        token: String
    ): List<PairedApp> = withContext(Dispatchers.IO) {
        require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
        require(token.isNotBlank()) { "Bearer token is required" }
        val response = transport.request(
            "GET", host, port, "/api/pairing/apps", null, token, pinSha256
        )
        val text = ensureOk(response, "/api/pairing/apps")
        json.decodeFromString<PairedAppsResponse>(text).apps
    }

    suspend fun revokeApp(
        host: String,
        port: Int,
        pinSha256: String,
        token: String,
        appKeyId: String
    ): TrustRevokeResponse = withContext(Dispatchers.IO) {
        require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
        require(token.isNotBlank()) { "Bearer token is required" }
        val encoded = URLEncoder.encode(appKeyId, "UTF-8")
        val response = transport.request(
            "DELETE", host, port, "/api/pairing/apps/$encoded", null, token, pinSha256
        )
        val text = ensureOk(response, "/api/pairing/apps/$encoded")
        json.decodeFromString<TrustRevokeResponse>(text)
    }

    private fun ensureOk(response: TrustHttpResponse, path: String): String {
        if (response.status in 200..299) return response.body
        val error = runCatching {
            json.decodeFromString<TrustErrorEnvelope>(response.body).error
        }.getOrNull()
        val code = error?.code?.takeIf { it.isNotBlank() } ?: "HTTP_${response.status}"
        val message = error?.message?.takeIf { it.isNotBlank() } ?: "HTTP ${response.status} on $path"
        throw RobotTrustException(code, message, response.status)
    }
}

/** 正式信任管理请求：必须携带配对时钉住的 TLS SPKI pin。 */
class HttpsTrustTransport(private val timeoutMs: Int = 5000) : TrustTransport {
    override fun request(
        method: String,
        host: String,
        port: Int,
        path: String,
        body: String?,
        token: String?,
        pinSha256: String
    ): TrustHttpResponse {
        require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
        val connection = (URL("https://$host:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (connection is HttpsURLConnection) {
            val trust = SpkiPinTrustManager(pinSha256)
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(trust), SecureRandom())
            connection.sslSocketFactory = context.socketFactory
            // 机器人换热点/IP 后同一 pin 仍应可连；身份由 pin 决定。
            connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return TrustHttpResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }
}
