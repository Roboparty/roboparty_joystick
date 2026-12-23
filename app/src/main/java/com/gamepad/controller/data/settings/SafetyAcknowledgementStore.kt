// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

internal interface SafetyAcknowledgementStorage {
    fun readAll(): Set<String>
    fun put(key: String)
    fun clear()
}

private class SharedPreferencesSafetyAcknowledgementStorage(
    private val context: Context
) : SafetyAcknowledgementStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readAll(): Set<String> =
        prefs.getStringSet(KEY_ACKNOWLEDGED, emptySet()).orEmpty().toSet()

    override fun put(key: String) {
        val updated = readAll() + key
        prefs.edit().putStringSet(KEY_ACKNOWLEDGED, updated).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY_ACKNOWLEDGED).apply()
    }

    private companion object {
        const val PREFS_NAME = "safety_acknowledgements"
        const val KEY_ACKNOWLEDGED = "acknowledged"
    }
}

/**
 * 首次控制安全须知确认记录：按「机器人标识 + 内容版本」记忆。
 *
 * 同一机器人内容版本升级后需要重新确认，不同机器人互不影响；只保存确认标记，
 * 不保存任何设备凭证。
 */
@Singleton
class SafetyAcknowledgementStore internal constructor(
    private val storage: SafetyAcknowledgementStorage
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        SharedPreferencesSafetyAcknowledgementStorage(context)
    )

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
