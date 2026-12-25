// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context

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

/** Android 工厂：沿用原 SharedPreferences 文件与键名。 */
fun SafetyAcknowledgementStore(context: Context): SafetyAcknowledgementStore =
    SafetyAcknowledgementStore(SharedPreferencesSafetyAcknowledgementStorage(context))
