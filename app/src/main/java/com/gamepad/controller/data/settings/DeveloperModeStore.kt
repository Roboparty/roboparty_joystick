// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

internal interface DeveloperModeStorage {
    fun readEnabled(): Boolean
    fun writeEnabled(enabled: Boolean)
    fun readShowVirtualDebug(): Boolean
    fun writeShowVirtualDebug(enabled: Boolean)
}

private class SharedPreferencesDeveloperModeStorage(
    context: Context
) : DeveloperModeStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)
    override fun writeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    override fun readShowVirtualDebug(): Boolean = prefs.getBoolean(KEY_SHOW_DEBUG, false)
    override fun writeShowVirtualDebug(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_DEBUG, enabled).apply()
    }

    private companion object {
        const val PREFS_NAME = "developer_mode"
        const val KEY_ENABLED = "enabled"
        const val KEY_SHOW_DEBUG = "show_virtual_debug"
    }
}

/** 开发者模式与虚拟调试状态开关的持久化状态（可被界面与广播命令共享观察）。 */
@Singleton
class DeveloperModeStore internal constructor(
    private val storage: DeveloperModeStorage
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        SharedPreferencesDeveloperModeStorage(context)
    )

    private val _enabled = MutableStateFlow(storage.readEnabled())
    val enabledFlow: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _showVirtualDebug = MutableStateFlow(storage.readShowVirtualDebug())
    val showVirtualDebugFlow: StateFlow<Boolean> = _showVirtualDebug.asStateFlow()

    var enabled: Boolean
        get() = _enabled.value
        set(value) {
            storage.writeEnabled(value)
            _enabled.value = value
        }

    var showVirtualDebug: Boolean
        get() = _showVirtualDebug.value
        set(value) {
            storage.writeShowVirtualDebug(value)
            _showVirtualDebug.value = value
        }
}
