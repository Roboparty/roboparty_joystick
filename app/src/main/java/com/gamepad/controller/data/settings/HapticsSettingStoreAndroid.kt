// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context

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

/** Android 工厂：沿用原 SharedPreferences 文件与键名。 */
fun HapticsSettingStore(context: Context): HapticsSettingStore =
    HapticsSettingStore(SharedPreferencesHapticsSettingStorage(context))
