// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.PlatformStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 开发者模式与虚拟调试状态开关的持久化状态（可被界面与广播命令共享观察）。 */
class DeveloperModeStore(
    private val storage: KeyValueStorage
) {
    constructor(platformStorage: PlatformStorage) : this(platformStorage.open(PREFS_NAME))

    private val _enabled = MutableStateFlow(storage.getBoolean(KEY_ENABLED, false))
    val enabledFlow: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _showVirtualDebug = MutableStateFlow(storage.getBoolean(KEY_SHOW_DEBUG, false))
    val showVirtualDebugFlow: StateFlow<Boolean> = _showVirtualDebug.asStateFlow()

    var enabled: Boolean
        get() = _enabled.value
        set(value) {
            storage.putBoolean(KEY_ENABLED, value)
            _enabled.value = value
        }

    var showVirtualDebug: Boolean
        get() = _showVirtualDebug.value
        set(value) {
            storage.putBoolean(KEY_SHOW_DEBUG, value)
            _showVirtualDebug.value = value
        }

    companion object {
        const val PREFS_NAME = "developer_mode"
        const val KEY_ENABLED = "enabled"
        const val KEY_SHOW_DEBUG = "show_virtual_debug"
    }
}
