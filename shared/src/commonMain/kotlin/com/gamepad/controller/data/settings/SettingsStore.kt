// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.PlatformStorage

/**
 * 应用设置存储。
 *
 * 机器人地址也放这里：assets 里的 `connection_config.json` 只当首次安装的默认值，
 * 界面和 adb 命令改过的地址以本文件为准，控制 / 配对 / OTA 读同一份。
 * 后续把 `app_pairing` / `robot_binding` 合并进来时仍然沿用这个文件。
 */
class SettingsStore(
    private val storage: KeyValueStorage
) {
    constructor(platformStorage: PlatformStorage) : this(platformStorage.open(PREFS_NAME))

    init {
        // 旧版 App 自有的熄屏时长已废弃，现在以系统 SCREEN_OFF_TIMEOUT 为准。
        storage.remove(KEY_LEGACY_SCREEN_OFF_TIMEOUT_MS)
    }

    /** 熄屏选项“关（常亮）”：只让 App 前台持有常亮标志，不改系统超时。 */
    var screenAlwaysOn: Boolean
        get() = storage.getBoolean(KEY_SCREEN_ALWAYS_ON, false)
        set(value) {
            storage.putBoolean(KEY_SCREEN_ALWAYS_ON, value)
        }

    /** 进入常亮档时的系统超时快照；系统值被外部改动后据此退出常亮档。 */
    var screenAlwaysOnSystemMs: Int
        get() = storage.getInt(KEY_SCREEN_ALWAYS_ON_SYSTEM_MS, 0)
        set(value) {
            storage.putInt(KEY_SCREEN_ALWAYS_ON_SYSTEM_MS, value)
        }

    /** 机器人控制地址的本地覆盖；null 表示仍用 assets 里的默认值。 */
    var serverHost: String?
        get() = storage.getString(KEY_SERVER_HOST)?.takeIf { it.isNotBlank() }
        set(value) = putString(KEY_SERVER_HOST, value)

    var serverPort: Int?
        get() = storage.getInt(KEY_SERVER_PORT, 0).takeIf { it > 0 }
        set(value) = putInt(KEY_SERVER_PORT, value)

    var otaHost: String?
        get() = storage.getString(KEY_OTA_HOST)?.takeIf { it.isNotBlank() }
        set(value) = putString(KEY_OTA_HOST, value)

    /** 用户是否单独设置过 OTA 地址；升级前已有的覆盖也算设置过。 */
    var otaHostExplicit: Boolean
        get() = if (storage.contains(KEY_OTA_HOST_EXPLICIT)) {
            storage.getBoolean(KEY_OTA_HOST_EXPLICIT, false)
        } else {
            storage.contains(KEY_OTA_HOST)
        }
        set(value) {
            storage.putBoolean(KEY_OTA_HOST_EXPLICIT, value)
        }

    var otaPort: Int?
        get() = storage.getInt(KEY_OTA_PORT, 0).takeIf { it > 0 }
        set(value) = putInt(KEY_OTA_PORT, value)

    /** 旧语音设置页的隐藏配置项（当前无语音服务接入，只保存本机配置）。 */
    var voiceDisabled: Boolean
        get() = storage.getBoolean(KEY_VOICE_DISABLED, false)
        set(value) {
            storage.putBoolean(KEY_VOICE_DISABLED, value)
        }

    var voiceLanguage: String
        get() = storage.getString(KEY_VOICE_LANGUAGE)?.takeIf { it.isNotBlank() } ?: "zh"
        set(value) = putString(KEY_VOICE_LANGUAGE, value)

    var voiceTimbre: String
        get() = storage.getString(KEY_VOICE_TIMBRE)?.takeIf { it.isNotBlank() }
            ?: "default_female"
        set(value) = putString(KEY_VOICE_TIMBRE, value)

    var voiceListenSeconds: Int
        get() = storage.getInt(KEY_VOICE_LISTEN_SECONDS, 0).takeIf { it in 1..60 } ?: 5
        set(value) {
            storage.putInt(KEY_VOICE_LISTEN_SECONDS, value.coerceIn(1, 60))
        }

    private fun putString(key: String, value: String?) {
        if (value.isNullOrBlank()) storage.remove(key) else storage.putString(key, value)
    }

    private fun putInt(key: String, value: Int?) {
        if (value == null || value <= 0) storage.remove(key) else storage.putInt(key, value)
    }

    companion object {
        const val PREFS_NAME = "app_settings"
        private const val KEY_SCREEN_ALWAYS_ON = "screen_always_on"
        private const val KEY_SCREEN_ALWAYS_ON_SYSTEM_MS = "screen_always_on_system_ms"
        private const val KEY_LEGACY_SCREEN_OFF_TIMEOUT_MS = "screen_off_timeout_ms"
        private const val KEY_SERVER_HOST = "server_host"
        private const val KEY_SERVER_PORT = "server_port"
        private const val KEY_OTA_HOST = "ota_host"
        private const val KEY_OTA_HOST_EXPLICIT = "ota_host_explicit"
        private const val KEY_OTA_PORT = "ota_port"
        private const val KEY_VOICE_DISABLED = "voice_disabled"
        private const val KEY_VOICE_LANGUAGE = "voice_language"
        private const val KEY_VOICE_TIMBRE = "voice_timbre"
        private const val KEY_VOICE_LISTEN_SECONDS = "voice_listen_seconds"
    }
}
