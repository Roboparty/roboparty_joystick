// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualTargets

data class VirtualRobotRow(
    val id: String,
    val name: String,
    val model: String,
    val paired: Boolean,
    val method: String,
    val code: String,
    val colors: List<String>
)

/** 开发者/虚拟机器人广播命令所需的后端能力；抽成接口便于纯 JVM 单测。 */
interface DeveloperCommandBackend {
    fun devEnabled(): Boolean
    fun showVirtualDebug(): Boolean
    fun setDevEnabled(enabled: Boolean)
    fun setShowVirtualDebug(enabled: Boolean)
    fun rows(): List<VirtualRobotRow>
    fun add(name: String): VirtualRobotRow
    fun rename(id: String, name: String): VirtualRobotRow?
    fun remove(id: String): Boolean
    fun clear(): Int
    /** null = 不存在；true/false 表示已配对/未配对。 */
    fun select(id: String): Boolean?
    fun refreshPrompt(id: String): VirtualRobotRow?
    fun currentRobot(): VirtualRobotRow?
    fun debug(robotId: String): VirtualRobotDebugState?
    fun onChanged()
}

/** 开发者模式与虚拟机器人管理广播命令（仅 debug 入口暴露）。 */
class DeveloperCommandHandler(
    private val backend: DeveloperCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("dev", "status"),
            "dev status",
            "开发者模式与模拟调试显示状态",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("dev", "on"),
            "dev on",
            "开启开发者模式（等同设置→关于应用连续点版本 10 次）",
            acceptsArgs = false
        ) { setDev(true) },
        CommandSpec(
            listOf("dev", "off"),
            "dev off",
            "关闭开发者模式（断开虚拟连接并隐藏入口/虚拟设备）",
            acceptsArgs = false
        ) { setDev(false) },
        CommandSpec(
            listOf("virtual", "list"),
            "virtual list",
            "列出本机虚拟机器人",
            acceptsArgs = false
        ) { list() },
        CommandSpec(
            listOf("virtual", "add"),
            "virtual add [name]",
            "添加一台虚拟机器人（型号固定 RP1.3，留空用默认名，自动生成配对提示）"
        ) { add(it) },
        CommandSpec(
            listOf("virtual", "rename"),
            "virtual rename <id> <name>",
            "重命名虚拟机器人"
        ) { rename(it) },
        CommandSpec(
            listOf("virtual", "remove"),
            "virtual remove <id>",
            "删除虚拟机器人及其本机绑定"
        ) { remove(it) },
        CommandSpec(
            listOf("virtual", "clear"),
            "virtual clear",
            "清除全部虚拟机器人及其本机绑定",
            acceptsArgs = false
        ) { clear() },
        CommandSpec(
            listOf("virtual", "select"),
            "virtual select <id>",
            "选择虚拟机器人作为当前目标（现有 pair/connect 等命令作用于它）"
        ) { select(it) },
        CommandSpec(
            listOf("virtual", "refresh"),
            "virtual refresh <id>",
            "手动刷新虚拟配对提示（生成新灯色序列或 6 位码）"
        ) { refresh(it) },
        CommandSpec(
            listOf("virtual", "prompt"),
            "virtual prompt [id]",
            "查看当前虚拟配对提示（灯色序列或 6 位码）"
        ) { prompt(it) },
        CommandSpec(
            listOf("virtual", "status"),
            "virtual status [id]",
            "查看虚拟连接/租约/本体状态/控制帧计数/最近输入与停止回执"
        ) { status(it) }
    )

    private fun status(): CommandReply {
        val current = backend.currentRobot()?.id ?: "none"
        return CommandReply.ok(
            "enabled=${if (backend.devEnabled()) 1 else 0} " +
                "show_debug=${if (backend.showVirtualDebug()) 1 else 0} " +
                "selected=$current"
        )
    }

    private fun setDev(enabled: Boolean): CommandReply {
        backend.setDevEnabled(enabled)
        backend.onChanged()
        return CommandReply.ok(
            "developer_mode=${if (enabled) 1 else 0} " +
                "note=" + if (enabled) "virtual devices visible" else "virtual connection disconnected; devices hidden"
        )
    }

    private fun list(): CommandReply {
        val rows = backend.rows()
        if (rows.isEmpty()) return CommandReply.ok("robots=0")
        return CommandReply.ok(
            buildString {
                append("robots=").append(rows.size)
                rows.forEach { row ->
                    append('\n')
                    append("id=").append(row.id)
                    append(" name=").append(row.name)
                    append(" model=").append(row.model)
                    append(" paired=").append(if (row.paired) 1 else 0)
                    append(" method=").append(row.method)
                }
            }
        )
    }

    private fun add(rest: List<String>): CommandReply {
        val name = rest.joinToString(" ").trim()
        return try {
            val row = backend.add(name)
            backend.onChanged()
            CommandReply.ok("added id=${row.id} name=${row.name} model=${row.model}")
        } catch (e: IllegalArgumentException) {
            throw CommandBadArgs(e.message ?: "名称无效")
        }
    }

    private fun rename(rest: List<String>): CommandReply {
        if (rest.size < 2) throw CommandBadArgs("用法: virtual rename <id> <name>")
        val id = rest[0]
        val name = rest.drop(1).joinToString(" ").trim()
        return try {
            val row = backend.rename(id, name)
                ?: return CommandReply.failed("virtual robot not found: $id")
            backend.onChanged()
            CommandReply.ok("renamed id=${row.id} name=${row.name}")
        } catch (e: IllegalArgumentException) {
            throw CommandBadArgs(e.message ?: "名称无效")
        }
    }

    private fun remove(rest: List<String>): CommandReply {
        val id = rest.singleOrNull() ?: throw CommandBadArgs("用法: virtual remove <id>")
        if (!backend.remove(id)) return CommandReply.failed("virtual robot not found: $id")
        backend.onChanged()
        return CommandReply.ok("removed id=$id")
    }

    private fun clear(): CommandReply {
        val count = backend.clear()
        backend.onChanged()
        return CommandReply.ok("cleared=$count")
    }

    private fun select(rest: List<String>): CommandReply {
        val id = rest.singleOrNull() ?: throw CommandBadArgs("用法: virtual select <id>")
        val paired = backend.select(id) ?: return CommandReply.failed("virtual robot not found: $id")
        backend.onChanged()
        val row = backend.rows().firstOrNull { it.id == id }
        return CommandReply.ok(
            "selected id=$id name=${row?.name ?: "-"} paired=${if (paired) 1 else 0} " +
                "host=${VirtualTargets.host(id)}"
        )
    }

    private fun refresh(rest: List<String>): CommandReply {
        val id = rest.singleOrNull() ?: throw CommandBadArgs("用法: virtual refresh <id>")
        val row = backend.refreshPrompt(id)
            ?: return CommandReply.failed("virtual robot not found: $id")
        backend.onChanged()
        return CommandReply.ok("refreshed ${formatPrompt(row)}")
    }

    private fun prompt(rest: List<String>): CommandReply {
        val row = when (rest.size) {
            0 -> backend.currentRobot()
            else -> {
                val id = rest.singleOrNull() ?: throw CommandBadArgs("用法: virtual prompt [id]")
                backend.rows().firstOrNull { it.id == id }
            }
        } ?: return CommandReply.failed("未选择虚拟机器人；先 virtual select <id>")
        return CommandReply.ok(formatPrompt(row))
    }

    private fun status(rest: List<String>): CommandReply {
        if (rest.size > 1) throw CommandBadArgs("用法: virtual status [id]")
        val row = if (rest.isEmpty()) {
            backend.currentRobot()
        } else {
            backend.rows().firstOrNull { it.id == rest[0] }
        } ?: return CommandReply.failed("未选择虚拟机器人；先 virtual select <id>")
        val debug = backend.debug(row.id)
            ?: return CommandReply.failed("virtual robot not found: ${row.id}")
        return CommandReply.ok(
            "id=${row.id} name=${row.name} connected=${if (debug.connected) 1 else 0} " +
                "lease=${debug.lease} body=${debug.bodyState} frames=${debug.frameCount} " +
                "last_input=\"${debug.lastInput}\" stop=${debug.lastStopReceipt} " +
                "policy=${debug.policy} telemetry=${debug.telemetry} skill=${debug.skill} " +
                "protection=${debug.protection} state_fault=${debug.stateFault} " +
                "stop_mode=${debug.stopMode} link=${debug.link} takeover=${debug.takeover}"
        )
    }

    private fun formatPrompt(row: VirtualRobotRow): String =
        if (row.method == "code") {
            "id=${row.id} method=code code=${row.code}"
        } else {
            "id=${row.id} method=color colors=${row.colors.joinToString(",")}"
        }
}
