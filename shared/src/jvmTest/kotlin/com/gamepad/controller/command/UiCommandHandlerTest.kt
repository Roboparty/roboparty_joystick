// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.presentation.ui.UiActionNode
import com.gamepad.controller.presentation.ui.UiActionRegistry
import com.gamepad.controller.presentation.ui.UiActionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiCommandHandlerTest {

    private class FakeUiBackend(val registry: UiActionRegistry) : UiActionCommandBackend {
        override fun nodes(prefix: String?): List<UiActionNode> = registry.nodes(prefix)
        override fun click(id: String): UiActionResult = registry.click(id)
        override fun input(id: String, text: String): UiActionResult = registry.input(id, text)
    }

    private class FakeNavigationBackend : NavigationCommandBackend {
        var snapshot: UiNavigationSnapshot? = UiNavigationSnapshot(AppRoute.HOME, null)
        var lastRoute: AppRoute? = null
        var lastTab: String? = null

        override fun snapshot(): UiNavigationSnapshot? = snapshot
        override fun navigate(route: AppRoute, settingsTab: String?): UiNavigationSnapshot? {
            if (snapshot == null) return null
            lastRoute = route
            lastTab = settingsTab
            snapshot = UiNavigationSnapshot(route, if (route == AppRoute.SETTINGS) settingsTab else null)
            return snapshot
        }
    }

    private fun router(
        registry: UiActionRegistry,
        navigation: NavigationCommandBackend = FakeNavigationBackend()
    ): CommandRouter = CommandRouter(
        "entry",
        NavigationCommandHandler(navigation).specs() + UiCommandHandler(FakeUiBackend(registry)).specs()
    )

    private fun dispatch(registry: UiActionRegistry, line: String): CommandReply =
        router(registry).dispatch(Argv.split(line))

    @Test
    fun `ui nodes lists nodes with prefix filter escaping and truncation`() {
        val registry = UiActionRegistry()
        assertEquals("nodes=0", dispatch(registry, "ui nodes").body)

        registry.register(id = "home.nav.settings", text = "设置") {}
        registry.register(id = "settings.tab.about", enabled = false, text = "关于应用") {}
        registry.register(id = "settings.tab.developer", text = "第一行\n第二行\t" + "长".repeat(200)) {}

        val all = dispatch(registry, "ui nodes")
        assertEquals(CommandReply.OK, all.code)
        assertTrue(all.body.startsWith("nodes=3\n"))
        assertTrue(all.body.contains("id=home.nav.settings enabled=1 text=设置"))
        assertTrue(all.body.contains("id=settings.tab.about enabled=0 text=关于应用"))

        val filtered = dispatch(registry, "ui nodes settings.tab.about")
        assertEquals(CommandReply.OK, filtered.code)
        assertTrue(filtered.body.startsWith("nodes=1\n"))
        assertTrue(filtered.body.contains("id=settings.tab.about enabled=0 text=关于应用"))
        assertFalse(filtered.body.contains("home.nav.settings"))

        val weird = dispatch(registry, "ui nodes settings.tab.developer")
        assertTrue(weird.body.contains("text=第一行\\n第二行\\t"))
        val textLine = weird.body.lines().first { it.startsWith("id=settings.tab.developer") }
        assertTrue(textLine.length < 180)
        assertTrue(textLine.endsWith("..."))

        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui nodes a b").code)
    }

    @Test
    fun `ui click invokes real callback and reports not found disabled and callback exceptions`() {
        val registry = UiActionRegistry()
        var clicks = 0
        registry.register(id = "home.nav.settings", text = "设置") { clicks++ }
        registry.register(id = "home.cta", enabled = false, text = "连接中") {}
        registry.register(id = "broken.action") { error("boom") }

        val ok = dispatch(registry, "ui click home.nav.settings")
        assertEquals(CommandReply.OK, ok.code)
        assertEquals("clicked id=home.nav.settings", ok.body)
        assertEquals(1, clicks)

        val notFound = dispatch(registry, "ui click home.nav.setings")
        assertEquals(CommandReply.NOT_READY, notFound.code)
        assertTrue(notFound.body.contains("reason=node_not_found"))
        assertTrue(notFound.body.contains("id=home.nav.setings"))
        assertTrue(notFound.body.contains("home.nav.settings"))

        val disabled = dispatch(registry, "ui click home.cta")
        assertEquals(CommandReply.NOT_READY, disabled.code)
        assertTrue(disabled.body.contains("reason=node_disabled"))
        assertTrue(disabled.body.contains("id=home.cta"))

        val failed = dispatch(registry, "ui click broken.action")
        assertEquals(CommandReply.FAILED, failed.code)
        assertTrue(failed.body.contains("reason=action_failed"))
        assertTrue(failed.body.contains("id=broken.action"))
        assertTrue(failed.body.contains("boom"))

        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui click").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui click a b").code)
    }

    @Test
    fun `ui input updates real text callback and validates arguments and node state`() {
        val registry = UiActionRegistry()
        var value = ""
        registry.register(
            id = "settings.developer.virtual.add.input",
            text = "",
            kind = "input",
            onInput = { value = it }
        ) { }
        registry.register(id = "settings.developer.virtual.add", text = "添加") {}
        registry.register(id = "disabled.input", enabled = false, kind = "input", onInput = {}) {}
        registry.register(id = "broken.input", kind = "input", onInput = { error("bad input") }) {}

        val ok = dispatch(registry, "ui input settings.developer.virtual.add.input --text 客厅")
        assertEquals(CommandReply.OK, ok.code)
        assertEquals("input id=settings.developer.virtual.add.input", ok.body)
        assertEquals("客厅", value)

        val notInput = dispatch(registry, "ui input settings.developer.virtual.add --text x")
        assertEquals(CommandReply.NOT_READY, notInput.code)
        assertTrue(notInput.body.contains("reason=node_not_input"))

        val disabled = dispatch(registry, "ui input disabled.input --text x")
        assertEquals(CommandReply.NOT_READY, disabled.code)
        assertTrue(disabled.body.contains("reason=node_disabled"))

        val failed = dispatch(registry, "ui input broken.input --text x")
        assertEquals(CommandReply.FAILED, failed.code)
        assertTrue(failed.body.contains("reason=input_failed"))

        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui input").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui input x").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(registry, "ui input x y --text z").code)
    }

    @Test
    fun `ui status and route remain compatible in combined command table`() {
        val registry = UiActionRegistry()
        val nav = FakeNavigationBackend().apply { snapshot = UiNavigationSnapshot(AppRoute.SETTINGS, "about") }
        val router = router(registry, nav)
        val status = router.dispatch(Argv.split("ui status"))
        assertEquals(CommandReply.OK, status.code)
        assertEquals("route=settings settings_tab=about", status.body)

        val route = router.dispatch(Argv.split("ui route developer"))
        assertEquals(CommandReply.OK, route.code)
        assertEquals("route=settings settings_tab=developer", route.body)
        assertEquals(AppRoute.SETTINGS, nav.lastRoute)
        assertEquals("developer", nav.lastTab)

        val help = router.dispatch(emptyList())
        assertTrue(help.body.contains("ui status"))
        assertTrue(help.body.contains("ui route"))
        assertTrue(help.body.contains("ui nodes"))
        assertTrue(help.body.contains("ui click"))
        assertTrue(help.body.contains("ui input"))
    }

    @Test
    fun `debug exposure rule rejects ui commands in perf and release builds`() {
        val registry = UiActionRegistry()
        registry.register(id = "home.nav.settings") {}
        val exposed = CommandExposure.isExposed(debugBuild = false)
        assertFalse(exposed)
        val rejection = CommandExposure.rejection()
        assertEquals(CommandReply.NOT_EXPOSED, rejection.code)
        assertTrue(rejection.resultData().startsWith("err code=${CommandReply.NOT_EXPOSED}"))
        // debug 下命令走同一处理器，返回真实结果。
        val reply = dispatch(registry, "ui click home.nav.settings")
        assertEquals(CommandReply.OK, reply.code)
    }
}
