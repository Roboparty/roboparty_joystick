// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.virtual

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatus
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** 虚拟机器人遥测（仅由显式调试命令注入；默认无遥测，不随机伪造）。 */
data class VirtualRobotTelemetry(
    val battery: BatteryData? = null,
    val imu: ImuData? = null,
    val motors: List<MotorStatus> = emptyList(),
    val motorCount: Int = 0
) {
    val hasAny: Boolean
        get() = battery != null || imu != null || motors.isNotEmpty() || motorCount > 0
}

/** 状态快照异常：默认 NONE，仅显式注入。 */
enum class VirtualStateFault {
    NONE,
    STALE,
    UNKNOWN;

    val wire: String get() = name.lowercase(Locale.ROOT)

    companion object {
        fun fromWire(raw: String): VirtualStateFault? = when (raw.trim().lowercase(Locale.ROOT)) {
            "none", "normal" -> NONE
            "stale" -> STALE
            "unknown" -> UNKNOWN
            else -> null
        }
    }
}

/** 停止请求注入模式：默认正常，仅显式注入失败/无法送达。 */
enum class VirtualStopMode {
    NORMAL,
    FAIL,
    UNREACHABLE;

    val wire: String get() = name.lowercase(Locale.ROOT)

    companion object {
        fun fromWire(raw: String): VirtualStopMode? = when (raw.trim().lowercase(Locale.ROOT)) {
            "normal", "none" -> NORMAL
            "fail", "failed", "unconfirmed" -> FAIL
            "unreachable", "undeliverable" -> UNREACHABLE
            else -> null
        }
    }
}

/** 每台虚拟机器人显式注入配置（内存态，不落 profile；删除/重置即清空）。 */
data class VirtualRobotSimConfig(
    val telemetry: VirtualRobotTelemetry = VirtualRobotTelemetry(),
    val skillCatalogIds: List<String>? = null,
    val stateFault: VirtualStateFault = VirtualStateFault.NONE,
    val protectState: String = "",
    val stopMode: VirtualStopMode = VirtualStopMode.NORMAL
)

/** 虚拟机器人可控模拟状态快照，供 `virtual ...` 调试命令输出与断言。 */
data class VirtualRobotSimSnapshot(
    val robotId: String,
    val connected: Boolean,
    val connectionStatus: ConnectionStatus,
    val bodyState: String,
    val activePolicy: String,
    val stale: Boolean,
    val missing: Boolean,
    val protectState: String,
    val inferenceState: String,
    val telemetry: VirtualRobotTelemetry,
    val skillCatalogIds: List<String>?,
    val activeSkill: String,
    val selectedSkill: String,
    val playbackProgress: Float,
    val canReturn: Boolean,
    val leaseState: LeaseState,
    val hasLease: Boolean,
    val takeoverRequest: TakeoverRequest?,
    val takeoverOutcome: TakeoverOutcome?,
    val stopMode: VirtualStopMode,
    val stateFault: VirtualStateFault,
    val linkDropped: Boolean
) {
    val skillLocked: Boolean get() = activeSkill.isNotBlank()
    val skillCompleted: Boolean get() = activeSkill.isNotBlank() && playbackProgress >= 1f
    val skillPlaying: Boolean get() = activeSkill.isNotBlank() && playbackProgress < 1f
}

object VirtualRobotSimMath {
    const val DEFAULT_BATTERY_VOLTAGE = 48.0f
    const val DEFAULT_BATTERY_CURRENT = -1.0f
    const val DEFAULT_TEMPERATURE = 30.0f
    const val DEFAULT_IMU_TEMP = 30.0f
    const val DEFAULT_MOTOR_COUNT = 4

    /** 欧拉角（度）转四元数 [w, x, y, z]，供 ImuData.euler 能还原输入角。 */
    fun eulerToQuaternion(rollDeg: Float, pitchDeg: Float, yawDeg: Float): List<Float> {
        val roll = Math.toRadians(rollDeg.toDouble()) / 2.0
        val pitch = Math.toRadians(pitchDeg.toDouble()) / 2.0
        val yaw = Math.toRadians(yawDeg.toDouble()) / 2.0
        val cr = cos(roll)
        val sr = sin(roll)
        val cp = cos(pitch)
        val sp = sin(pitch)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val w = cr * cp * cy + sr * sp * sy
        val x = sr * cp * cy - cr * sp * sy
        val y = cr * sp * cy + sr * cp * sy
        val z = cr * cp * sy - sr * sp * cy
        return listOf(w.toFloat(), x.toFloat(), y.toFloat(), z.toFloat())
    }

    fun battery(
        soc: Float,
        voltage: Float = DEFAULT_BATTERY_VOLTAGE,
        current: Float = DEFAULT_BATTERY_CURRENT,
        temp: Float = DEFAULT_TEMPERATURE
    ): BatteryData = BatteryData(
        voltage = voltage,
        current = current,
        soc = soc,
        temp = temp
    )

    fun imu(
        rollDeg: Float = 0f,
        pitchDeg: Float = 0f,
        yawDeg: Float = 0f,
        temp: Float = DEFAULT_IMU_TEMP
    ): ImuData = ImuData(
        timestamp = System.currentTimeMillis(),
        quat = eulerToQuaternion(rollDeg, pitchDeg, yawDeg),
        angVel = listOf(0f, 0f, 0f),
        linAcc = listOf(0f, 0f, 9.8f),
        temp = temp
    )

    fun motors(
        count: Int = DEFAULT_MOTOR_COUNT,
        temp: Float = DEFAULT_TEMPERATURE,
        errorCode: Int = 0,
        mode: Int = 1
    ): List<MotorStatus> = List(count) { index ->
        MotorStatus(
            id = index + 1,
            position = 0f,
            speed = 0f,
            torque = 0f,
            temperature = temp,
            errorCode = errorCode,
            mode = mode,
            responseCount = 0
        )
    }
}
