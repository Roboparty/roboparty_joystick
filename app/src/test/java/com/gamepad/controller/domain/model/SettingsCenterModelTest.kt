// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCenterModelTest {

    private val offline = SpeedUiAvailability(connected = false)
    private val online = SpeedUiAvailability(connected = true)

    private fun reduce(
        state: SettingsCenterState,
        event: SettingsCenterEvent,
        terminal: TerminalType = TerminalType.HANDHELD,
        availability: SpeedUiAvailability = online
    ): SettingsCenterTransition = SettingsCenterReducer.reduce(
        state = state,
        event = event,
        terminal = terminal,
        availability = availability
    )

    private fun toastMessage(transition: SettingsCenterTransition): String? =
        transition.effects.filterIsInstance<SettingsCenterEffect.Toast>().lastOrNull()?.message

    @Test
    fun `all screen sizes show three groups including controller`() {
        for (terminal in TerminalType.entries) {
            assertEquals(
                listOf(SettingsGroup.MOTION, SettingsGroup.CONTROLLER, SettingsGroup.ABOUT),
                SettingsCenterPolicy.visibleGroups(terminal)
            )
            assertTrue(SettingsCenterPolicy.supportsHaptics(terminal))
            assertEquals(1, SettingsCenterPolicy.groupIndex(SettingsGroup.CONTROLLER, terminal))
            assertEquals(2, SettingsCenterPolicy.groupIndex(SettingsGroup.ABOUT, terminal))
        }

        val tabletInitial = SettingsCenterPolicy.initialState("controller", TerminalType.TABLET)
        assertEquals(SettingsGroup.CONTROLLER, tabletInitial.group)

        val handheldController = SettingsCenterPolicy.initialState("controller", TerminalType.HANDHELD)
        assertEquals(SettingsGroup.CONTROLLER, handheldController.group)

        val kept = reduce(handheldController, SettingsCenterEvent.SelectGroup(SettingsGroup.CONTROLLER), TerminalType.TABLET)
        assertEquals(SettingsGroup.CONTROLLER, kept.state.group)
    }

    @Test
    fun `initial about tab restores after safety guide and tablet index maps about`() {
        assertEquals(
            SettingsGroup.ABOUT,
            SettingsCenterPolicy.resolveInitialGroup("about", TerminalType.HANDHELD)
        )
        assertEquals(
            SettingsGroup.ABOUT,
            SettingsCenterPolicy.resolveInitialGroup("about", TerminalType.TABLET)
        )
        assertEquals(2, SettingsCenterPolicy.groupIndex(SettingsGroup.ABOUT, TerminalType.HANDHELD))
        assertEquals(2, SettingsCenterPolicy.groupIndex(SettingsGroup.ABOUT, TerminalType.TABLET))
        assertEquals(
            SettingsGroup.MOTION,
            SettingsCenterPolicy.resolveInitialGroup("unknown-tab", TerminalType.HANDHELD)
        )
    }

    @Test
    fun `group focus movement stays inside visible groups`() {
        var state = SettingsCenterPolicy.initialState(null, TerminalType.HANDHELD)
        state = reduce(state, SettingsCenterEvent.MoveGroup(-5)).state
        assertEquals(SettingsGroup.MOTION, state.group)
        state = reduce(state, SettingsCenterEvent.MoveGroup(1)).state
        assertEquals(SettingsGroup.CONTROLLER, state.group)
        state = reduce(state, SettingsCenterEvent.MoveGroup(1)).state
        assertEquals(SettingsGroup.ABOUT, state.group)
        state = reduce(state, SettingsCenterEvent.MoveGroup(1)).state
        assertEquals(SettingsGroup.ABOUT, state.group)

        var tablet = SettingsCenterPolicy.initialState(null, TerminalType.TABLET)
        tablet = reduce(tablet, SettingsCenterEvent.MoveGroup(1), TerminalType.TABLET).state
        assertEquals(SettingsGroup.CONTROLLER, tablet.group)
        tablet = reduce(tablet, SettingsCenterEvent.SelectGroupIndex(9), TerminalType.TABLET).state
        assertEquals(SettingsGroup.CONTROLLER, tablet.group)
        tablet = reduce(tablet, SettingsCenterEvent.SelectGroupIndex(2), TerminalType.TABLET).state
        assertEquals(SettingsGroup.ABOUT, tablet.group)

        val changed = reduce(
            SettingsCenterState(group = SettingsGroup.CONTROLLER),
            SettingsCenterEvent.TerminalChanged(TerminalType.TABLET)
        )
        assertEquals(SettingsGroup.CONTROLLER, changed.state.group)
    }

    @Test
    fun `speed effective label never claims applied and offline states block edits`() {
        assertEquals(
            SettingsCenterPolicy.EFFECTIVE_UNCONNECTED,
            SettingsCenterPolicy.effectiveSpeedLabel(offline)
        )
        assertEquals(
            SettingsCenterPolicy.EFFECTIVE_UNSYNCED,
            SettingsCenterPolicy.effectiveSpeedLabel(online)
        )

        assertEquals(SettingsCenterPolicy.OFFLINE_NOTICE, SettingsCenterPolicy.offlineNotice(offline))
        assertEquals(
            SettingsCenterPolicy.INTERRUPTED_NOTICE,
            SettingsCenterPolicy.offlineNotice(
                SpeedUiAvailability(connected = true, disconnectedInSession = true)
            )
        )
        assertEquals(
            SettingsCenterPolicy.VALIDATION_NOTICE,
            SettingsCenterPolicy.offlineNotice(
                SpeedUiAvailability(connected = true, validationError = true)
            )
        )
        assertNull(SettingsCenterPolicy.offlineNotice(online))

        val blocked = reduce(
            SettingsCenterState(),
            SettingsCenterEvent.IncreaseSpeed,
            availability = offline
        )
        assertEquals(8, blocked.state.pendingSpeedTenths)
        assertTrue(blocked.effects.filterIsInstance<SettingsCenterEffect.Toast>().single().warning)
        assertEquals(SettingsCenterPolicy.SPEED_BLOCKED_TOAST, toastMessage(blocked))

        val validationBlocked = reduce(
            SettingsCenterState(),
            SettingsCenterEvent.IncreaseSpeed,
            availability = SpeedUiAvailability(connected = true, validationError = true)
        )
        assertEquals(8, validationBlocked.state.pendingSpeedTenths)
        assertEquals(SettingsCenterPolicy.SPEED_VALIDATION_TOAST, toastMessage(validationBlocked))
    }

    @Test
    fun `speed steps clamp range and apply stays clearly ui only`() {
        var state = SettingsCenterState()
        state = reduce(state, SettingsCenterEvent.DecreaseSpeed).state
        assertEquals(7, state.pendingSpeedTenths)
        assertEquals(
            "0.7 m/s",
            SettingsCenterPolicy.formatSpeed(state.pendingSpeedTenths)
        )

        repeat(20) { state = reduce(state, SettingsCenterEvent.DecreaseSpeed).state }
        assertEquals(SettingsCenterPolicy.SPEED_MIN_TENTHS, state.pendingSpeedTenths)
        repeat(30) { state = reduce(state, SettingsCenterEvent.IncreaseSpeed).state }
        assertEquals(SettingsCenterPolicy.SPEED_MAX_TENTHS, state.pendingSpeedTenths)

        state = reduce(
            state,
            SettingsCenterEvent.SetPendingSpeed(8)
        ).state
        assertEquals(8, state.pendingSpeedTenths)
        // 无 diff 时确认给出 HTML 提示，不产生下发
        val noChange = reduce(state, SettingsCenterEvent.ConfirmApply)
        assertEquals(SettingsCenterPolicy.SPEED_NO_CHANGE_TOAST, toastMessage(noChange))
        val sliderHint = reduce(state, SettingsCenterEvent.ConfirmSliderFocus)
        assertEquals(SettingsCenterPolicy.SPEED_APPLY_HINT, toastMessage(sliderHint))

        state = reduce(state, SettingsCenterEvent.SetPendingSpeed(6)).state
        val applied = reduce(state, SettingsCenterEvent.ConfirmApply)
        assertEquals(6, applied.state.pendingSpeedTenths)
        assertEquals(6, applied.state.baselineSpeedTenths)
        assertEquals(SettingsCenterPolicy.UI_ONLY_CONFIRMED_TOAST, toastMessage(applied))
        assertEquals(
            SettingsCenterPolicy.EFFECTIVE_UNSYNCED,
            SettingsCenterPolicy.effectiveSpeedLabel(online)
        )
        assertNull(applied.state.highSpeedWarningTenths)
    }

    @Test
    fun `high speed requires warning and cancel restores pending to baseline`() {
        var state = reduce(
            SettingsCenterState(),
            SettingsCenterEvent.SetPendingSpeed(10)
        ).state
        val warning = reduce(state, SettingsCenterEvent.ConfirmApply)
        assertEquals(10, warning.state.highSpeedWarningTenths)
        assertNull(toastMessage(warning))

        val cancelled = reduce(warning.state, SettingsCenterEvent.CancelHighSpeedWarning)
        assertNull(cancelled.state.highSpeedWarningTenths)
        assertEquals(8, cancelled.state.pendingSpeedTenths)

        val confirmed = reduce(warning.state, SettingsCenterEvent.ConfirmHighSpeedWarning)
        assertNull(confirmed.state.highSpeedWarningTenths)
        assertEquals(10, confirmed.state.pendingSpeedTenths)
        assertEquals(10, confirmed.state.baselineSpeedTenths)
        assertEquals(SettingsCenterPolicy.UI_ONLY_CONFIRMED_TOAST, toastMessage(confirmed))

        val reset = reduce(confirmed.state, SettingsCenterEvent.ResetDefault)
        assertEquals(8, reset.state.pendingSpeedTenths)
        assertEquals(8, reset.state.baselineSpeedTenths)
        assertEquals(SettingsCenterPolicy.UI_ONLY_CONFIRMED_TOAST, toastMessage(reset))
    }

    @Test
    fun `back discards uncommitted speed once then closes and exit closes directly`() {
        var state = reduce(
            SettingsCenterState(),
            SettingsCenterEvent.SetPendingSpeed(9)
        ).state
        val firstBack = reduce(state, SettingsCenterEvent.Back)
        assertEquals(8, firstBack.state.pendingSpeedTenths)
        assertEquals(SettingsCenterPolicy.SPEED_DISCARDED_TOAST, toastMessage(firstBack))
        assertTrue(firstBack.effects.none { it == SettingsCenterEffect.Close })

        val secondBack = reduce(firstBack.state, SettingsCenterEvent.Back)
        assertEquals(listOf(SettingsCenterEffect.Close), secondBack.effects)

        val dirty = reduce(state, SettingsCenterEvent.Exit)
        assertEquals(8, dirty.state.pendingSpeedTenths)
        assertEquals(listOf<SettingsCenterEffect>(SettingsCenterEffect.Close), dirty.effects)
        assertNull(toastMessage(dirty))

        val modal = reduce(
            reduce(state, SettingsCenterEvent.ConfirmApply).state,
            SettingsCenterEvent.Back
        )
        assertNull(modal.state.highSpeedWarningTenths)
        assertEquals(8, modal.state.pendingSpeedTenths)
        assertTrue(modal.effects.isEmpty())

        // 切到其它分组后 B 直接返回，不按运动页规则吞第一次 B
        val about = reduce(
            reduce(state, SettingsCenterEvent.SelectGroup(SettingsGroup.ABOUT)).state,
            SettingsCenterEvent.Back
        )
        assertNotNull(about.effects.firstOrNull { it == SettingsCenterEffect.Close })
    }

    @Test
    fun `about rows use real version and hide empty fields and robot entry gates on content`() {
        assertEquals(
            listOf(
                "应用名称" to "RP1-App",
                "当前版本" to "V1.3.0",
                "适用机型" to "RP1.3 系列人形机器人"
            ),
            SettingsCenterPolicy.aboutRows("1.3.0")
        )
        assertEquals("V2.3.0", SettingsCenterPolicy.formatAppVersion("v2.3.0"))
        assertEquals(
            listOf(
                "应用名称" to "RP1-App",
                "适用机型" to "RP1.3 系列人形机器人"
            ),
            SettingsCenterPolicy.aboutRows("  ")
        )
        assertFalse(
            SettingsCenterPolicy.hasRobotInfo(
                connected = false,
                hasPublicAbout = false,
                hasFullAbout = false
            )
        )
        assertTrue(
            SettingsCenterPolicy.hasRobotInfo(
                connected = false,
                hasPublicAbout = true,
                hasFullAbout = false
            )
        )
        assertTrue(
            SettingsCenterPolicy.hasRobotInfo(
                connected = true,
                hasPublicAbout = false,
                hasFullAbout = false
            )
        )
    }
}
