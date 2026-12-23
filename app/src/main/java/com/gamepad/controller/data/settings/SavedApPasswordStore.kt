// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.settings

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

internal interface ApPasswordStorage {
    fun readAll(): Map<String, String>
    fun put(key: String, value: String)
    fun remove(key: String)
}

private class SharedPreferencesApPasswordStorage(
    private val context: Context
) : ApPasswordStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readAll(): Map<String, String> =
        prefs.all.mapNotNull { (key, value) ->
            if (value is String) key to value else null
        }.toMap()

    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    private companion object {
        const val PREFS_NAME = "saved_ap_passwords"
    }
}

/**
 * 机器人 AP 热点密码记忆（按 SSID）。
 *
 * 只保存用户勾选「记住密码」且真实连接成功的密码；取消勾选或密码失效时删除。
 * 密码不出现在日志/toString 中。
 */
@Singleton
class SavedApPasswordStore internal constructor(
    private val storage: ApPasswordStorage
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        SharedPreferencesApPasswordStorage(context)
    )

    fun passwordFor(ssid: String): String? {
        if (ssid.isBlank()) return null
        return storage.readAll()[key(ssid)]?.takeIf { it.isNotBlank() }
    }

    fun remember(ssid: String, password: String) {
        if (ssid.isBlank() || password.isBlank()) return
        storage.put(key(ssid), password)
    }

    fun forget(ssid: String) {
        if (ssid.isBlank()) return
        storage.remove(key(ssid))
    }

    fun savedSsids(): Set<String> =
        storage.readAll().keys.mapNotNull { key ->
            if (key.startsWith(KEY_PREFIX)) key.removePrefix(KEY_PREFIX).takeIf { it.isNotBlank() } else null
        }.toSet()

    private fun key(ssid: String): String = KEY_PREFIX + ssid

    private companion object {
        const val KEY_PREFIX = "ssid:"
    }
}
