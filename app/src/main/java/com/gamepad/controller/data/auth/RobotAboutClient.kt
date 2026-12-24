// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/**
 * 读取 rp_server 的 /public/about 与 /api/about。
 *
 * /public/about 明确是未受信任的展示数据：无配对 pin 时用隔离的 trust-all
 * 客户端读取，不能用于身份校验、配对或控制门禁。
 * /api/about 必须用配对钉住的 TLS SPKI pin 和有效的 Bearer token。
 */
class RobotAboutClient(
    private val timeoutMs: Int = 5000,
    private val virtualRobots: VirtualRobotManager? = null
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetchPublic(host: String, port: Int): PublicAbout {
        if (VirtualTargets.isVirtualHost(host)) {
            return virtualRobots?.publicAbout(host)
                ?: throw IOException("未知的虚拟机器人: $host")
        }
        return withContext(Dispatchers.IO) {
            val connection = open(
                url = "https://$host:$port/public/about",
                pinSha256 = null,
                token = null
            )
            try {
                readBody(connection).let { json.decodeFromString<PublicAbout>(it) }
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun fetchFull(host: String, port: Int, pinSha256: String, token: String): FullAbout {
        if (VirtualTargets.isVirtualHost(host)) {
            require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
            require(token.isNotBlank()) { "Bearer token is required" }
            return virtualRobots?.fullAbout(host)
                ?: throw IOException("未知的虚拟机器人: $host")
        }
        return withContext(Dispatchers.IO) {
            require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
            require(token.isNotBlank()) { "Bearer token is required" }
            val connection = open(
                url = "https://$host:$port/api/about",
                pinSha256 = pinSha256,
                token = token
            )
            try {
                readBody(connection).let { json.decodeFromString<FullAbout>(it) }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun open(url: String, pinSha256: String?, token: String?): HttpURLConnection {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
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
        return connection
    }

    private fun readBody(connection: HttpURLConnection): String {
        if (connection.responseCode !in 200..299) {
            throw IOException("about HTTP ${connection.responseCode}")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    /** 仅用于 /public/about 的无 pin 展示读取；单独隔离，绝不用于认证连接。 */
    private val publicUntrustedTrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
