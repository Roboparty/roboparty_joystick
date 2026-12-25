// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.platform

/**
 * 共享层只依赖这里的平台接口；Android 与桌面分别提供实现。
 *
 * 本票先落地存储、时钟/日志、包信息/版本这几个最小接口，后续按需扩展
 * 网络、输入、振动、原生 3D 宿主等适配器。
 */

/** 按键值存储（Android 用 SharedPreferences，桌面用 profile 目录下的文件）。 */
interface KeyValueStorage {
    fun getString(key: String, defaultValue: String? = null): String?
    fun putString(key: String, value: String?)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getInt(key: String, defaultValue: Int = 0): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, defaultValue: Long = 0L): Long
    fun putLong(key: String, value: Long)
    fun remove(key: String)
    fun contains(key: String): Boolean
    fun clear()
}

/** 按命名空间打开存储：Android 对应 SharedPreferences 文件名，桌面对应 profile 下的文件。 */
interface PlatformStorage {
    fun open(name: String): KeyValueStorage
}

interface AppClock {
    /** 单调时钟（用于手势/超时计时），单位毫秒。 */
    fun uptimeMs(): Long

    /** 墙上时钟，单位毫秒。 */
    fun nowMs(): Long
}

interface AppLogger {
    fun debug(tag: String, message: String)
    fun info(tag: String, message: String)
    fun warn(tag: String, message: String)
    fun error(tag: String, message: String, throwable: Throwable? = null)
}

/** 应用包信息/版本；关于应用页与后续设备信息页共用。 */
interface AppInfo {
    val versionName: String
}
