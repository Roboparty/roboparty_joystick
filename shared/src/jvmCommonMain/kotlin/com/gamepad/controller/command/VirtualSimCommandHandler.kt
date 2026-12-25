// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.virtual.VirtualRobotSimMath
import com.gamepad.controller.data.virtual.VirtualRobotSimSnapshot
import com.gamepad.controller.data.virtual.VirtualRobotTelemetry
import com.gamepad.controller.data.virtual.VirtualStateFault
import com.gamepad.controller.data.virtual.VirtualStopMode
import com.gamepad.controller.domain.model.TakeoverStatus
import java.util.Locale

/**
 * 虚拟机器人可控模拟的共享调试命令（Android adb 与桌面 CLI/HTTP 共用同一实现）。
 *
 * 所有异常/特殊状态只由这些显式命令注入；默认保持正常连接/推理/策略/停止回执，
 * 不随机造假、不自动故障。目标为当前虚拟机器人或 `--id <id>` 指定机器人。
 */
class VirtualSimCommandHandler(
    private val developer: DeveloperCommandBackend,
    private val channel: VirtualControlChannel?
) {

    fun specs(): List<CommandSpec> = listOf(
        // ---- 遥测 ----
        CommandSpec(
            listOf("virtual", "telemetry", "status"),
            "virtual telemetry status [--id ID]",
            "查看虚拟机器人遥测（电池/IMU/电机摘要；默认 none）"
        ) { telemetryStatus(it) },
        CommandSpec(
            listOf("virtual", "telemetry", "battery"),
            "virtual telemetry battery <0..100> [--voltage V] [--current A] [--temp C] [--id ID]",
            "注入虚拟遥测电池 SOC/电压/电流/温度（显式调试）"
        ) { telemetryBattery(it) },
        CommandSpec(
            listOf("virtual", "telemetry", "imu"),
            "virtual telemetry imu [--roll D] [--pitch D] [--yaw D] [--temp C] [--id ID]",
            "注入虚拟遥测 IMU 欧拉角（度）与温度（显式调试）"
        ) { telemetryImu(it) },
        CommandSpec(
            listOf("virtual", "telemetry", "motors"),
            "virtual telemetry motors [<count>] [--temp C] [--error-code N] [--mode N] [--id ID]",
            "注入虚拟遥测电机摘要（数量默认 4，错误码默认 0，模式默认 1）"
        ) { telemetryMotors(it) },
        CommandSpec(
            listOf("virtual", "telemetry", "reset"),
            "virtual telemetry reset [--id ID]",
            "清除虚拟机器人遥测注入（恢复默认 none）"
        ) { telemetryReset(it) },

        // ---- 技能 ----
        CommandSpec(
            listOf("virtual", "skill", "status"),
            "virtual skill status [--id ID]",
            "查看虚拟技能目录/当前动作/进度/完成/锁定状态"
        ) { skillStatus(it) },
        CommandSpec(
            listOf("virtual", "skill", "catalog"),
            "virtual skill catalog [list|set <id...>|default|clear] [--id ID]",
            "设置/查看/清除虚拟技能目录（默认无目录）"
        ) { skillCatalog(it) },
        CommandSpec(
            listOf("virtual", "skill", "run"),
            "virtual skill run <skillId> [--progress 0..1] [--id ID]",
            "让虚拟机器人执行技能（需先设置技能目录并处于推理态）"
        ) { skillRun(it) },
        CommandSpec(
            listOf("virtual", "skill", "progress"),
            "virtual skill progress <0..1> [--id ID]",
            "设置虚拟技能播放进度（0=开始，1=完成保持末帧）"
        ) { skillProgress(it) },
        CommandSpec(
            listOf("virtual", "skill", "complete"),
            "virtual skill complete [--id ID]",
            "模拟虚拟技能执行完成（进度 1.0，保持末帧锁定）"
        ) { skillComplete(it) },
        CommandSpec(
            listOf("virtual", "skill", "abort"),
            "virtual skill abort [--id ID]",
            "模拟虚拟技能中止/返回初始策略（清空 active_skill）"
        ) { skillAbort(it) },
        CommandSpec(
            listOf("virtual", "skill", "reset"),
            "virtual skill reset [--id ID]",
            "清除虚拟技能目录与当前动作/进度"
        ) { skillReset(it) },

        // ---- 状态/保护/推理 ----
        CommandSpec(
            listOf("virtual", "state", "status"),
            "virtual state status [--id ID]",
            "查看虚拟机器人本体/状态过期未知/保护/推理快照"
        ) { stateStatus(it) },
        CommandSpec(
            listOf("virtual", "state", "normal"),
            "virtual state normal [--id ID]",
            "清除注入的状态过期/未知（恢复新鲜状态）"
        ) { stateNormal(it) },
        CommandSpec(
            listOf("virtual", "state", "stale"),
            "virtual state stale [--id ID]",
            "注入 SkillState.stale=true（状态过期）"
        ) { stateFault(it, VirtualStateFault.STALE) },
        CommandSpec(
            listOf("virtual", "state", "unknown"),
            "virtual state unknown [--id ID]",
            "注入本体状态未知（SkillState.state=unknown）"
        ) { stateFault(it, VirtualStateFault.UNKNOWN) },
        CommandSpec(
            listOf("virtual", "state", "body"),
            "virtual state body <disabled|enabled|reset|inference> [--policy P] [--id ID]",
            "设置虚拟机器人本体状态（需已连接）"
        ) { stateBody(it) },
        CommandSpec(
            listOf("virtual", "state", "protection"),
            "virtual state protection <none|protecting|disabled|protect_failed|unknown> [--id ID]",
            "注入报错保护状态（none/处理中/已失能/保护失败/未知）"
        ) { stateProtection(it, "protection") },
        CommandSpec(
            listOf("virtual", "state", "protect"),
            "virtual state protect <none|protecting|disabled|protect_failed|unknown> [--id ID]",
            "同 virtual state protection"
        ) { stateProtection(it, "protect") },
        CommandSpec(
            listOf("virtual", "inference", "status"),
            "virtual inference status [--id ID]",
            "查看虚拟推理进程状态与当前策略"
        ) { inferenceStatus(it) },
        CommandSpec(
            listOf("virtual", "inference", "start"),
            "virtual inference start [--policy P] [--id ID]",
            "启动/重启虚拟推理（默认 default；更新 started_at_ms）"
        ) { inferenceStart(it) },
        CommandSpec(
            listOf("virtual", "inference", "stop"),
            "virtual inference stop [--id ID]",
            "停止虚拟推理（回到已复位待推理）"
        ) { inferenceStop(it) },
        CommandSpec(
            listOf("virtual", "inference", "policy"),
            "virtual inference policy <policy> [--id ID]",
            "切换虚拟推理策略（default/amp/soft 等，需处于推理态）"
        ) { inferencePolicy(it) },

        // ---- 断连/恢复 ----
        CommandSpec(
            listOf("virtual", "link", "status"),
            "virtual link status [--id ID]",
            "查看虚拟连接与注入断连状态"
        ) { linkStatus(it) },
        CommandSpec(
            listOf("virtual", "link", "drop"),
            "virtual link drop [--id ID]",
            "注入虚拟链路断连（需已连接；本地进入断连/状态未知）"
        ) { linkDrop(it) },
        CommandSpec(
            listOf("virtual", "link", "restore"),
            "virtual link restore [--id ID]",
            "恢复注入断连的虚拟连接（重新连接并发布新鲜状态）"
        ) { linkRestore(it) },

        // ---- 租约/接管 ----
        CommandSpec(
            listOf("virtual", "lease", "status"),
            "virtual lease status [--id ID]",
            "查看虚拟租约与接管请求/结果"
        ) { leaseStatus(it) },
        CommandSpec(
            listOf("virtual", "lease", "lost"),
            "virtual lease lost [--id ID]",
            "注入租约被回收 LOST（需已连接；不自动抢回）"
        ) { leaseSet(it, "LOST") },
        CommandSpec(
            listOf("virtual", "lease", "busy"),
            "virtual lease busy [--id ID]",
            "注入租约被其他控制端占用 BUSY（需已连接）"
        ) { leaseSet(it, "BUSY") },
        CommandSpec(
            listOf("virtual", "lease", "held"),
            "virtual lease held [--id ID]",
            "恢复虚拟租约 HELD（需已连接）"
        ) { leaseSet(it, "HELD") },
        CommandSpec(
            listOf("virtual", "lease", "release"),
            "virtual lease release [--id ID]",
            "释放虚拟控制权（IDLE，需已连接）"
        ) { leaseSet(it, "RELEASE") },
        CommandSpec(
            listOf("virtual", "lease", "takeover"),
            "virtual lease takeover [--from NAME] [--request-id ID] [--id ID]",
            "注入别台掌机接管请求（配合 takeover accept/reject）"
        ) { leaseTakeover(it) },
        CommandSpec(
            listOf("virtual", "lease", "outcome"),
            "virtual lease outcome <waiting|accepted|rejected|expired|released|cancelled|superseded> [--request-id ID] [--message TEXT] [--id ID]",
            "注入请求方接管结果状态"
        ) { leaseOutcome(it) },
        CommandSpec(
            listOf("virtual", "lease", "clear"),
            "virtual lease clear [--id ID]",
            "清除虚拟接管请求/结果提示"
        ) { leaseClear(it) },

        // ---- 停止 ----
        CommandSpec(
            listOf("virtual", "stop", "status"),
            "virtual stop status [--id ID]",
            "查看虚拟停止注入模式"
        ) { stopStatus(it) },
        CommandSpec(
            listOf("virtual", "stop", "normal"),
            "virtual stop normal [--id ID]",
            "恢复虚拟停止正常回执（received→stopped）"
        ) { stopSet(it, VirtualStopMode.NORMAL) },
        CommandSpec(
            listOf("virtual", "stop", "fail"),
            "virtual stop fail [--id ID]",
            "注入停止失败回执（received→failed，未确认）"
        ) { stopSet(it, VirtualStopMode.FAIL) },
        CommandSpec(
            listOf("virtual", "stop", "unreachable"),
            "virtual stop unreachable [--id ID]",
            "注入停止请求无法送达（下一次停止发送失败）"
        ) { stopSet(it, VirtualStopMode.UNREACHABLE) },

        // ---- 重置 ----
        CommandSpec(
            listOf("virtual", "reset"),
            "virtual reset [--id ID]",
            "重置指定/当前虚拟机器人的全部模拟注入并恢复正常状态"
        ) { resetAll(it) }
    )

    // ==================== 目标/连接校验 ====================

    private fun withTarget(
        rest: List<String>,
        knownFlags: Set<String> = emptySet(),
        block: (VirtualControlChannel, String, CmdArgs) -> CommandReply
    ): CommandReply {
        val args = CmdArgs.parse(rest, knownFlags + "id")
        val ch = channel ?: return CommandReply.failed("当前未配置虚拟机器人控制通道")
        val explicit = args.flag("id")?.trim()?.takeIf { it.isNotEmpty() }
        val id = explicit ?: developer.currentRobot()?.id
            ?: return CommandReply.failed("未选择虚拟机器人；先 virtual select <id>")
        if (developer.rows().none { it.id == id }) {
            return CommandReply.failed("virtual robot not found: $id")
        }
        return block(ch, id, args)
    }

    private fun requireActive(ch: VirtualControlChannel, id: String): CommandReply? {
        if (ch.activeRobotId != id) {
            return CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
        }
        return null
    }

    private fun noPositional(args: CmdArgs, usage: String) {
        if (args.positional.isNotEmpty()) {
            throw CommandBadArgs("多余参数: ${args.positional.joinToString(" ")}（用法: $usage）")
        }
    }

    // ==================== 遥测 ====================

    private fun telemetryStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual telemetry status [--id ID]")
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(formatTelemetry(snapshot, snapshot.telemetry, "source=virtual"))
    }

    private fun telemetryBattery(rest: List<String>): CommandReply =
        withTarget(rest, setOf("voltage", "current", "temp")) { ch, id, args ->
            if (args.positional.size != 1) {
                throw CommandBadArgs(
                    "用法: virtual telemetry battery <0..100> [--voltage V] [--current A] [--temp C] [--id ID]"
                )
            }
            val soc = parseFloat(args.positional.single(), "soc")
            requireRange(soc, 0f, 100f, "soc 范围是 0..100")
            val voltage = args.floatFlag("voltage") ?: VirtualRobotSimMath.DEFAULT_BATTERY_VOLTAGE
            val current = args.floatFlag("current") ?: VirtualRobotSimMath.DEFAULT_BATTERY_CURRENT
            val temp = args.floatFlag("temp") ?: VirtualRobotSimMath.DEFAULT_TEMPERATURE
            requireFinite(voltage, "voltage")
            requireFinite(current, "current")
            requireFinite(temp, "temp")
            if (voltage < 0f) throw CommandBadArgs("--voltage 不能为负: $voltage")
            ch.simSetBattery(id, soc, voltage, current, temp)
            val snapshot = ch.simSnapshot(id)
            CommandReply.ok(formatTelemetry(snapshot, snapshot.telemetry, "set=battery"))
        }

    private fun telemetryImu(rest: List<String>): CommandReply =
        withTarget(rest, setOf("roll", "pitch", "yaw", "temp")) { ch, id, args ->
            noPositional(args, "virtual telemetry imu [--roll D] [--pitch D] [--yaw D] [--temp C] [--id ID]")
            val roll = args.floatFlag("roll") ?: 0f
            val pitch = args.floatFlag("pitch") ?: 0f
            val yaw = args.floatFlag("yaw") ?: 0f
            val temp = args.floatFlag("temp") ?: VirtualRobotSimMath.DEFAULT_IMU_TEMP
            requireFinite(roll, "roll")
            requireFinite(pitch, "pitch")
            requireFinite(yaw, "yaw")
            requireFinite(temp, "temp")
            ch.simSetImu(id, roll, pitch, yaw, temp)
            val snapshot = ch.simSnapshot(id)
            CommandReply.ok(formatTelemetry(snapshot, snapshot.telemetry, "set=imu"))
        }

    private fun telemetryMotors(rest: List<String>): CommandReply =
        withTarget(rest, setOf("temp", "error-code", "mode")) { ch, id, args ->
            if (args.positional.size > 1) {
                throw CommandBadArgs(
                    "用法: virtual telemetry motors [<count>] [--temp C] [--error-code N] [--mode N] [--id ID]"
                )
            }
            val count = args.positional.singleOrNull()?.let {
                val parsed = it.toIntOrNull() ?: throw CommandBadArgs("电机数量需要整数: $it")
                parsed
            } ?: VirtualRobotSimMath.DEFAULT_MOTOR_COUNT
            if (count !in 1..32) throw CommandBadArgs("电机数量范围是 1..32: $count")
            val temp = args.floatFlag("temp") ?: VirtualRobotSimMath.DEFAULT_TEMPERATURE
            requireFinite(temp, "temp")
            val errorCode = args.intFlag("error-code") ?: 0
            if (errorCode !in 0..255) throw CommandBadArgs("--error-code 范围是 0..255: $errorCode")
            val mode = args.intFlag("mode") ?: 1
            if (mode !in 0..3) throw CommandBadArgs("--mode 范围是 0..3: $mode")
            ch.simSetMotors(id, count, temp, errorCode, mode)
            val snapshot = ch.simSnapshot(id)
            CommandReply.ok(formatTelemetry(snapshot, snapshot.telemetry, "set=motors"))
        }

    private fun telemetryReset(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual telemetry reset [--id ID]")
        ch.simClearTelemetry(id)
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(formatTelemetry(snapshot, snapshot.telemetry, "source=virtual"))
    }

    private fun formatTelemetry(
        snapshot: VirtualRobotSimSnapshot,
        telemetry: VirtualRobotTelemetry,
        suffix: String
    ): String {
        val battery = telemetry.battery
        val imu = telemetry.imu
        val euler = imu?.euler
        val motors = telemetry.motors
        return buildString {
            append("id=").append(snapshot.robotId)
            append(" battery=").append(if (battery != null) 1 else 0)
            append(" soc=").append(battery?.soc?.let { fmt(it, 1) } ?: "none")
            append(" voltage=").append(battery?.voltage?.let { fmt(it, 2) } ?: "none")
            append(" current=").append(battery?.current?.let { fmt(it, 2) } ?: "none")
            append(" temp=").append(battery?.temp?.let { fmt(it, 1) } ?: "none")
            append(" imu=").append(if (imu != null) 1 else 0)
            append(" roll=").append(euler?.roll?.let { fmt(it, 1) } ?: "none")
            append(" pitch=").append(euler?.pitch?.let { fmt(it, 1) } ?: "none")
            append(" yaw=").append(euler?.yaw?.let { fmt(it, 1) } ?: "none")
            append(" imu_temp=").append(imu?.temp?.let { fmt(it, 1) } ?: "none")
            append(" motors=").append(motors.size)
            append(" motor_count=").append(telemetry.motorCount)
            append(" motor_error=").append(motors.firstOrNull()?.errorCode?.toString() ?: "none")
            append(" motor_mode=").append(motors.firstOrNull()?.mode?.toString() ?: "none")
            append(" motor_temp=").append(motors.firstOrNull()?.temperature?.let { fmt(it, 1) } ?: "none")
            append(' ').append(suffix)
        }
    }

    // ==================== 技能 ====================

    private fun skillStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual skill status [--id ID]")
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(formatSkill(snapshot))
    }

    private fun skillCatalog(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        val tokens = args.positional
        val action = tokens.firstOrNull()?.lowercase(Locale.ROOT)
        when {
            action == null || action == "list" || action == "show" || action == "status" -> {
                if (tokens.size > 1) throw CommandBadArgs("用法: virtual skill catalog [list|set <id...>|default|clear] [--id ID]")
                val snapshot = ch.simSnapshot(id)
                CommandReply.ok(formatSkillCatalog(snapshot))
            }
            action == "set" -> {
                val ids = tokens.drop(1).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (ids.isEmpty()) throw CommandBadArgs("用法: virtual skill catalog set <id...> [--id ID]")
                ids.forEach { validateSkillId(it) }
                ch.simSetSkillCatalog(id, ids)
                val snapshot = ch.simSnapshot(id)
                CommandReply.ok(formatSkillCatalog(snapshot))
            }
            action == "default" -> {
                if (tokens.size > 1) throw CommandBadArgs("用法: virtual skill catalog default [--id ID]")
                ch.simSetSkillCatalog(id, DEFAULT_SKILL_CATALOG)
                val snapshot = ch.simSnapshot(id)
                CommandReply.ok(formatSkillCatalog(snapshot))
            }
            action == "clear" -> {
                if (tokens.size > 1) throw CommandBadArgs("用法: virtual skill catalog clear [--id ID]")
                ch.simSetSkillCatalog(id, null)
                val snapshot = ch.simSnapshot(id)
                CommandReply.ok(formatSkillCatalog(snapshot))
            }
            else -> throw CommandBadArgs("未知 action: $action（list|set <id...>|default|clear）")
        }
    }

    private fun skillRun(rest: List<String>): CommandReply =
        withTarget(rest, setOf("progress")) { ch, id, args ->
            if (args.positional.size != 1) {
                throw CommandBadArgs("用法: virtual skill run <skillId> [--progress 0..1] [--id ID]")
            }
            val skillId = args.positional.single().trim()
            validateSkillId(skillId)
            val initial = args.floatFlag("progress")?.also {
                requireRange(it, 0f, 1f, "--progress 范围是 0..1")
            }
            requireActive(ch, id)?.let { return@withTarget it }
            val result = ch.simExecuteSkill(id, skillId, initial)
                ?: return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
            if (!result.accepted || result.code != 0) {
                return@withTarget CommandReply.failed(
                    "skill execute rejected code=${result.code}: ${result.message}"
                )
            }
            val snapshot = ch.simSnapshot(id)
            CommandReply.ok(
                "id=$id started skill=${snapshot.activeSkill} " +
                    "progress=${fmt(snapshot.playbackProgress, 2)} state=${skillStateLabel(snapshot)}"
            )
        }

    private fun skillProgress(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        if (args.positional.size != 1) {
            throw CommandBadArgs("用法: virtual skill progress <0..1> [--id ID]")
        }
        val progress = parseFloat(args.positional.single(), "progress")
        requireRange(progress, 0f, 1f, "progress 范围是 0..1")
        requireActive(ch, id)?.let { return@withTarget it }
        if (!ch.simSkillProgress(id, progress)) {
            return@withTarget CommandReply.failed("当前没有活动技能；先 virtual skill run <skillId>")
        }
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(
            "id=$id active=${snapshot.activeSkill} progress=${fmt(snapshot.playbackProgress, 2)} " +
                "state=${skillStateLabel(snapshot)} locked=${if (snapshot.skillLocked) 1 else 0}"
        )
    }

    private fun skillComplete(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual skill complete [--id ID]")
        requireActive(ch, id)?.let { return@withTarget it }
        if (!ch.simSkillComplete(id)) {
            return@withTarget CommandReply.failed("当前没有活动技能；先 virtual skill run <skillId>")
        }
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(
            "id=$id active=${snapshot.activeSkill} progress=1.00 " +
                "state=${skillStateLabel(snapshot)} locked=${if (snapshot.skillLocked) 1 else 0}"
        )
    }

    private fun skillAbort(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual skill abort [--id ID]")
        requireActive(ch, id)?.let { return@withTarget it }
        val result = ch.simAbortSkill(id)
            ?: return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
        if (!result.accepted || result.code != 0) {
            return@withTarget CommandReply.failed(
                "skill abort rejected code=${result.code}: ${result.message}"
            )
        }
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok("id=$id returned active=${snapshot.activeSkill.ifBlank { "none" }} state=${skillStateLabel(snapshot)}")
    }

    private fun skillReset(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual skill reset [--id ID]")
        ch.simResetSkill(id)
        val snapshot = ch.simSnapshot(id)
        CommandReply.ok(formatSkill(snapshot))
    }

    private fun formatSkill(snapshot: VirtualRobotSimSnapshot): String = buildString {
        append(formatSkillCatalog(snapshot))
        append(" active=").append(snapshot.activeSkill.ifBlank { "none" })
        append(" selected=").append(snapshot.selectedSkill.ifBlank { "none" })
        append(" progress=").append(fmt(snapshot.playbackProgress, 2))
        append(" state=").append(skillStateLabel(snapshot))
        append(" locked=").append(if (snapshot.skillLocked) 1 else 0)
        append(" completed=").append(if (snapshot.skillCompleted) 1 else 0)
        append(" can_return=").append(if (snapshot.canReturn) 1 else 0)
    }

    private fun formatSkillCatalog(snapshot: VirtualRobotSimSnapshot): String {
        val ids = snapshot.skillCatalogIds
        return buildString {
            append("id=").append(snapshot.robotId)
            append(" catalog=").append(ids?.size ?: 0)
            append(" ids=").append(ids?.joinToString(",")?.ifBlank { "-" } ?: "none")
        }
    }

    private fun skillStateLabel(snapshot: VirtualRobotSimSnapshot): String = when {
        snapshot.skillCompleted -> "completed"
        snapshot.skillPlaying -> "playing"
        else -> "idle"
    }

    private fun validateSkillId(id: String) {
        if (id.isBlank() || id.length > 128 || id.any { it.isWhitespace() }) {
            throw CommandBadArgs("技能 id 无效: \"$id\"（不能为空/含空白，最多 128 字符）")
        }
    }

    // ==================== 状态/保护/推理 ====================

    private fun stateStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual state status [--id ID]")
        CommandReply.ok(formatState(ch.simSnapshot(id)))
    }

    private fun stateNormal(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual state normal [--id ID]")
        ch.simSetStateFault(id, VirtualStateFault.NONE)
        CommandReply.ok(formatState(ch.simSnapshot(id)))
    }

    private fun stateFault(rest: List<String>, fault: VirtualStateFault): CommandReply =
        withTarget(rest) { ch, id, args ->
            noPositional(args, "virtual state ${fault.wire} [--id ID]")
            ch.simSetStateFault(id, fault)
            CommandReply.ok(formatState(ch.simSnapshot(id)))
        }

    private fun stateBody(rest: List<String>): CommandReply =
        withTarget(rest, setOf("policy")) { ch, id, args ->
            if (args.positional.size != 1) {
                throw CommandBadArgs(
                    "用法: virtual state body <disabled|enabled|reset|inference> [--policy P] [--id ID]"
                )
            }
            val body = args.positional.single().lowercase(Locale.ROOT)
            if (body !in setOf("disabled", "enabled", "reset", "inference")) {
                throw CommandBadArgs("body 只能是 disabled/enabled/reset/inference: $body")
            }
            val policy = args.flag("policy")
            if (policy != null && policy.isBlank()) throw CommandBadArgs("--policy 不能为空")
            requireActive(ch, id)?.let { return@withTarget it }
            if (!ch.simSetBodyState(id, body, policy)) {
                return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
            }
            CommandReply.ok(formatState(ch.simSnapshot(id)))
        }

    @Suppress("UNUSED_PARAMETER")
    private fun stateProtection(rest: List<String>, _command: String): CommandReply =
        withTarget(rest) { ch, id, args ->
            if (args.positional.size != 1) {
                throw CommandBadArgs(
                    "用法: virtual state protection <none|protecting|disabled|protect_failed|unknown> [--id ID]"
                )
            }
            val raw = args.positional.single().lowercase(Locale.ROOT)
            val normalized = when (raw) {
                "none", "normal" -> ""
                "protecting", "disabled", "protect_failed", "unknown" -> raw
                else -> throw CommandBadArgs(
                    "protection 只能是 none/protecting/disabled/protect_failed/unknown: $raw"
                )
            }
            ch.simSetProtection(id, normalized)
            CommandReply.ok(formatState(ch.simSnapshot(id)))
        }

    private fun inferenceStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual inference status [--id ID]")
        CommandReply.ok(formatInference(ch.simSnapshot(id)))
    }

    private fun inferenceStart(rest: List<String>): CommandReply =
        withTarget(rest, setOf("policy")) { ch, id, args ->
            noPositional(args, "virtual inference start [--policy P] [--id ID]")
            val policy = args.flag("policy")?.also {
                if (it.isBlank()) throw CommandBadArgs("--policy 不能为空")
            }
            requireActive(ch, id)?.let { return@withTarget it }
            if (!ch.simInferenceStart(id, policy)) {
                return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
            }
            CommandReply.ok(formatInference(ch.simSnapshot(id)))
        }

    private fun inferenceStop(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual inference stop [--id ID]")
        requireActive(ch, id)?.let { return@withTarget it }
        if (!ch.simInferenceStop(id)) {
            return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
        }
        CommandReply.ok(formatInference(ch.simSnapshot(id)))
    }

    private fun inferencePolicy(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        if (args.positional.size != 1) {
            throw CommandBadArgs("用法: virtual inference policy <policy> [--id ID]")
        }
        val policy = args.positional.single().trim()
        if (policy.isEmpty()) throw CommandBadArgs("policy 不能为空")
        requireActive(ch, id)?.let { return@withTarget it }
        if (!ch.simInferencePolicy(id, policy)) {
            val snapshot = ch.simSnapshot(id)
            return@withTarget CommandReply.failed(
                "当前不在推理态（body=${snapshot.bodyState}）；先 virtual inference start [--policy P]"
            )
        }
        CommandReply.ok(formatInference(ch.simSnapshot(id)))
    }

    private fun formatState(snapshot: VirtualRobotSimSnapshot): String = buildString {
        append("id=").append(snapshot.robotId)
        append(" connected=").append(if (snapshot.connected) 1 else 0)
        append(" connection=").append(snapshot.connectionStatus.name)
        append(" body=").append(snapshot.bodyState)
        append(" policy=").append(snapshot.activePolicy.ifBlank { "-" })
        append(" inference=").append(snapshot.inferenceState)
        append(" stale=").append(if (snapshot.stale) 1 else 0)
        append(" missing=").append(if (snapshot.missing) 1 else 0)
        append(" protection=").append(snapshot.protectState.ifBlank { "none" })
        append(" state_fault=").append(snapshot.stateFault.wire)
        append(" link=").append(if (snapshot.linkDropped) "dropped" else "up")
    }

    private fun formatInference(snapshot: VirtualRobotSimSnapshot): String =
        "id=${snapshot.robotId} body=${snapshot.bodyState} " +
            "inference=${snapshot.inferenceState} " +
            "policy=${snapshot.activePolicy.ifBlank { "none" }}"

    // ==================== 断连/恢复 ====================

    private fun linkStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual link status [--id ID]")
        CommandReply.ok(formatLink(ch.simSnapshot(id)))
    }

    private fun linkDrop(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual link drop [--id ID]")
        requireActive(ch, id)?.let { return@withTarget it }
        if (!ch.simDropLink(id)) return@withTarget CommandReply.failed("注入断连失败: $id")
        CommandReply.ok(formatLink(ch.simSnapshot(id)))
    }

    private fun linkRestore(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual link restore [--id ID]")
        val snapshot = ch.simSnapshot(id)
        when {
            snapshot.connected -> CommandReply.ok("already connected; " + formatLink(snapshot))
            snapshot.linkDropped && ch.simRestoreLink(id) ->
                CommandReply.ok(formatLink(ch.simSnapshot(id)))
            else -> CommandReply.notReady("没有已注入断连的虚拟连接 $id；先 connect 并 virtual link drop")
        }
    }

    private fun formatLink(snapshot: VirtualRobotSimSnapshot): String =
        "id=${snapshot.robotId} connected=${if (snapshot.connected) 1 else 0} " +
            "connection=${snapshot.connectionStatus.name} " +
            "link=${if (snapshot.linkDropped) "dropped" else "up"}"

    // ==================== 租约/接管 ====================

    private fun leaseStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual lease status [--id ID]")
        CommandReply.ok(formatLease(ch.simSnapshot(id)))
    }

    private fun leaseSet(rest: List<String>, mode: String): CommandReply =
        withTarget(rest) { ch, id, args ->
            noPositional(args, "virtual lease ${mode.lowercase(Locale.ROOT)} [--id ID]")
            val snapshot = ch.simSnapshot(id)
            if (mode == "RELEASE" && snapshot.connected) {
                if (!ch.simLease(id, mode)) {
                    return@withTarget CommandReply.failed("虚拟租约操作失败: $id")
                }
                return@withTarget CommandReply.ok(formatLease(ch.simSnapshot(id)))
            }
            requireActive(ch, id)?.let { return@withTarget it }
            if (!ch.simLease(id, mode)) {
                return@withTarget CommandReply.failed("虚拟租约操作失败: $id")
            }
            CommandReply.ok(formatLease(ch.simSnapshot(id)))
        }

    private fun leaseTakeover(rest: List<String>): CommandReply =
        withTarget(rest, setOf("from", "request-id")) { ch, id, args ->
            noPositional(args, "virtual lease takeover [--from NAME] [--request-id ID] [--id ID]")
            requireActive(ch, id)?.let { return@withTarget it }
            val request = ch.simTakeoverRequest(
                robotId = id,
                fromDeviceName = args.flag("from") ?: "另一台掌机",
                requestId = args.flag("request-id")
            ) ?: return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
            CommandReply.ok(
                "id=$id takeover_request=${request.requestId} " +
                    "from=${request.displayName} expires_ms=${request.expiresInMs} " +
                    "next=takeover accept|reject"
            )
        }

    private fun leaseOutcome(rest: List<String>): CommandReply =
        withTarget(rest, setOf("request-id", "message")) { ch, id, args ->
            if (args.positional.size != 1) {
                throw CommandBadArgs(
                    "用法: virtual lease outcome <waiting|accepted|rejected|expired|released|cancelled|superseded> [--request-id ID] [--message TEXT] [--id ID]"
                )
            }
            val raw = args.positional.single()
            val status = TakeoverStatus.fromWire(raw)
                ?: throw CommandBadArgs(
                    "未知接管结果: $raw（waiting|accepted|rejected|expired|released|cancelled|superseded）"
                )
            requireActive(ch, id)?.let { return@withTarget it }
            val outcome = ch.simTakeoverOutcome(
                robotId = id,
                status = status,
                requestId = args.flag("request-id"),
                message = args.flag("message")
            ) ?: return@withTarget CommandReply.notReady("未连接虚拟机器人 $id；先 connect")
            CommandReply.ok(
                "id=$id takeover_status=${outcome.status.wire} request_id=${outcome.requestId} " +
                    "message=${outcome.displayMessage}"
            )
        }

    private fun leaseClear(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual lease clear [--id ID]")
        requireActive(ch, id)?.let { return@withTarget it }
        ch.simClearTakeover(id)
        CommandReply.ok(formatLease(ch.simSnapshot(id)))
    }

    private fun formatLease(snapshot: VirtualRobotSimSnapshot): String = buildString {
        append("id=").append(snapshot.robotId)
        append(" lease=").append(snapshot.leaseState.name)
        append(" has_lease=").append(if (snapshot.hasLease) 1 else 0)
        append(" takeover_request=").append(snapshot.takeoverRequest?.requestId ?: "none")
        append(" takeover_from=").append(snapshot.takeoverRequest?.displayName ?: "none")
        append(" takeover_status=").append(snapshot.takeoverOutcome?.status?.wire ?: "none")
        snapshot.takeoverOutcome?.let {
            append(" takeover_message=${it.displayMessage}")
        }
    }

    // ==================== 停止 ====================

    private fun stopStatus(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual stop status [--id ID]")
        CommandReply.ok(formatStop(ch.simSnapshot(id)))
    }

    private fun stopSet(rest: List<String>, mode: VirtualStopMode): CommandReply =
        withTarget(rest) { ch, id, args ->
            noPositional(args, "virtual stop ${mode.wire} [--id ID]")
            ch.simSetStopMode(id, mode)
            CommandReply.ok(formatStop(ch.simSnapshot(id)))
        }

    private fun formatStop(snapshot: VirtualRobotSimSnapshot): String =
        "id=${snapshot.robotId} stop_mode=${snapshot.stopMode.wire} " +
            "note=" + when (snapshot.stopMode) {
                VirtualStopMode.NORMAL -> "received_then_stopped"
                VirtualStopMode.FAIL -> "received_then_failed_unconfirmed"
                VirtualStopMode.UNREACHABLE -> "next_stop_request_not_delivered"
            }

    // ==================== 重置 ====================

    private fun resetAll(rest: List<String>): CommandReply = withTarget(rest) { ch, id, args ->
        noPositional(args, "virtual reset [--id ID]")
        if (!ch.simReset(id)) return@withTarget CommandReply.failed("virtual robot not found: $id")
        CommandReply.ok(
            "id=$id reset=1 " + formatState(ch.simSnapshot(id)).removePrefix("id=$id ")
        )
    }

    // ==================== 数值工具 ====================

    private fun parseFloat(raw: String, field: String): Float {
        val value = raw.trim().toFloatOrNull() ?: throw CommandBadArgs("$field 需要数字: $raw")
        if (!value.isFinite()) throw CommandBadArgs("$field 需要有限数字: $raw")
        return value
    }

    private fun requireFinite(value: Float, flag: String) {
        if (!value.isFinite()) throw CommandBadArgs("--$flag 需要有限数字: $value")
    }

    private fun requireRange(value: Float, min: Float, max: Float, message: String) {
        if (!value.isFinite() || value < min || value > max) {
            throw CommandBadArgs("$message: $value")
        }
    }

    private fun fmt(value: Float, digits: Int): String =
        String.format(Locale.ROOT, "%.${digits}f", value)

    companion object {
        val DEFAULT_SKILL_CATALOG: List<String> = listOf(
            "wave/motion/wave",
            "reach/motion/reach",
            "getup/motion/getup",
            "dance0/motion/dance0",
            "dance1/motion/dance1"
        )
    }
}
