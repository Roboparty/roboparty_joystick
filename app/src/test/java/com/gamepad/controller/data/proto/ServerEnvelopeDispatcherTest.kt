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
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEntry
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.GamepadStatus
import roboparty.v1.Status.InferenceStatus
import roboparty.v1.Status.Notice
import roboparty.v1.Status.NoticeSeverity
import roboparty.v1.Status.RobotStatus
import roboparty.v1.Status.RouteState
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
        var status: RobotStatus? = null
        var notice: Notice? = null
        var skillCatalog: SkillCatalog? = null
        var skillState: SkillState? = null
        var skillCommandResult: SkillCommandResult? = null
        var skillEvent: SkillEvent? = null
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

        override fun onStatus(status: RobotStatus) {
            calls += "status"
            this.status = status
        }

        override fun onNotice(notice: Notice) {
            calls += "notice"
            this.notice = notice
        }

        override fun onSkillCatalog(catalog: SkillCatalog) {
            calls += "skillCatalog"
            skillCatalog = catalog
        }

        override fun onSkillState(state: SkillState) {
            calls += "skillState"
            skillState = state
        }

        override fun onSkillCommandResult(result: SkillCommandResult) {
            calls += "skillCommandResult"
            skillCommandResult = result
        }

        override fun onSkillEvent(event: SkillEvent) {
            calls += "skillEvent"
            skillEvent = event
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
    fun statusIsRouted() {
        val sink = dispatch(
            envelope().setStatus(
                RobotStatus.newBuilder()
                    .setSeq(7).setUpdatedAtMs(1234L)
                    .setRoute(RouteState.ROUTE_STATE_GAMEPAD)
                    .setGamepad(
                        GamepadStatus.newBuilder()
                            .setPresent(true).setName("Xbox")
                            .build()
                    )
                    .setInference(
                        InferenceStatus.newBuilder()
                            .setState(InferenceStatus.State.STATE_RUNNING)
                            .setPolicy("default")
                            .build()
                    )
                    .build()
            ).build()
        )
        assertEquals(listOf("status"), sink.calls)
        val status = sink.status!!
        assertEquals(7L, status.seq)
        assertEquals(RouteState.ROUTE_STATE_GAMEPAD, status.route)
        assertEquals("Xbox", status.gamepad.name)
        assertEquals(InferenceStatus.State.STATE_RUNNING, status.inference.state)
    }

    @Test
    fun noticeIsRouted() {
        val sink = dispatch(
            envelope().setNotice(
                Notice.newBuilder()
                    .setSeq(42).setCode("PAD_BLOCKED_BY_GAMEPAD")
                    .setSeverity(NoticeSeverity.NOTICE_SEVERITY_WARNING)
                    .setText("手柄已插上")
                    .setSticky(true)
                    .build()
            ).build()
        )
        assertEquals(listOf("notice"), sink.calls)
        val notice = sink.notice!!
        assertEquals(42L, notice.seq)
        assertEquals("PAD_BLOCKED_BY_GAMEPAD", notice.code)
        assertEquals(NoticeSeverity.NOTICE_SEVERITY_WARNING, notice.severity)
        assertEquals(true, notice.sticky)
    }

    @Test
    fun skillMessagesAreRoutedToTheirSinkCallbacks() {
        val catalogSink = dispatch(
            envelope().setSkillCatalog(
                SkillCatalog.newBuilder().addEntries(
                    SkillEntry.newBuilder().setId("wave/motion/wave").setKind("motion")
                ).build()
            ).build()
        )
        assertEquals(listOf("skillCatalog"), catalogSink.calls)
        assertEquals("wave/motion/wave", catalogSink.skillCatalog!!.entriesList[0].id)

        val stateSink = dispatch(
            envelope().setSkillState(
                SkillState.newBuilder()
                    .setTimestampMs(123L).setState("inference")
                    .setActiveSkill("wave/motion/wave").setPlaybackProgress(0.5f)
                    .addExecutableSkills("reach/motion/reach")
                    .setCanReturn(true).setStale(false)
                    .build()
            ).build()
        )
        assertEquals(listOf("skillState"), stateSink.calls)
        assertEquals("inference", stateSink.skillState!!.state)
        assertEquals(0.5f, stateSink.skillState!!.playbackProgress, 1e-6f)

        val resultSink = dispatch(
            envelope().setSkillCommandResult(
                SkillCommandResult.newBuilder()
                    .setRequestId("r1").setSkillId("wave/motion/wave")
                    .setOperation("execute").setAccepted(true).setCode(0)
                    .setMessage("ok").build()
            ).build()
        )
        assertEquals(listOf("skillCommandResult"), resultSink.calls)
        assertEquals("r1", resultSink.skillCommandResult!!.requestId)

        val eventSink = dispatch(
            envelope().setSkillEvent(
                SkillEvent.newBuilder()
                    .setOperation("play_selected").setOutcome("failed")
                    .setFinalResult(true).setCode(2).setMessage("busy")
                    .setState("inference").setTimestampMs(456L).build()
            ).build()
        )
        assertEquals(listOf("skillEvent"), eventSink.calls)
        assertEquals("play_selected", eventSink.skillEvent!!.operation)
        assertEquals("failed", eventSink.skillEvent!!.outcome)
        assertEquals(true, eventSink.skillEvent!!.finalResult)
        assertEquals(2, eventSink.skillEvent!!.code)
        assertEquals("busy", eventSink.skillEvent!!.message)
        assertEquals("inference", eventSink.skillEvent!!.state)
        assertEquals(456L, eventSink.skillEvent!!.timestampMs)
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
