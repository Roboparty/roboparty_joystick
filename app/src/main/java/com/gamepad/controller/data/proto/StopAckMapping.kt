// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.proto

import com.gamepad.controller.domain.service.StopReceipt
import com.gamepad.controller.domain.service.StopReceiptStage
import roboparty.v1.Auth.StopAck

/** Maps proto StopAck (including the immediate "received" receipt) to the four-stage client model. */
object StopAckMapping {

    fun stage(status: String, received: Boolean = false): StopReceiptStage? = when (status) {
        "received" -> StopReceiptStage.RECEIVED
        "stopped" -> StopReceiptStage.STOPPED
        "failed" -> StopReceiptStage.FAILED
        "cleared" -> StopReceiptStage.CLEARED
        else -> if (received) StopReceiptStage.RECEIVED else null
    }

    fun receipt(ack: StopAck): StopReceipt? {
        val stage = stage(ack.status, ack.received) ?: return null
        return StopReceipt(
            requestId = ack.requestId,
            stage = stage,
            status = ack.status,
            confirmed = ack.confirmed,
            softwareStopped = ack.softwareStopped,
            motorState = ack.motorState,
            estopState = ack.estopState,
            reason = ack.reason,
            receivedAtMs = ack.receivedAtMs,
            confirmedAtMs = ack.confirmedAtMs
        )
    }
}
