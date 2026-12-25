// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

/** 安全须知确认标记的持久化接口；Android 用 SharedPreferences，桌面按 profile 文件实现。 */
interface SafetyAcknowledgementStorage {
    fun readAll(): Set<String>
    fun put(key: String)
    fun clear()
}

/**
 * 首次控制安全须知确认记录：按「机器人标识 + 内容版本」记忆。
 *
 * 同一机器人内容版本升级后需要重新确认，不同机器人互不影响；只保存确认标记，
 * 不保存任何设备凭证。
 */
class SafetyAcknowledgementStore(
    private val storage: SafetyAcknowledgementStorage
) {

    fun hasAcknowledged(robotId: String, version: String): Boolean {
        val key = key(robotId, version) ?: return false
        return key in storage.readAll()
    }

    fun acknowledge(robotId: String, version: String) {
        val key = key(robotId, version) ?: return
        storage.put(key)
    }

    fun acknowledgedKeys(): Set<String> = storage.readAll()

    fun clearAll() {
        storage.clear()
    }

    private fun key(robotId: String, version: String): String? {
        val robot = robotId.trim()
        val ver = version.trim()
        if (robot.isEmpty() || ver.isEmpty()) return null
        return "$robot::$ver"
    }
}
