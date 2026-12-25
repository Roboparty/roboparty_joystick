// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.util.Base64

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun ioDispatcher(): CoroutineDispatcher = Dispatchers.IO

actual fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

actual fun encodeBase64UrlNoPadding(bytes: ByteArray): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

actual fun decodeBase64(text: String): ByteArray = Base64.getDecoder().decode(text)

actual fun decodeBase64Url(text: String): ByteArray {
    val padded = text + "=".repeat((4 - text.length % 4) % 4)
    return Base64.getUrlDecoder().decode(padded)
}
