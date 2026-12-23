// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorErrorCode
import com.gamepad.controller.data.model.MotorStatus
import com.gamepad.controller.data.network.WifiStatusFormatter
import java.util.Locale

/** 隐藏旧诊断入口（BMS/IMU/电机/输入调试）读取的实时遥测快照，不做任何伪造。 */
data class DiagnosticCommandSnapshot(
    val connected: Boolean,
    val route: String? = null,
    val inference: String? = null,
    val battery: BatteryData? = null,
    val imu: ImuData? = null,
    val motors: List<MotorStatus> = emptyList(),
    val motorCount: Int = 0,
    val notices: Int = 0,
    val activeNotice: String? = null,
    val inputSource: String? = null,
    val deviceName: String = "",
    val pressedButtons: List<String> = emptyList(),
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f,
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f
)

interface DiagnosticCommandBackend {
    /** App 未运行时返回 null（遥测来自实时控制会话）。 */
    fun snapshot(): DiagnosticCommandSnapshot?
}

object DiagnosticStatusFormatter {

    private fun num(value: Float, digits: Int): String {
        if (!value.isFinite()) return "none"
        return String.format(Locale.ROOT, "%.${digits}f", value)
    }

    private fun int(value: Float): String {
        if (!value.isFinite()) return "none"
        return value.toInt().toString()
    }

    fun batteryAvailable(battery: BatteryData?): Boolean =
        battery != null && battery.voltage.isFinite() && battery.voltage >= 0f

    fun formatStatus(snapshot: DiagnosticCommandSnapshot): String =
        "connected=${if (snapshot.connected) 1 else 0} " +
            "route=${snapshot.route?.takeIf { it.isNotBlank() } ?: "unknown"} " +
            "inference=${snapshot.inference?.takeIf { it.isNotBlank() } ?: "unknown"} " +
            "battery=${if (batteryAvailable(snapshot.battery)) 1 else 0} " +
            "imu=${if (snapshot.imu != null) 1 else 0} " +
            "motors=${snapshot.motors.size} " +
            "notices=${snapshot.notices} " +
            "active_notice=${snapshot.activeNotice?.takeIf { it.isNotBlank() } ?: "none"}"

    fun formatBattery(snapshot: DiagnosticCommandSnapshot): String {
        val battery = snapshot.battery
        val connected = if (snapshot.connected) 1 else 0
        if (!batteryAvailable(battery)) {
            return "connected=$connected available=0 soc=none voltage=none current=none temp=none source=telemetry"
        }
        return "connected=$connected available=1 " +
            "soc=${num(battery!!.soc, 1)} " +
            "voltage=${num(battery.voltage, 2)} " +
            "current=${num(battery.current, 2)} " +
            "temp=${num(battery.temp, 1)} source=telemetry"
    }

    fun formatImu(snapshot: DiagnosticCommandSnapshot): String {
        val imu = snapshot.imu
        val connected = if (snapshot.connected) 1 else 0
        if (imu == null) {
            return "connected=$connected available=0 quat_w=none quat_x=none quat_y=none quat_z=none " +
                "euler_roll=none euler_pitch=none euler_yaw=none " +
                "ang_vel_x=none ang_vel_y=none ang_vel_z=none " +
                "lin_acc_x=none lin_acc_y=none lin_acc_z=none temp=none"
        }
        val euler = imu.euler
        return "connected=$connected available=1 " +
            "quat_w=${num(imu.quatW, 3)} quat_x=${num(imu.quatX, 3)} " +
            "quat_y=${num(imu.quatY, 3)} quat_z=${num(imu.quatZ, 3)} " +
            "euler_roll=${num(euler.roll, 3)} euler_pitch=${num(euler.pitch, 3)} " +
            "euler_yaw=${num(euler.yaw, 3)} " +
            "ang_vel_x=${num(imu.angVelX, 3)} ang_vel_y=${num(imu.angVelY, 3)} " +
            "ang_vel_z=${num(imu.angVelZ, 3)} " +
            "lin_acc_x=${num(imu.linAcc.getOrElse(0) { 0f }, 3)} " +
            "lin_acc_y=${num(imu.linAcc.getOrElse(1) { 0f }, 3)} " +
            "lin_acc_z=${num(imu.linAcc.getOrElse(2) { 0f }, 3)} " +
            "temp=${num(imu.temp, 1)}"
    }

    fun formatMotors(snapshot: DiagnosticCommandSnapshot): String = buildString {
        append("connected=").append(if (snapshot.connected) 1 else 0)
        append(" count=").append(snapshot.motors.size)
        append(" reported_count=").append(snapshot.motorCount)
        snapshot.motors.forEach { motor ->
            append('\n')
            append("motor id=").append(motor.id)
            append(" mode=").append(motor.mode)
            append(" mode_desc=").append(motor.modeDescription)
            append(" status=").append(motor.statusType.displayName)
            append(" temp=").append(num(motor.temperature, 1))
            append(" position=").append(num(motor.position, 3))
            append(" speed=").append(num(motor.speed, 3))
            append(" torque=").append(num(motor.torque, 3))
            append(" error=").append(motor.errorCode)
            append(" error_desc=").append(MotorErrorCode.getDescription(motor.errorCode))
        }
    }

    fun formatInput(snapshot: DiagnosticCommandSnapshot): String = buildString {
        append("source=").append(snapshot.inputSource?.takeIf { it.isNotBlank() } ?: "none")
        append(" device=").append(WifiStatusFormatter.quote(snapshot.deviceName))
        append(" buttons=").append(snapshot.pressedButtons.joinToString(",").ifBlank { "none" })
        append(" left_x=").append(num(snapshot.leftX, 2))
        append(" left_y=").append(num(snapshot.leftY, 2))
        append(" right_x=").append(num(snapshot.rightX, 2))
        append(" right_y=").append(num(snapshot.rightY, 2))
        append(" lt=").append(num(snapshot.leftTrigger, 2))
        append(" rt=").append(num(snapshot.rightTrigger, 2))
    }
}

/**
 * 旧诊断入口（BMS/IMU/电机/输入调试）的隐藏广播命令。
 *
 * 只读实时 [TelemetryState]/输入状态，不生成假数据；遥测来自正在运行的控制会话，
 * 因此 App 未运行时返回 NOT_READY。
 */
class DiagnosticCommandHandler(
    private val backend: DiagnosticCommandBackend
) {
    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("diag", "status"),
            "diag status",
            "诊断总览（连接/路由/推理/BMS/IMU/电机/通知）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("diag", "battery"),
            "diag battery",
            "BMS 电池遥测（电压/电流/SOC/温度，缺失为 none）",
            acceptsArgs = false
        ) { battery() },
        CommandSpec(
            listOf("diag", "imu"),
            "diag imu",
            "IMU 姿态角/四元数/角速度遥测（缺失为 none）",
            acceptsArgs = false
        ) { imu() },
        CommandSpec(
            listOf("diag", "motors"),
            "diag motors",
            "电机状态列表（模式/温度/位置/速度/力矩/错误码）",
            acceptsArgs = false
        ) { motors() },
        CommandSpec(
            listOf("diag", "input"),
            "diag input",
            "当前输入来源/按键/摇杆/扳机调试信息",
            acceptsArgs = false
        ) { input() }
    )

    private fun snapshot(): DiagnosticCommandSnapshot =
        backend.snapshot()
            ?: throw CommandNotReady("App 未运行；diag 遥测来自实时控制会话，先启动 App")

    private fun status(): CommandReply =
        CommandReply.ok(DiagnosticStatusFormatter.formatStatus(snapshot()))

    private fun battery(): CommandReply =
        CommandReply.ok(DiagnosticStatusFormatter.formatBattery(snapshot()))

    private fun imu(): CommandReply =
        CommandReply.ok(DiagnosticStatusFormatter.formatImu(snapshot()))

    private fun motors(): CommandReply =
        CommandReply.ok(DiagnosticStatusFormatter.formatMotors(snapshot()))

    private fun input(): CommandReply =
        CommandReply.ok(DiagnosticStatusFormatter.formatInput(snapshot()))
}
