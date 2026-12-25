// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

/** `app info` 需要的构建/进程信息；Android 取 BuildConfig/Process/packageName，桌面取宿主值。 */
data class CommandAppInfo(
    val versionName: String,
    val debug: Boolean,
    val pid: Int,
    val packageName: String
)

/** `config ...` 使用的地址视图；Android 包装 EndpointStore，桌面包装共享 SettingsStore。 */
interface CommandEndpoints {
    val serverHost: String
    val serverPort: Int
    val otaHost: String
    val otaPort: Int
    fun setServerHost(value: String?)
    fun setServerPort(value: Int?)
    fun setOtaHost(value: String?)
    fun setOtaPort(value: Int?)
    fun clearAll()
}

/** `loadtest ...` 平台后端：Android 转发隐藏负载测试页控制器，桌面明确报不支持。 */
interface LoadTestCommandBackend {
    fun start(rest: List<String>): CommandReply
    fun stop(): CommandReply
    fun configure(rest: List<String>): CommandReply
    fun pause(): CommandReply
    fun resume(): CommandReply
    fun sample(): CommandReply
    fun status(): CommandReply
}
