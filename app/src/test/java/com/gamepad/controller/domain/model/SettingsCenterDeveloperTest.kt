// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsCenterDeveloperTest {

    @Test
    fun `developer group hidden until enabled and visible as fourth group`() {
        for (terminal in TerminalType.entries) {
            assertEquals(
                listOf(SettingsGroup.MOTION, SettingsGroup.CONTROLLER, SettingsGroup.ABOUT),
                SettingsCenterPolicy.visibleGroups(terminal, developerModeEnabled = false)
            )
            assertEquals(
                listOf(
                    SettingsGroup.MOTION,
                    SettingsGroup.CONTROLLER,
                    SettingsGroup.ABOUT,
                    SettingsGroup.DEVELOPER
                ),
                SettingsCenterPolicy.visibleGroups(terminal, developerModeEnabled = true)
            )
            assertEquals(3, SettingsCenterPolicy.groupIndex(SettingsGroup.DEVELOPER, terminal, true))
            assertEquals(
                SettingsGroup.DEVELOPER,
                SettingsCenterPolicy.resolveInitialGroup("developer", terminal, true)
            )
            assertEquals(
                SettingsGroup.MOTION,
                SettingsCenterPolicy.resolveInitialGroup("developer", terminal, false)
            )
        }
    }

    @Test
    fun `selecting developer group is rejected while disabled`() {
        val availability = SpeedUiAvailability()
        val disabled = SettingsCenterReducer.reduce(
            SettingsCenterState(),
            SettingsCenterEvent.SelectGroup(SettingsGroup.DEVELOPER),
            TerminalType.HANDHELD,
            availability,
            developerModeEnabled = false
        )
        assertEquals(SettingsGroup.MOTION, disabled.state.group)

        val enabled = SettingsCenterReducer.reduce(
            SettingsCenterState(),
            SettingsCenterEvent.SelectGroup(SettingsGroup.DEVELOPER),
            TerminalType.HANDHELD,
            availability,
            developerModeEnabled = true
        )
        assertEquals(SettingsGroup.DEVELOPER, enabled.state.group)
    }
}
