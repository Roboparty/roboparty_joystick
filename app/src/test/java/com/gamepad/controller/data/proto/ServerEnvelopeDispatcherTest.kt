// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.data.proto

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import org.junit.Assert.assertEquals
import org.junit.Test
import roboparty.v1.Auth.StopAck
import roboparty.v1.Common.Header
import roboparty.v1.EnvelopeOuterClass.Envelope
import roboparty.v1.Responses.ConnResponse
import roboparty.v1.Responses.Error
import roboparty.v1.Telemetry.BatteryState
import roboparty.v1.Telemetry.ImuSample
import roboparty.v1.Telemetry.MotorErrorPush
import roboparty.v1.Telemetry.MotorState
import roboparty.v1.Telemetry.MotorStates

class ServerEnvelopeDispatcherTest {

    private class RecordingSink : ServerEnvelopeDispatcher.Sink {
        val calls = mutableListOf<String>()
        var conn: ConnResponse? = null
        var imu: ImuData? = null
        var battery: BatteryData? = null
        var motors: MotorStatusResponse? = null
        var stopAck: StopAck? = null
        var error: String? = null
        var unhandled: Envelope.BodyCase? = null

        override fun onConn(conn: ConnResponse) {
            calls += "conn"
            this.conn = conn
        }

        override fun onImu(data: ImuData) {
            calls += "imu"
            imu = data
        }

        override fun onBattery(data: BatteryData) {
            calls += "battery"
            battery = data
        }

        override fun onMotors(data: MotorStatusResponse) {
            calls += "motors"
            motors = data
        }

        override fun onStopAck(ack: StopAck) {
            calls += "stopAck"
            stopAck = ack
        }

        override fun onError(message: String) {
            calls += "error"
            error = message
        }

        override fun onUnhandled(body: Envelope.BodyCase) {
            calls += "unhandled"
            unhandled = body
        }
    }

    private fun dispatch(envelope: Envelope): RecordingSink =
        RecordingSink().also { ServerEnvelopeDispatcher.dispatch(envelope, it) }

    private fun envelope(headerMs: Long = 0L): Envelope.Builder =
        Envelope.newBuilder().setHeader(Header.newBuilder().setTimestampMs(headerMs).build())

    @Test
    fun errorBodyIsReportedAndNothingElse() {
        val sink = dispatch(
            envelope().setError(Error.newBuilder().setCode(1).setMessage("boom").build()).build()
        )
        assertEquals(listOf("error"), sink.calls)
        assertEquals("boom", sink.error)
    }

    @Test
    fun unknownBodyIsReportedNotFatal() {
        val sink = dispatch(envelope().setMotorErrorPush(MotorErrorPush.newBuilder().build()).build())
        assertEquals(listOf("unhandled"), sink.calls)
        assertEquals(Envelope.BodyCase.MOTOR_ERROR_PUSH, sink.unhandled)
    }

    @Test
    fun connIsRouted() {
        val sink = dispatch(
            envelope().setConn(
                ConnResponse.newBuilder().setProtocolVersion(2).setHardwareOk(true).build()
            ).build()
        )
        assertEquals(listOf("conn"), sink.calls)
        assertEquals(2, sink.conn!!.protocolVersion)
    }

    @Test
    fun stopAckIsRouted() {
        val sink = dispatch(
            envelope().setStopAck(
                StopAck.newBuilder().setStatus("stopped").setRequestId("s1").build()
            ).build()
        )
        assertEquals(listOf("stopAck"), sink.calls)
        assertEquals("stopped", sink.stopAck!!.status)
    }

    @Test
    fun imuDecodesQuaternionRatesAndAcceleration() {
        val sink = dispatch(
            envelope(headerMs = 1234L).setImu(
                ImuSample.newBuilder()
                    .setW(1.0).setX(0.0).setY(0.0).setZ(0.0)
                    .setGx(0.1).setGy(0.2).setGz(0.3)
                    .setAx(1.0).setAy(2.0).setAz(3.0)
                    .setTemperature(30.5f)
                    .build()
            ).build()
        )
        val imu = sink.imu!!
        assertEquals(1234L, imu.timestamp)
        assertEquals(listOf(1f, 0f, 0f, 0f), imu.quat)
        assertEquals(listOf(0.1f, 0.2f, 0.3f), imu.angVel)
        assertEquals(listOf(1f, 2f, 3f), imu.linAcc)
        assertEquals(30.5f, imu.temp, 1e-4f)
    }

    @Test
    fun imuFallsBackToItsOwnHeaderTimestamp() {
        val sink = dispatch(
            envelope(headerMs = 0L).setImu(
                ImuSample.newBuilder()
                    .setHeader(Header.newBuilder().setTimestampMs(999L).build())
                    .build()
            ).build()
        )
        assertEquals(999L, sink.imu!!.timestamp)
    }

    @Test
    fun batteryDecodesTheFourUsedFields() {
        val sink = dispatch(
            envelope().setBattery(
                BatteryState.newBuilder()
                    .setVoltage(48.2).setCurrent(-1.5).setSoc(87.0).setTemp(32.0)
                    .build()
            ).build()
        )
        val battery = sink.battery!!
        assertEquals(48.2f, battery.voltage, 1e-4f)
        assertEquals(-1.5f, battery.current, 1e-4f)
        assertEquals(87.0f, battery.soc, 1e-4f)
        assertEquals(32.0f, battery.temp, 1e-4f)
    }

    @Test
    fun motorsFlattenIntoParallelArrays() {
        val sink = dispatch(
            envelope(headerMs = 7L).setMotors(
                MotorStates.newBuilder()
                    .addMotors(
                        MotorState.newBuilder()
                            .setId(1).setPosition(0.5).setSpeed(0.1).setTorque(-0.2)
                            .setTemperature(30.0).setError(0).setMode(1).setResponseCount(9)
                            .build()
                    )
                    .addMotors(
                        MotorState.newBuilder()
                            .setId(2).setPosition(-0.5).setSpeed(0.2).setTorque(0.4)
                            .setTemperature(31.0).setError(3).setMode(2).setResponseCount(10)
                            .build()
                    )
                    .build()
            ).build()
        )
        val motors = sink.motors!!
        assertEquals(7L, motors.timestamp)
        assertEquals(listOf(1, 2), motors.id)
        assertEquals(listOf(0.5f, -0.5f), motors.position)
        assertEquals(listOf(0.1f, 0.2f), motors.speed)
        assertEquals(listOf(-0.2f, 0.4f), motors.torque)
        assertEquals(listOf(30.0f, 31.0f), motors.temperature)
        assertEquals(listOf(0, 3), motors.error)
        assertEquals(listOf(1, 2), motors.mode)
        assertEquals(listOf(9, 10), motors.responseCount)
    }
}
