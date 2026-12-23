// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.proto

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import com.gamepad.controller.data.model.packet.ControlPacket
// The vendored protos are byte-identical to rp_server's, so they carry no
// java_multiple_files option and protoc nests every message in a per-file
// outer class.
import roboparty.v1.Auth.StopRequest
import roboparty.v1.Commands.Axis
import roboparty.v1.Commands.Button
import roboparty.v1.Commands.ButtonEvent
import roboparty.v1.Commands.ButtonState
import roboparty.v1.Commands.ControlFrame
import roboparty.v1.Commands.Joystick
import roboparty.v1.Commands.PolicyCommand
import roboparty.v1.Commands.StateSyncRequest
import roboparty.v1.Common.Header
import roboparty.v1.EnvelopeOuterClass.Envelope
import roboparty.v1.Skill.SkillAbortRequest
import roboparty.v1.Skill.SkillExecuteRequest
import kotlin.math.abs

/**
 * Envelope <-> app model mapping for rp_server `/ws`.
 *
 * The axis/button semantics deliberately mirror the server's legacy JSON
 * gateway so the robot behaves exactly as before the migration.
 */
object EnvelopeMapping {

    private fun axis(axis: Axis, value: Float): Joystick =
        Joystick.newBuilder()
            .setAxis(axis)
            .setValue(value.coerceIn(-1f, 1f))
            .build()

    /** Inference reads LT/RT as yaw: analog wins, the button bit is the fallback. */
    private fun trigger(value: Float, pressed: Boolean): Float {
        val magnitude = abs(value).coerceIn(0f, 1f)
        if (magnitude > 0f) return -magnitude
        // 0f, not -0f: proto3 only omits an all-zero-bits float.
        return if (pressed) -1f else 0f
    }

    private fun button(button: Button, pressed: Boolean): ButtonEvent =
        ButtonEvent.newBuilder()
            .setButton(button)
            .setState(
                if (pressed) ButtonState.BUTTON_STATE_DOWN else ButtonState.BUTTON_STATE_UP
            )
            .build()

    /**
     * The server authorises from the session token and never reads
     * `ControlFrame.token`, so it is left empty: a JWT in every 50 Hz frame
     * would only ever be a leak risk.
     */
    fun controlEnvelope(packet: ControlPacket): Envelope {
        val frame = ControlFrame.newBuilder()
            .addAxes(axis(Axis.AXIS_LX, packet.leftStickX))
            .addAxes(axis(Axis.AXIS_LY, packet.leftStickY))
            .addAxes(axis(Axis.AXIS_RX, packet.rightStickX))
            .addAxes(axis(Axis.AXIS_RY, packet.rightStickY))
            .addAxes(axis(Axis.AXIS_LT, trigger(packet.lt, packet.btnLt)))
            .addAxes(axis(Axis.AXIS_RT, trigger(packet.rt, packet.btnRt)))
            .addButtons(button(Button.BUTTON_A, packet.btnA))
            .addButtons(button(Button.BUTTON_B, packet.btnB))
            .addButtons(button(Button.BUTTON_X, packet.btnX))
            .addButtons(button(Button.BUTTON_Y, packet.btnY))
            .addButtons(button(Button.BUTTON_LB, packet.btnLb))
            .addButtons(button(Button.BUTTON_RB, packet.btnRb))
            .addButtons(button(Button.BUTTON_DU, packet.dpadUp))
            .addButtons(button(Button.BUTTON_DD, packet.dpadDown))
            .addButtons(button(Button.BUTTON_DL, packet.dpadLeft))
            .addButtons(button(Button.BUTTON_DR, packet.dpadRight))
        return Envelope.newBuilder()
            .setHeader(
                Header.newBuilder()
                    .setTimestampMs(packet.timestamp)
                    .setSequence((packet.sequence and 0xFFFFFFFFL).toInt())
                    .build()
            )
            .setControl(frame.build())
            .build()
    }

    fun stateSyncEnvelope(requestId: String): Envelope =
        Envelope.newBuilder()
            .setStateSync(StateSyncRequest.newBuilder().setRequestId(requestId).build())
            .build()

    fun stopEnvelope(status: String, requestId: String): Envelope =
        Envelope.newBuilder()
            .setStop(
                StopRequest.newBuilder()
                    .setStatus(status)
                    .setRequestId(requestId)
                    .build()
            )
            .build()

    /** 启动机器人上的推理进程；结果由 status.inference 推回来，这里不等。 */
    fun policyStartEnvelope(name: String): Envelope =
        Envelope.newBuilder()
            .setPolicyCommand(
                PolicyCommand.newBuilder()
                    .setName(name)
                    .setAction(PolicyCommand.Action.ACTION_START)
                    .build()
            )
            .build()

    /** 高层技能执行请求；同步结果由 SkillCommandResult 按 request_id 返回。 */
    fun skillExecuteEnvelope(requestId: String, skillId: String): Envelope =
        Envelope.newBuilder()
            .setSkillExecute(
                SkillExecuteRequest.newBuilder()
                    .setRequestId(requestId)
                    .setSkillId(skillId)
                    .build()
            )
            .build()

    /** 高层技能中止/返回请求；同步结果由 SkillCommandResult 按 request_id 返回。 */
    fun skillAbortEnvelope(requestId: String): Envelope =
        Envelope.newBuilder()
            .setSkillAbort(
                SkillAbortRequest.newBuilder()
                    .setRequestId(requestId)
                    .build()
            )
            .build()

    fun imuData(envelope: Envelope): ImuData {
        val imu = envelope.imu
        return ImuData(
            timestamp = envelope.header.timestampMs.takeIf { it != 0L }
                ?: imu.header.timestampMs,
            quat = listOf(imu.w.toFloat(), imu.x.toFloat(), imu.y.toFloat(), imu.z.toFloat()),
            angVel = listOf(imu.gx.toFloat(), imu.gy.toFloat(), imu.gz.toFloat()),
            linAcc = listOf(imu.ax.toFloat(), imu.ay.toFloat(), imu.az.toFloat()),
            temp = imu.temperature
        )
    }

    fun batteryData(envelope: Envelope): BatteryData {
        val battery = envelope.battery
        return BatteryData(
            voltage = battery.voltage.toFloat(),
            current = battery.current.toFloat(),
            soc = battery.soc.toFloat(),
            temp = battery.temp.toFloat()
        )
    }

    fun motorStatus(envelope: Envelope): MotorStatusResponse {
        val motors = envelope.motors.motorsList
        return MotorStatusResponse(
            timestamp = envelope.header.timestampMs.takeIf { it != 0L }
                ?: envelope.motors.header.timestampMs,
            id = motors.map { it.id },
            position = motors.map { it.position.toFloat() },
            speed = motors.map { it.speed.toFloat() },
            torque = motors.map { it.torque.toFloat() },
            temperature = motors.map { it.temperature.toFloat() },
            error = motors.map { it.error },
            mode = motors.map { it.mode },
            responseCount = motors.map { it.responseCount }
        )
    }
}
