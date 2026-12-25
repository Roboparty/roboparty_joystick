// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.settings.HapticsSettingStorage
import com.gamepad.controller.data.settings.SafetyAcknowledgementStorage
import com.gamepad.controller.platform.KeyValueStorage

/** 桌面 profile 文件版安全须知确认存储（按机器人 + 内容版本集合持久化）。 */
class FileSafetyAcknowledgementStorage(
    private val storage: KeyValueStorage
) : SafetyAcknowledgementStorage {
    override fun readAll(): Set<String> =
        storage.getString(KEY_ACKNOWLEDGED, "")
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    override fun put(key: String) {
        val updated = readAll() + key
        storage.putString(KEY_ACKNOWLEDGED, updated.sorted().joinToString("\n"))
    }

    override fun clear() {
        storage.remove(KEY_ACKNOWLEDGED)
    }

    private companion object {
        const val KEY_ACKNOWLEDGED = "acknowledged"
    }
}

/** 桌面 profile 文件版振动提示开关。 */
class FileHapticsSettingStorage(
    private val storage: KeyValueStorage
) : HapticsSettingStorage {
    override fun read(): Boolean? =
        if (storage.contains(KEY_ENABLED)) storage.getBoolean(KEY_ENABLED, true) else null

    override fun write(enabled: Boolean) {
        storage.putBoolean(KEY_ENABLED, enabled)
    }

    private companion object {
        const val KEY_ENABLED = "haptics_enabled"
    }
}

/** 桌面虚拟机器人信任记录吊销模拟：虚拟机器人没有真实 /api/pairing/apps，按目标记录已吊销。 */
class DesktopVirtualTrustStorage(
    private val storage: KeyValueStorage
) {
    fun revoked(targetKey: String): Set<String> =
        storage.getString(prefix(targetKey), "")
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    fun revoke(targetKey: String, appKeyId: String) {
        val updated = revoked(targetKey) + appKeyId.trim()
        storage.putString(prefix(targetKey), updated.filter { it.isNotEmpty() }.sorted().joinToString(","))
    }

    private fun prefix(targetKey: String): String = "revoked:$targetKey"
}
