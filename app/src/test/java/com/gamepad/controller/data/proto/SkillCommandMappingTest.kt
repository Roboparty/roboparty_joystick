// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.proto

import org.junit.Assert.assertEquals
import org.junit.Test
import roboparty.v1.EnvelopeOuterClass.Envelope

class SkillCommandMappingTest {

    @Test
    fun skillExecuteEnvelopeCarriesRequestAndSkillIds() {
        val envelope = EnvelopeMapping.skillExecuteEnvelope("req-1", "wave/motion/wave")
        assertEquals(Envelope.BodyCase.SKILL_EXECUTE, envelope.bodyCase)
        assertEquals("req-1", envelope.skillExecute.requestId)
        assertEquals("wave/motion/wave", envelope.skillExecute.skillId)
    }

    @Test
    fun skillAbortEnvelopeCarriesRequestId() {
        val envelope = EnvelopeMapping.skillAbortEnvelope("req-2")
        assertEquals(Envelope.BodyCase.SKILL_ABORT, envelope.bodyCase)
        assertEquals("req-2", envelope.skillAbort.requestId)
    }
}
