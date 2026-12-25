// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.platform

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import com.gamepad.controller.BuildConfig

/** Android 真实存储实现：沿用 SharedPreferences，命名空间对应文件名。 */
class SharedPreferencesKeyValueStorage(
    context: Context,
    name: String
) : KeyValueStorage {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun putString(key: String, value: String?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getInt(key: String, defaultValue: Int): Int =
        prefs.getInt(key, defaultValue)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        prefs.getLong(key, defaultValue)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun clear() {
        prefs.edit().clear().apply()
    }
}

class AndroidPlatformStorage(private val context: Context) : PlatformStorage {
    override fun open(name: String): KeyValueStorage =
        SharedPreferencesKeyValueStorage(context, name)
}

class AndroidAppClock : AppClock {
    override fun uptimeMs(): Long = SystemClock.uptimeMillis()
    override fun nowMs(): Long = System.currentTimeMillis()
}

class AndroidAppLogger : AppLogger {
    override fun debug(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun info(tag: String, message: String) {
        Log.i(tag, message)
    }

    override fun warn(tag: String, message: String) {
        Log.w(tag, message)
    }

    override fun error(tag: String, message: String, throwable: Throwable?) {
        if (throwable == null) Log.e(tag, message) else Log.e(tag, message, throwable)
    }
}

class AndroidAppInfo : AppInfo {
    override val versionName: String get() = BuildConfig.VERSION_NAME
}
