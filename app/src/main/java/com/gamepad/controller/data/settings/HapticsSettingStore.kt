// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

internal interface HapticsSettingStorage {
    fun read(): Boolean?
    fun write(enabled: Boolean)
}

private class SharedPreferencesHapticsSettingStorage(
    private val context: Context
) : HapticsSettingStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): Boolean? =
        if (prefs.contains(KEY_ENABLED)) prefs.getBoolean(KEY_ENABLED, true) else null

    override fun write(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private companion object {
        const val PREFS_NAME = "haptics_settings"
        const val KEY_ENABLED = "haptics_enabled"
    }
}

/**
 * 手柄设置「振动提示」开关持久化（默认开启）。
 *
 * 票 10 只负责保存偏好；实际振动触发与静默降级由票 12 接入。
 */
@Singleton
class HapticsSettingStore internal constructor(
    private val storage: HapticsSettingStorage
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        SharedPreferencesHapticsSettingStorage(context)
    )

    var enabled: Boolean
        get() = storage.read() ?: DEFAULT_ENABLED
        set(value) {
            storage.write(value)
        }

    companion object {
        const val DEFAULT_ENABLED = true
    }
}
