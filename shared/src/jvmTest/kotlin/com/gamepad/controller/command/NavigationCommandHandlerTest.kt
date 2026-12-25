// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationCommandHandlerTest {

    private class FakeBackend : NavigationCommandBackend {
        var snapshot: UiNavigationSnapshot? = UiNavigationSnapshot(AppRoute.HOME, null)
        var lastRoute: AppRoute? = null
        var lastTab: String? = null
        var calls = 0

        override fun snapshot(): UiNavigationSnapshot? = snapshot

        override fun navigate(route: AppRoute, settingsTab: String?): UiNavigationSnapshot? {
            if (snapshot == null) return null
            calls++
            lastRoute = route
            lastTab = settingsTab
            snapshot = UiNavigationSnapshot(
                route,
                if (route == AppRoute.SETTINGS) settingsTab else null
            )
            return snapshot
        }
    }

    private fun dispatch(backend: NavigationCommandBackend, line: String): CommandReply =
        CommandRouter("entry", NavigationCommandHandler(backend).specs())
            .dispatch(Argv.split(line))

    @Test
    fun `status reports current route and settings tab`() {
        val backend = FakeBackend()
        backend.snapshot = UiNavigationSnapshot(AppRoute.SETTINGS, "about")
        val reply = dispatch(backend, "ui status")
        assertEquals(CommandReply.OK, reply.code)
        assertEquals("route=settings settings_tab=about", reply.body)
    }

    @Test
    fun `route switches real reducer targets and maps about developer aliases`() {
        val backend = FakeBackend()
        assertEquals("route=settings settings_tab=about", dispatch(backend, "ui route about").body)
        assertEquals(AppRoute.SETTINGS, backend.lastRoute)
        assertEquals("about", backend.lastTab)
        assertEquals("route=settings settings_tab=developer", dispatch(backend, "ui route developer").body)
        assertEquals("route=discover settings_tab=none", dispatch(backend, "ui route discover").body)
        assertEquals("route=mydevices settings_tab=none", dispatch(backend, "ui route my-devices").body)
        assertEquals("route=settings settings_tab=controller", dispatch(backend, "ui route settings --tab controller").body)
        assertEquals("route=control settings_tab=none", dispatch(backend, "ui route control").body)
        assertEquals(6, backend.calls)
    }

    @Test
    fun `invalid navigation args and not running are explicit errors`() {
        val backend = FakeBackend()
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "ui route").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "ui route nope").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "ui route home --tab about").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "ui route settings --tab nope").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(backend, "ui status extra").code)
        backend.snapshot = null
        val notReady = dispatch(backend, "ui status")
        assertEquals(CommandReply.NOT_READY, notReady.code)
        assertTrue(notReady.body.contains("App 未运行"))
    }

    @Test
    fun `help lists ui commands`() {
        val reply = CommandRouter("entry", NavigationCommandHandler(FakeBackend()).specs()).dispatch(emptyList())
        assertTrue(reply.body.contains("ui status"))
        assertTrue(reply.body.contains("ui route"))
    }
}
