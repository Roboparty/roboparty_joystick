// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.coroutines.CancellationException

actual fun verifyEd25519(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean =
    Ed25519Verify.verify(publicKey, message, signature)

actual fun defaultPairingTransport(timeoutMs: Int): PairingTransport =
    HttpPairingTransport(timeoutMs)

actual fun defaultAboutTransport(timeoutMs: Int): AboutTransport =
    HttpsAboutTransport(timeoutMs)

actual fun defaultTrustTransport(timeoutMs: Int): TrustTransport =
    HttpsTrustTransport(timeoutMs)

actual suspend fun defaultIdentityProbe(
    timeoutMs: Int,
    host: String,
    port: Int,
    pinSha256: String
): Boolean = try {
    IdentityClient(timeoutMs).fetch(host, port, pinSha256)
    true
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    false
}
