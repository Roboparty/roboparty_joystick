// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.proto

import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import roboparty.v1.Auth.StopAck
import roboparty.v1.EnvelopeOuterClass.Envelope
import roboparty.v1.Responses.ConnResponse
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus

/**
 * Routes decoded server envelopes.
 *
 * An `error` body, or any body this build does not know, is only reported:
 * the server keeps the socket open, so tearing the session down here would
 * turn a protocol hiccup into a reconnect loop. A `conn` body is the one
 * exception — the sink may still refuse a too-old protocol version.
 */
object ServerEnvelopeDispatcher {

    interface Sink {
        fun onConn(conn: ConnResponse)
        fun onImu(data: ImuData)
        fun onBattery(data: BatteryData)
        fun onMotors(data: MotorStatusResponse)
        fun onStopAck(ack: StopAck)
        fun onStatus(status: RobotStatus)
        fun onNotice(notice: Notice)
        fun onSkillCatalog(catalog: SkillCatalog)
        fun onSkillState(state: SkillState)
        fun onSkillCommandResult(result: SkillCommandResult)
        fun onSkillEvent(event: SkillEvent)
        fun onError(message: String)
        fun onUnhandled(body: Envelope.BodyCase)
    }

    fun dispatch(envelope: Envelope, sink: Sink) {
        when (envelope.bodyCase) {
            Envelope.BodyCase.CONN -> sink.onConn(envelope.conn)
            Envelope.BodyCase.IMU -> sink.onImu(EnvelopeMapping.imuData(envelope))
            Envelope.BodyCase.BATTERY -> sink.onBattery(EnvelopeMapping.batteryData(envelope))
            Envelope.BodyCase.MOTORS -> sink.onMotors(EnvelopeMapping.motorStatus(envelope))
            Envelope.BodyCase.STOP_ACK -> sink.onStopAck(envelope.stopAck)
            Envelope.BodyCase.STATUS -> sink.onStatus(envelope.status)
            Envelope.BodyCase.NOTICE -> sink.onNotice(envelope.notice)
            Envelope.BodyCase.SKILL_CATALOG -> sink.onSkillCatalog(envelope.skillCatalog)
            Envelope.BodyCase.SKILL_STATE -> sink.onSkillState(envelope.skillState)
            Envelope.BodyCase.SKILL_COMMAND_RESULT -> sink.onSkillCommandResult(envelope.skillCommandResult)
            Envelope.BodyCase.SKILL_EVENT -> sink.onSkillEvent(envelope.skillEvent)
            Envelope.BodyCase.ERROR -> sink.onError(envelope.error.message)
            else -> sink.onUnhandled(envelope.bodyCase)
        }
    }
}
