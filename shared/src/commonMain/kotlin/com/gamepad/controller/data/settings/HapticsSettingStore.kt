// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

/** 振动提示开关持久化接口；Android 用 SharedPreferences，桌面按 profile 文件实现。 */
interface HapticsSettingStorage {
    fun read(): Boolean?
    fun write(enabled: Boolean)
}

/**
 * 手柄设置「振动提示」开关持久化（默认开启）。
 */
class HapticsSettingStore(
    private val storage: HapticsSettingStorage
) {
    var enabled: Boolean
        get() = storage.read() ?: DEFAULT_ENABLED
        set(value) {
            storage.write(value)
        }

    companion object {
        const val DEFAULT_ENABLED = true
    }
}
