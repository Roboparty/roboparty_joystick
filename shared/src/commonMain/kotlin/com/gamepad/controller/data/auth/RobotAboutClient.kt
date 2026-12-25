// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.platform.ioDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** /public/about 与 /api/about 的 HTTP 传输（JVM/Android 共用 HTTPS 实现，测试可注入 fake）。 */
interface AboutTransport {
    fun get(
        host: String,
        port: Int,
        path: String,
        pinSha256: String?,
        token: String?
    ): String
}

/**
 * 读取 rp_server 的 /public/about 与 /api/about。
 *
 * /public/about 明确是未受信任的展示数据：无配对 pin 时用隔离的 trust-all
 * 客户端读取，不能用于身份校验、配对或控制门禁。
 * /api/about 必须用配对钉住的 TLS SPKI pin 和有效的 Bearer token。
 */
class RobotAboutClient(
    private val timeoutMs: Int = 5000,
    private val virtualRobots: VirtualRobotManager? = null,
    private val transport: AboutTransport = defaultAboutTransport(timeoutMs)
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetchPublic(host: String, port: Int): PublicAbout {
        if (VirtualTargets.isVirtualHost(host)) {
            return virtualRobots?.publicAbout(host)
                ?: throw IllegalStateException("未知的虚拟机器人: $host")
        }
        return withContext(ioDispatcher()) {
            val body = transport.get(host, port, "/public/about", pinSha256 = null, token = null)
            json.decodeFromString<PublicAbout>(body)
        }
    }

    suspend fun fetchFull(host: String, port: Int, pinSha256: String, token: String): FullAbout {
        if (VirtualTargets.isVirtualHost(host)) {
            require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
            require(token.isNotBlank()) { "Bearer token is required" }
            return virtualRobots?.fullAbout(host)
                ?: throw IllegalStateException("未知的虚拟机器人: $host")
        }
        return withContext(ioDispatcher()) {
            require(pinSha256.isNotBlank()) { "TLS SPKI pin is required" }
            require(token.isNotBlank()) { "Bearer token is required" }
            val body = transport.get(host, port, "/api/about", pinSha256, token)
            json.decodeFromString<FullAbout>(body)
        }
    }
}
