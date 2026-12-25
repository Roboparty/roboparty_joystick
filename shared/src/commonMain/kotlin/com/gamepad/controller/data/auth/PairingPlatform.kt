// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

/** 配对负载的设备签名验签（Android/JVM 共用 Ed25519 RFC 8032 实现）。 */
expect fun verifyEd25519(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean

/** 配对引导 HTTPS 传输（JVM/Android 共用 HttpURLConnection + trust-all 引导）。 */
expect fun defaultPairingTransport(timeoutMs: Int): PairingTransport

/** /public/about 与 /api/about 的 HTTPS 传输。 */
expect fun defaultAboutTransport(timeoutMs: Int): AboutTransport

/** 已配对设备管理（/auth、/api/pairing）的钉 pin HTTPS 传输。 */
expect fun defaultTrustTransport(timeoutMs: Int): TrustTransport

/** 默认信任绑定探测：用绑定保存的 TLS pin 读取 /identity。 */
expect suspend fun defaultIdentityProbe(
    timeoutMs: Int,
    host: String,
    port: Int,
    pinSha256: String
): Boolean
