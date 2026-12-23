// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test
import roboparty.v1.Skill.SkillState

class RobotBodyStateMapperTest {

    private fun state(
        state: String = "",
        resetting: Boolean = false,
        stale: Boolean = false
    ): SkillState = SkillState.newBuilder()
        .setState(state)
        .setResetting(resetting)
        .setStale(stale)
        .build()

    @Test
    fun disabledMapsToDisabled() {
        val ui = RobotBodyStateMapper.map(state("disabled"))
        assertEquals(RobotBodyState.DISABLED, ui.state)
        assertEquals("失能", ui.label)
    }

    @Test
    fun enabledWithoutResettingMapsToEnabled() {
        val ui = RobotBodyStateMapper.map(state("enabled", resetting = false))
        assertEquals(RobotBodyState.ENABLED, ui.state)
        assertEquals("已使能", ui.label)
    }

    @Test
    fun enabledWithResettingMapsToResetting() {
        val ui = RobotBodyStateMapper.map(state("enabled", resetting = true))
        assertEquals(RobotBodyState.RESETTING, ui.state)
        assertEquals("复位中", ui.label)
    }

    @Test
    fun resetMapsToResetWaitingForInference() {
        val ui = RobotBodyStateMapper.map(state("reset"))
        assertEquals(RobotBodyState.RESET, ui.state)
        assertEquals("已复位（待开始推理）", ui.label)
    }

    @Test
    fun inferenceMapsToInference() {
        val ui = RobotBodyStateMapper.map(state("inference"))
        assertEquals(RobotBodyState.INFERENCE, ui.state)
        assertEquals("推理中", ui.label)
    }

    @Test
    fun emptyAndUnknownMapToUnknown() {
        val empty = RobotBodyStateMapper.map(state(""))
        assertEquals(RobotBodyState.UNKNOWN, empty.state)
        assertEquals("状态未知", empty.label)

        val unknown = RobotBodyStateMapper.map(state("calibrating"))
        assertEquals(RobotBodyState.UNKNOWN, unknown.state)
        assertEquals("状态未知", unknown.label)

        val nullState = RobotBodyStateMapper.map(null)
        assertEquals(RobotBodyState.UNKNOWN, nullState.state)
        assertEquals("状态未知", nullState.label)
    }

    @Test
    fun staleOverridesOldStateInsteadOfShowingStaleFact() {
        val stale = RobotBodyStateMapper.map(state("enabled", stale = true))
        assertEquals(RobotBodyState.STALE, stale.state)
        assertEquals("状态过期", stale.label)

        val staleInference = RobotBodyStateMapper.map(state("inference", stale = true))
        assertEquals(RobotBodyState.STALE, staleInference.state)
        assertEquals("状态过期", staleInference.label)
    }

    @Test
    fun resettingOnlyOverridesEnabledState() {
        val disabledResetting = RobotBodyStateMapper.map(state("disabled", resetting = true))
        assertEquals(RobotBodyState.DISABLED, disabledResetting.state)
        assertEquals("失能", disabledResetting.label)

        val resetResetting = RobotBodyStateMapper.map(state("reset", resetting = true))
        assertEquals(RobotBodyState.RESET, resetResetting.state)
        assertEquals("已复位（待开始推理）", resetResetting.label)
    }

    @Test
    fun stateTextIsTrimmedAndCaseInsensitive() {
        val ui = RobotBodyStateMapper.map(state(" Enabled "))
        assertEquals(RobotBodyState.ENABLED, ui.state)
        assertEquals("已使能", ui.label)
    }
}
