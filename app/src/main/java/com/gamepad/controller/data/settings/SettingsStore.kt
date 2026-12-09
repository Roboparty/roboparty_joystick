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
 * 先只放熄屏超时；后续把 `app_pairing` / `robot_binding` 合并进来时，
 * 仍然沿用这个文件，不再新增 SP 文件。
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

    companion object {
        const val SCREEN_OFF_ALWAYS_ON = 0L
        const val DEFAULT_SCREEN_OFF_TIMEOUT_MS = 5 * 60 * 1000L

        private const val PREFS_NAME = "app_settings"
        private const val KEY_SCREEN_OFF_TIMEOUT_MS = "screen_off_timeout_ms"
    }
}
