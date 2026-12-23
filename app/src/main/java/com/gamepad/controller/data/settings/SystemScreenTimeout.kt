// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 系统熄屏超时的唯一真源：直接读写 `Settings.System.SCREEN_OFF_TIMEOUT`。
 *
 * 有限时长完全交给系统计时，App 只在操作中持有 `FLAG_KEEP_SCREEN_ON`；
 * “关（常亮）”不把系统值改成负数，只用 [SettingsStore.screenAlwaysOn]
 * 标记 App 前台常亮，避免退出 App 后系统永不熄屏。
 */
@Singleton
class SystemScreenTimeout @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore
) {

    fun canWrite(): Boolean = Settings.System.canWrite(context)

    /** 是否处于 App 前台常亮档；系统值被外部改动后自动以系统为准。 */
    fun isAlwaysOn(): Boolean {
        if (!settingsStore.screenAlwaysOn) return false
        if (systemMs() == settingsStore.screenAlwaysOnSystemMs.toLong()) return true
        settingsStore.screenAlwaysOn = false
        return false
    }

    /** 当前生效的熄屏时长（毫秒）；0 表示 App 前台常亮。 */
    fun currentMs(): Long = if (isAlwaysOn()) ALWAYS_ON_MS else systemMs()

    /**
     * 把设置直接应用到系统；返回 false 表示缺少 `WRITE_SETTINGS`，原值保持不变。
     */
    fun applyMs(ms: Long): Boolean {
        if (ms <= ALWAYS_ON_MS) {
            settingsStore.screenAlwaysOnSystemMs =
                systemMs().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            settingsStore.screenAlwaysOn = true
            return true
        }
        if (!canWrite()) return false
        val ok = runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            )
        }.getOrDefault(false)
        if (ok) settingsStore.screenAlwaysOn = false
        return ok
    }

    private fun systemMs(): Long = Settings.System.getInt(
        context.contentResolver,
        Settings.System.SCREEN_OFF_TIMEOUT,
        DEFAULT_SCREEN_OFF_TIMEOUT_MS
    ).toLong()

    companion object {
        const val ALWAYS_ON_MS = 0L
        const val DEFAULT_SCREEN_OFF_TIMEOUT_MS = 5 * 60 * 1000

        fun grantCommand(packageName: String): String =
            "adb shell appops set $packageName WRITE_SETTINGS allow"
    }
}
