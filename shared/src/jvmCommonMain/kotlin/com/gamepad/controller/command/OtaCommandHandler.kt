// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.network.WifiStatusFormatter
import com.gamepad.controller.domain.model.OtaState
import java.util.Locale

interface OtaCommandBackend {
    /** App 未运行时返回 null（OTA 状态与界面共用 ViewModel 的 OtaManager）。 */
    fun snapshot(): OtaState?
    fun startCheck()
    fun startDownload()
    fun startInstall()
}

object OtaStatusFormatter {
    private fun text(value: String?): String {
        val raw = value?.trim().orEmpty()
        return if (raw.isEmpty()) "none" else WifiStatusFormatter.quote(raw)
    }

    fun format(state: OtaState): String = buildString {
        append("current=").append(state.currentVersion.ifBlank { "?" })
        append(" checking=").append(if (state.isChecking) 1 else 0)
        append(" has_update=").append(if (state.hasUpdate) 1 else 0)
        append(" latest=").append(state.latestVersion?.takeIf { it.isNotBlank() } ?: "none")
        append(" downloading=").append(if (state.isDownloading) 1 else 0)
        append(" complete=").append(if (state.isDownloadComplete) 1 else 0)
        append(" progress=").append(String.format(Locale.ROOT, "%.2f", state.downloadProgress))
        append(" downloaded=").append(state.downloadedBytes)
        append(" size=").append(state.fileSize?.toString() ?: "none")
        append(" url_set=").append(if (state.downloadUrl.isNullOrBlank()) 0 else 1)
        append(" apk_ready=").append(if (state.apkFilePath.isNullOrBlank()) 0 else 1)
        append(" check_error=").append(text(state.checkError))
        append(" download_error=").append(text(state.downloadError))
        append(" changelog=").append(text(state.changelog))
    }
}

/**
 * 旧 OTA 设置页的隐藏广播命令，复用 ViewModel 中同一个 [OtaState]/OtaManager。
 *
 * `ota check` / `ota download` 受理后异步执行，轮询 `ota status`；`ota install`
 * 调起系统安装器。任何命令都不绕过系统安装确认。
 */
class OtaCommandHandler(
    private val backend: OtaCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("ota", "status"),
            "ota status",
            "OTA 版本检查/下载/安装状态",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("ota", "check"),
            "ota check",
            "触发 OTA 版本检查（异步，之后 ota status）",
            acceptsArgs = false
        ) { check() },
        CommandSpec(
            listOf("ota", "download"),
            "ota download",
            "下载已发现的新版本 APK（异步，之后 ota status）",
            acceptsArgs = false
        ) { download() },
        CommandSpec(
            listOf("ota", "install"),
            "ota install",
            "拉起系统安装器安装已下载 APK",
            acceptsArgs = false
        ) { install() }
    )

    private fun state(): OtaState =
        backend.snapshot()
            ?: throw CommandNotReady("App 未运行；ota 状态与界面共享，先启动 App")

    private fun status(): CommandReply = CommandReply.ok(OtaStatusFormatter.format(state()))

    private fun check(): CommandReply {
        val state = state()
        if (state.isChecking) return CommandReply.busy("ota check already running; poll: ota status")
        if (state.isDownloading) return CommandReply.busy("ota download in progress; poll: ota status")
        backend.startCheck()
        return CommandReply.ok("ota check started; poll: ota status")
    }

    private fun download(): CommandReply {
        val state = state()
        if (state.isDownloading) return CommandReply.busy("ota download already running; poll: ota status")
        if (state.isDownloadComplete) return CommandReply.ok("already downloaded; poll: ota status")
        if (!state.hasUpdate || state.downloadUrl.isNullOrBlank()) {
            throw CommandNotReady("没有可下载的更新；先 ota check 并获得 has_update=1")
        }
        backend.startDownload()
        return CommandReply.ok("ota download started; poll: ota status")
    }

    private fun install(): CommandReply {
        val state = state()
        if (!state.isDownloadComplete || state.apkFilePath.isNullOrBlank()) {
            throw CommandNotReady("没有已下载的 APK；先 ota download")
        }
        backend.startInstall()
        return CommandReply.ok("ota install requested; system installer opened; poll: ota status")
    }
}
