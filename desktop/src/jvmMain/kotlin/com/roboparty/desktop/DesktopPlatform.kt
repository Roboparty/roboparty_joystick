// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.AppInfo
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.platform.KeyValueStorage
import com.gamepad.controller.platform.PlatformStorage
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.Properties

/** 桌面平台时钟：单调时钟使用 nanoTime，墙上时钟使用 currentTimeMillis。 */
class DesktopClock : AppClock {
    private val originNanos = System.nanoTime()

    override fun uptimeMs(): Long = (System.nanoTime() - originNanos) / 1_000_000L
    override fun nowMs(): Long = System.currentTimeMillis()
}

class DesktopLogger : AppLogger {
    private fun log(level: String, tag: String, message: String, throwable: Throwable? = null) {
        val line = "${System.currentTimeMillis()} [$level] $tag: $message"
        if (throwable == null) {
            println(line)
        } else {
            println("$line: ${throwable.message}")
        }
    }

    override fun debug(tag: String, message: String) = log("D", tag, message)
    override fun info(tag: String, message: String) = log("I", tag, message)
    override fun warn(tag: String, message: String) = log("W", tag, message)
    override fun error(tag: String, message: String, throwable: Throwable?) =
        log("E", tag, message, throwable)
}

class DesktopAppInfo(override val versionName: String = DEFAULT_VERSION_NAME) : AppInfo {
    companion object {
        /** 与 Android :app versionName 保持一致。 */
        const val DEFAULT_VERSION_NAME = "1.3.0"
    }
}

/** 文件版按键值存储：每个命名空间对应 profile 目录下的 `<name>.properties`。 */
class FileKeyValueStorage(private val file: Path) : KeyValueStorage {
    private val props = Properties()

    init {
        if (Files.isRegularFile(file)) {
            Files.newBufferedReader(file, StandardCharsets.UTF_8).use { props.load(it) }
        }
    }

    @Synchronized
    override fun getString(key: String, defaultValue: String?): String? =
        props.getProperty(key, defaultValue)

    @Synchronized
    override fun putString(key: String, value: String?) {
        if (value == null) props.remove(key) else props.setProperty(key, value)
        persist()
    }

    @Synchronized
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        props.getProperty(key)?.toBooleanStrictOrNull() ?: defaultValue

    @Synchronized
    override fun putBoolean(key: String, value: Boolean) {
        props.setProperty(key, value.toString())
        persist()
    }

    @Synchronized
    override fun getInt(key: String, defaultValue: Int): Int =
        props.getProperty(key)?.toIntOrNull() ?: defaultValue

    @Synchronized
    override fun putInt(key: String, value: Int) {
        props.setProperty(key, value.toString())
        persist()
    }

    @Synchronized
    override fun getLong(key: String, defaultValue: Long): Long =
        props.getProperty(key)?.toLongOrNull() ?: defaultValue

    @Synchronized
    override fun putLong(key: String, value: Long) {
        props.setProperty(key, value.toString())
        persist()
    }

    @Synchronized
    override fun remove(key: String) {
        if (props.remove(key) != null) persist()
    }

    @Synchronized
    override fun contains(key: String): Boolean = props.containsKey(key)

    @Synchronized
    override fun clear() {
        if (props.isNotEmpty()) {
            props.clear()
            persist()
        }
    }

    private fun persist() {
        val parent = file.parent
        if (parent != null) Files.createDirectories(parent)
        val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.newBufferedWriter(tmp, StandardCharsets.UTF_8).use { writer ->
            props.store(writer, "Roboparty joystick desktop profile storage")
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

class FilePlatformStorage(private val rootDir: Path) : PlatformStorage {
    override fun open(name: String): KeyValueStorage =
        FileKeyValueStorage(rootDir.resolve("$name.properties"))
}

/**
 * 解析桌面用户数据目录：
 * Linux 使用 `$XDG_DATA_HOME` 或 `~/.local/share`，Windows 使用 `%LOCALAPPDATA%`，
 * macOS 使用 `~/Library/Application Support`。应用目录固定为 `roboparty-joystick`。
 */
fun resolveUserDataDir(
    env: Map<String, String> = System.getenv(),
    osName: String = System.getProperty("os.name").orEmpty(),
    userHome: String = System.getProperty("user.home").orEmpty()
): Path {
    val os = osName.lowercase()
    val base = when {
        os.contains("win") -> {
            env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
                ?: env["APPDATA"]?.takeIf { it.isNotBlank() }
                ?: Paths.get(userHome, "AppData", "Local").toString()
        }
        os.contains("mac") || os.contains("darwin") -> {
            Paths.get(userHome, "Library", "Application Support").toString()
        }
        else -> {
            env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }
                ?: Paths.get(userHome, ".local", "share").toString()
        }
    }
    return Paths.get(base, "roboparty-joystick")
}

/** 每个窗口 profile 独立目录：`<用户数据目录>/profiles/<profileId>`。 */
fun profileDir(profileId: String, env: Map<String, String> = System.getenv()): Path =
    resolveUserDataDir(env).resolve("profiles").resolve(profileId)
