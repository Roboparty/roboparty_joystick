// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import java.util.Locale
import kotlin.math.abs

/** 当前窗口 3D 舞台调试快照（只读，不伪造状态；无舞台时 backend 返回 null）。 */
data class StageDebugSnapshot(
    val scene: String,
    val lifecycle: String,
    val frames: Long,
    val widthPx: Int,
    val heightPx: Int,
    val viewYaw: Double,
    val viewPitch: Double,
    val viewZoom: Double,
    val viewPan: Double,
    val sceneStateCode: Int,
    val driveX: Float,
    val driveY: Float,
    val driveYaw: Float,
    val created: Int,
    val destroyed: Int
)

/** `stage status` 后端：桌面窗口提供真实原生舞台状态；Android 不注入（命令不暴露）。 */
interface StageCommandBackend {
    fun snapshot(): StageDebugSnapshot?
}

object StageStatusFormatter {
    private fun fmt(value: Double): String {
        val normalized = if (abs(value) < 0.0005) 0.0 else value
        return String.format(Locale.US, "%.3f", normalized)
    }

    fun format(snapshot: StageDebugSnapshot): String =
        "active=1 scene=${snapshot.scene.lowercase()} lifecycle=${snapshot.lifecycle.lowercase()} " +
            "frames=${snapshot.frames} size=${snapshot.widthPx}x${snapshot.heightPx} " +
            "view_yaw=${fmt(snapshot.viewYaw)} view_pitch=${fmt(snapshot.viewPitch)} " +
            "view_zoom=${fmt(snapshot.viewZoom)} view_pan=${fmt(snapshot.viewPan)} " +
            "scene_state=${snapshot.sceneStateCode} " +
            "drive_x=${fmt(snapshot.driveX.toDouble())} " +
            "drive_y=${fmt(snapshot.driveY.toDouble())} " +
            "drive_yaw=${fmt(snapshot.driveYaw.toDouble())} " +
            "created=${snapshot.created} destroyed=${snapshot.destroyed}"
}

/**
 * 只读舞台诊断命令 `stage status`：用于无坐标 UI 验证确认原生渲染是否活跃、
 * 视角/驱动状态与切页释放/重建次数；不做任何写操作，也不在界面增加可见控件。
 */
class StageCommandHandler(
    private val backend: StageCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("stage", "status"),
            "stage status",
            "当前窗口原生 3D 舞台状态（只读诊断）",
            acceptsArgs = false
        ) { status() }
    )

    private fun status(): CommandReply {
        val snapshot = backend.snapshot()
            ?: return CommandReply.ok("active=0")
        return CommandReply.ok(StageStatusFormatter.format(snapshot))
    }
}
