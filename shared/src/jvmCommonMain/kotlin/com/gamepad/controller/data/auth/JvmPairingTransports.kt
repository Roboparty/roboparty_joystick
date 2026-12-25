// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.serialization.decodeFromString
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

/** /public/about 与 /api/about 的正式 HTTPS 实现；按 pin 严格校验或隔离 trust-all。 */
class HttpsAboutTransport(private val timeoutMs: Int = 5000) : AboutTransport {
    override fun get(
        host: String,
        port: Int,
        path: String,
        pinSha256: String?,
        token: String?
    ): String {
        val connection = (URL("https://$host:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
        if (connection is HttpsURLConnection) {
            val trustManager: TrustManager = if (pinSha256 != null) {
                SpkiPinTrustManager(pinSha256)
            } else {
                publicUntrustedTrustManager
            }
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf(trustManager), SecureRandom())
            connection.sslSocketFactory = context.socketFactory
            connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("about HTTP ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    /** 仅用于 /public/about 的无 pin 展示读取；单独隔离，绝不用于认证连接。 */
    private val publicUntrustedTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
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
