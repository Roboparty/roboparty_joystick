// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.auth.PairingEndpointAccess
import com.gamepad.controller.data.auth.PairingKeyAccess
import com.gamepad.controller.data.auth.PairingTransport
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.platform.KeyValueStorage

/**
 * 桌面虚拟配对使用的 App 密钥接缝：虚拟机器人只记录 appKeyId，不需要真实
 * Android Keystore；保留同一份 PairingUseCase 逻辑，不另写虚拟配对分支。
 */
class DesktopPairingKeyAccess(
    private val storage: KeyValueStorage
) : PairingKeyAccess {
    override fun ensurePublicKeyBase64(): String = DESKTOP_VIRTUAL_PUBLIC_KEY

    override fun appKeyId(): String = storage.getString(KEY_APP_ID, "").orEmpty()

    override fun setAppKeyId(value: String) {
        storage.putString(KEY_APP_ID, value)
    }

    override fun signBase64(message: String): String = "desktop-virtual:$message"

    fun clearKey() {
        storage.remove(KEY_APP_ID)
    }

    private companion object {
        const val KEY_APP_ID = "app_key_id"
        const val DESKTOP_VIRTUAL_PUBLIC_KEY = "desktop-virtual-public-key"
    }
}

/** 桌面配对目标地址共享同一份 SettingsStore（与设置/后续命令一致），按窗口 profile 持久化。 */
class DesktopPairingEndpointAccess(
    private val settings: SettingsStore
) : PairingEndpointAccess {
    override val serverHost: String
        get() = settings.serverHost.orEmpty()

    override val serverPort: Int
        get() = settings.serverPort ?: DEFAULT_PORT

    override fun setServerHost(value: String?) {
        settings.serverHost = value
    }

    override fun setServerPort(value: Int?) {
        settings.serverPort = value
    }

    private companion object {
        const val DEFAULT_PORT = 9000
    }
}

/** 桌面仅支持虚拟机器人配对；真实机器人 HTTP 配对不在桌面前预览范围内，明确报错。 */
class DesktopVirtualOnlyPairingTransport : PairingTransport {
    override fun post(host: String, port: Int, path: String, body: String): String {
        throw IllegalStateException("桌面预览仅支持虚拟机器人配对，未发起网络请求: $path")
    }
}
