// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticCommandHandlerTest {

    private class FakeBackend(
        var snapshot: DiagnosticCommandSnapshot? = null
    ) : DiagnosticCommandBackend {
        override fun snapshot(): DiagnosticCommandSnapshot? = snapshot
    }

    private fun router(backend: DiagnosticCommandBackend): CommandRouter =
        CommandRouter("entry", DiagnosticCommandHandler(backend).specs())

    private fun dispatch(backend: DiagnosticCommandBackend, line: String): CommandReply =
        router(backend).dispatch(Argv.split(line))

    @Test
    fun statusAndBatteryReportRealTelemetryHonestly() {
        val snapshot = DiagnosticCommandSnapshot(
            connected = true,
            route = "APP",
            inference = "RUNNING/beyondmimic",
            battery = BatteryData(voltage = 48.2f, current = -1.5f, soc = 76.5f, temp = 31.2f),
            imu = ImuData(quat = listOf(1f, 0f, 0f, 0f), angVel = listOf(0.1f, 0.2f, 0.3f)),
            motors = listOf(
                MotorStatus(
                    id = 1,
                    position = 0.1234f,
                    speed = -0.5f,
                    torque = 1.25f,
                    temperature = 42.5f,
                    errorCode = 0,
                    mode = 1
                )
            ),
            motorCount = 1,
            notices = 2,
            activeNotice = "PAD_BLOCKED_BY_GAMEPAD"
        )
        val backend = FakeBackend(snapshot)
        val status = dispatch(backend, "diag status")
        assertEquals(CommandReply.OK, status.code)
        assertEquals(
            "connected=1 route=APP inference=RUNNING/beyondmimic battery=1 imu=1 " +
                "motors=1 notices=2 active_notice=PAD_BLOCKED_BY_GAMEPAD",
            status.body
        )
        val battery = dispatch(backend, "diag battery")
        assertEquals(CommandReply.OK, battery.code)
        assertEquals(
            "connected=1 available=1 soc=76.5 voltage=48.20 current=-1.50 temp=31.2 source=telemetry",
            battery.body
        )
    }

    @Test
    fun missingTelemetryIsReportedAsNoneNotFakeZero() {
        val backend = FakeBackend(
            DiagnosticCommandSnapshot(
                connected = false,
                battery = BatteryData(),
                imu = null,
                motors = emptyList(),
                motorCount = 0
            )
        )
        val battery = dispatch(backend, "diag battery")
        assertEquals(CommandReply.OK, battery.code)
        assertEquals(
            "connected=0 available=0 soc=none voltage=none current=none temp=none source=telemetry",
            battery.body
        )
        val imu = dispatch(backend, "diag imu")
        assertEquals(CommandReply.OK, imu.code)
        assertTrue(imu.body.startsWith("connected=0 available=0 "))
        assertTrue(imu.body.contains("euler_roll=none"))
        val motors = dispatch(backend, "diag motors")
        assertEquals(CommandReply.OK, motors.code)
        assertEquals("connected=0 count=0 reported_count=0", motors.body)
        val status = dispatch(backend, "diag status")
        assertEquals(
            "connected=0 route=unknown inference=unknown battery=0 imu=0 motors=0 " +
                "notices=0 active_notice=none",
            status.body
        )
    }

    @Test
    fun imuMotorsAndInputFormatTelemetryAndInputValues() {
        val snapshot = DiagnosticCommandSnapshot(
            connected = true,
            imu = ImuData(
                quat = listOf(1f, 0f, 0f, 0f),
                angVel = listOf(0.1f, 0.2f, 0.3f),
                linAcc = listOf(0f, 0f, 9.8f),
                temp = 36f
            ),
            motors = listOf(
                MotorStatus(id = 7, mode = 0, temperature = 30f, errorCode = 5)
            ),
            motorCount = 2,
            inputSource = "device:3",
            deviceName = "Gamepad",
            pressedButtons = listOf("A", "B"),
            leftX = 0.5f,
            leftY = -0.25f,
            rightX = 0f,
            rightY = 0f,
            leftTrigger = 1f,
            rightTrigger = 0f
        )
        val backend = FakeBackend(snapshot)
        val imu = dispatch(backend, "diag imu")
        assertEquals(CommandReply.OK, imu.code)
        assertTrue(imu.body.contains("available=1"))
        assertTrue(imu.body.contains("quat_w=1.000"))
        assertTrue(imu.body.contains("ang_vel_y=0.200"))
        assertTrue(imu.body.contains("euler_pitch=0.000"))
        assertTrue(imu.body.contains("lin_acc_z=9.800"))
        val motors = dispatch(backend, "diag motors")
        assertEquals(CommandReply.OK, motors.code)
        assertTrue(motors.body.contains("count=1 reported_count=2"))
        assertTrue(motors.body.contains("motor id=7 mode=0 mode_desc=待机 status=错误"))
        assertTrue(motors.body.contains("error=5 error_desc=堵转保护"))
        val input = dispatch(backend, "diag input")
        assertEquals(CommandReply.OK, input.code)
        assertEquals(
            "source=device:3 device=\"Gamepad\" buttons=A,B left_x=0.50 left_y=-0.25 " +
                "right_x=0.00 right_y=0.00 lt=1.00 rt=0.00",
            input.body
        )
    }

    @Test
    fun requiresRunningAppAndRejectsExtraArgs() {
        val backend = FakeBackend(null)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "diag status").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "diag battery").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "diag imu").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "diag motors").code)
        assertEquals(CommandReply.NOT_READY, dispatch(backend, "diag input").code)

        val ready = FakeBackend(DiagnosticCommandSnapshot(connected = false))
        assertEquals(CommandReply.BAD_ARGS, dispatch(ready, "diag status extra").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(ready, "diag motors extra").code)
    }

    @Test
    fun helpListsDiagnosticCommands() {
        val help = router(FakeBackend()).help(listOf("diag"))
        assertEquals(CommandReply.OK, help.code)
        listOf("diag status", "diag battery", "diag imu", "diag motors", "diag input")
            .forEach { usage -> assertTrue(help.body.contains(usage)) }
    }
}
