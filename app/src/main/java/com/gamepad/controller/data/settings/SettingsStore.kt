// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 应用设置存储。
 *
 * 机器人地址也放这里：assets 里的 `connection_config.json` 只当首次安装的默认值，
 * 界面和 adb 命令改过的地址以本文件为准，控制 / 配对 / OTA 读同一份。
 * 后续把 `app_pairing` / `robot_binding` 合并进来时仍然沿用这个文件。
 */
@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 熄屏超时（毫秒），[SCREEN_OFF_ALWAYS_ON] 表示常亮。 */
    var screenOffTimeoutMs: Long
        get() = prefs.getLong(KEY_SCREEN_OFF_TIMEOUT_MS, DEFAULT_SCREEN_OFF_TIMEOUT_MS)
        set(value) {
            prefs.edit().putLong(KEY_SCREEN_OFF_TIMEOUT_MS, value).apply()
        }

    /** 机器人控制地址的本地覆盖；null 表示仍用 assets 里的默认值。 */
    var serverHost: String?
        get() = prefs.getString(KEY_SERVER_HOST, null)?.takeIf { it.isNotBlank() }
        set(value) = putString(KEY_SERVER_HOST, value)

    var serverPort: Int?
        get() = prefs.getInt(KEY_SERVER_PORT, 0).takeIf { it > 0 }
        set(value) = putInt(KEY_SERVER_PORT, value)

    var otaHost: String?
        get() = prefs.getString(KEY_OTA_HOST, null)?.takeIf { it.isNotBlank() }
        set(value) = putString(KEY_OTA_HOST, value)

    /** 用户是否单独设置过 OTA 地址；升级前已有的覆盖也算设置过。 */
    var otaHostExplicit: Boolean
        get() = if (prefs.contains(KEY_OTA_HOST_EXPLICIT)) {
            prefs.getBoolean(KEY_OTA_HOST_EXPLICIT, false)
        } else {
            prefs.contains(KEY_OTA_HOST)
        }
        set(value) {
            prefs.edit().putBoolean(KEY_OTA_HOST_EXPLICIT, value).apply()
        }

    var otaPort: Int?
        get() = prefs.getInt(KEY_OTA_PORT, 0).takeIf { it > 0 }
        set(value) = putInt(KEY_OTA_PORT, value)

    private fun putString(key: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove(key) else putString(key, value)
        }.apply()
    }

    private fun putInt(key: String, value: Int?) {
        prefs.edit().apply {
            if (value == null || value <= 0) remove(key) else putInt(key, value)
        }.apply()
    }

    companion object {
        const val SCREEN_OFF_ALWAYS_ON = 0L
        const val DEFAULT_SCREEN_OFF_TIMEOUT_MS = 5 * 60 * 1000L

        private const val PREFS_NAME = "app_settings"
        private const val KEY_SCREEN_OFF_TIMEOUT_MS = "screen_off_timeout_ms"
        private const val KEY_SERVER_HOST = "server_host"
        private const val KEY_SERVER_PORT = "server_port"
        private const val KEY_OTA_HOST = "ota_host"
        private const val KEY_OTA_HOST_EXPLICIT = "ota_host_explicit"
        private const val KEY_OTA_PORT = "ota_port"
    }
}
