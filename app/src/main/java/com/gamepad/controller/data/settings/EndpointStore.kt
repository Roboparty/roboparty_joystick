// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import com.gamepad.controller.data.config.ConnectionConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 机器人地址的唯一真源。
 *
 * 优先用 [SettingsStore] 里存过的值，没存过才回落到 assets 的 `connection_config.json`。
 * 控制通道、配对、OTA 都从这里取，避免“界面改了 IP、配对仍连旧地址”。
 */
@Singleton
class EndpointStore @Inject constructor(
    private val settings: SettingsStore,
    private val config: ConnectionConfig
) {

    val serverHost: String get() = settings.serverHost ?: config.control.host
    val serverPort: Int get() = settings.serverPort ?: config.control.port
    val otaHost: String get() = settings.otaHost ?: config.ota.host
    val otaPort: Int get() = settings.otaPort ?: config.ota.port

    fun setServerHost(value: String?) {
        settings.serverHost = value
        if (value != null && !settings.otaHostExplicit) settings.otaHost = value
    }
    fun setServerPort(value: Int?) { settings.serverPort = value }
    fun setOtaHost(value: String?) {
        settings.otaHost = value
        settings.otaHostExplicit = value != null
    }
    fun setOtaPort(value: Int?) { settings.otaPort = value }

    fun clearAll() {
        settings.serverHost = null
        settings.serverPort = null
        settings.otaHost = null
        settings.otaPort = null
        settings.otaHostExplicit = false
    }
}
