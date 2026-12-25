// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.platform

import kotlinx.coroutines.CoroutineDispatcher

/** 墙上时钟（毫秒）：配对/绑定记录的默认时间戳来源，测试可注入固定时钟。 */
expect fun currentEpochMillis(): Long

/** 阻塞网络/IO 调用调度器（Android/JVM 为 Dispatchers.IO）。 */
expect fun ioDispatcher(): CoroutineDispatcher

expect fun encodeBase64(bytes: ByteArray): String

expect fun encodeBase64UrlNoPadding(bytes: ByteArray): String

expect fun decodeBase64(text: String): ByteArray

expect fun decodeBase64Url(text: String): ByteArray
