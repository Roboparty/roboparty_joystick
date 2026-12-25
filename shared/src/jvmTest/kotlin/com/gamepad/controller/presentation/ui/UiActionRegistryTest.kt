// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiActionRegistryTest {

    @Test
    fun `register update unregister and prefix filtering`() {
        val registry = UiActionRegistry()
        var clicks = 0
        val handle = registry.register(
            id = "home.nav.settings",
            enabled = true,
            text = "设置",
            selected = false,
            onAction = { clicks++ }
        )
        registry.register(
            id = "home.nav.guide",
            enabled = false,
            text = "使用引导",
            onAction = {}
        )
        registry.register(id = "settings.tab.about", text = "关于应用") {}

        assertEquals(3, registry.nodes().size)
        assertEquals("home.nav.guide", registry.nodes().first().id)
        assertEquals(listOf("home.nav.guide", "home.nav.settings"), registry.nodes("home.nav.").map { it.id })
        assertEquals(listOf("settings.tab.about"), registry.nodes("settings.").map { it.id })
        assertTrue(registry.nodes("missing.").isEmpty())

        val node = registry.find("home.nav.settings")
        assertNotNull(node)
        assertTrue(node!!.enabled)
        assertEquals("设置", node.text)
        assertEquals(false, node.selected)

        assertEquals(UiActionResult.Ok("home.nav.settings"), registry.click("home.nav.settings"))
        assertEquals(1, clicks)

        registry.update(handle, enabled = false, text = "设置(禁用)", selected = true)
        val updated = registry.find("home.nav.settings")!!
        assertFalse(updated.enabled)
        assertEquals("设置(禁用)", updated.text)
        assertEquals(true, updated.selected)

        val disabled = registry.click("home.nav.settings")
        assertTrue(disabled is UiActionResult.Disabled)
        assertEquals(1, clicks)

        var latestClicks = 0
        registry.update(
            handle,
            enabled = true,
            text = "设置",
            onAction = { latestClicks += 10 }
        )
        assertEquals(UiActionResult.Ok("home.nav.settings"), registry.click("home.nav.settings"))
        assertEquals(10, latestClicks)
        assertEquals(1, clicks)

        registry.unregister(handle)
        assertNull(registry.find("home.nav.settings"))
        assertTrue(registry.click("home.nav.settings") is UiActionResult.NotFound)
        assertEquals(2, registry.nodes().size)
    }

    @Test
    fun `duplicate id uses latest registration and stale handle cannot remove or update it`() {
        val registry = UiActionRegistry()
        var oldCalls = 0
        var newCalls = 0
        val oldHandle = registry.register(
            id = "settings.tab.about",
            enabled = true,
            text = "旧",
            onAction = { oldCalls++ }
        )
        val newHandle = registry.register(
            id = "settings.tab.about",
            enabled = true,
            text = "新",
            onAction = { newCalls++ }
        )

        assertEquals(1, registry.nodes().size)
        assertEquals("新", registry.find("settings.tab.about")!!.text)
        registry.unregister(oldHandle)
        assertEquals("新", registry.find("settings.tab.about")!!.text)
        registry.update(oldHandle, enabled = false, text = "旧更新")
        assertTrue(registry.find("settings.tab.about")!!.enabled)
        assertEquals("新", registry.find("settings.tab.about")!!.text)

        registry.click("settings.tab.about")
        assertEquals(0, oldCalls)
        assertEquals(1, newCalls)

        registry.unregister(newHandle)
        assertNull(registry.find("settings.tab.about"))
    }

    @Test
    fun `click not found gives nearby suggestions and callback exception does not crash`() {
        val registry = UiActionRegistry()
        registry.register(id = "home.nav.settings") {}
        registry.register(id = "home.nav.guide") {}
        registry.register(id = "settings.tab.about") {}

        val notFound = registry.click("home.nav.setings")
        assertTrue(notFound is UiActionResult.NotFound)
        val missing = notFound as UiActionResult.NotFound
        assertTrue(missing.suggestions.contains("home.nav.settings"))
        assertTrue(missing.suggestions.size <= 3)

        registry.register(id = "broken.action") { error("boom") }
        val failed = registry.click("broken.action")
        assertTrue(failed is UiActionResult.Failed)
        assertEquals("boom", (failed as UiActionResult.Failed).message)
    }

    @Test
    fun `input uses real onInput callback and rejects non-input or disabled nodes`() {
        val registry = UiActionRegistry()
        var inputValue = ""
        val handle = registry.register(
            id = "settings.developer.virtual.add.input",
            text = "",
            kind = "input",
            onInput = { inputValue = it }
        )
        registry.register(id = "settings.developer.virtual.add", text = "添加") {}
        registry.register(
            id = "settings.developer.virtual.frozen.input",
            enabled = false,
            kind = "input",
            onInput = {}
        )

        assertEquals(UiActionResult.Ok("settings.developer.virtual.add.input"), registry.input(
            "settings.developer.virtual.add.input",
            "客厅机器人"
        ))
        assertEquals("客厅机器人", inputValue)

        assertTrue(registry.input("settings.developer.virtual.add", "x") is UiActionResult.NotInput)
        assertTrue(
            registry.input("settings.developer.virtual.frozen.input", "x") is UiActionResult.Disabled
        )
        assertTrue(registry.input("missing", "x") is UiActionResult.NotFound)

        registry.update(handle, enabled = true, text = "当前值", onInput = { inputValue = "updated:$it" })
        registry.input("settings.developer.virtual.add.input", "新名")
        assertEquals("updated:新名", inputValue)
    }

    @Test
    fun `input succeeds after onInput is added to existing registration`() {
        val registry = UiActionRegistry()
        var received = ""
        val handle = registry.register(
            id = "settings.developer.virtual.add.input",
            kind = "input"
        )

        assertTrue(
            registry.input("settings.developer.virtual.add.input", "客厅机器人") is UiActionResult.NotInput
        )

        registry.update(
            handle = handle,
            enabled = true,
            text = "",
            onInput = { received = it }
        )

        assertEquals(
            UiActionResult.Ok("settings.developer.virtual.add.input"),
            registry.input("settings.developer.virtual.add.input", "客厅机器人")
        )
        assertEquals("客厅机器人", received)
    }

    @Test
    fun `multiple sessions and windows keep independent registries`() {
        val handheld = UiActionRegistry()
        val tablet = UiActionRegistry()
        var handheldClicks = 0
        var tabletClicks = 0
        handheld.register(id = "home.nav.settings", text = "掌机设置") { handheldClicks++ }
        tablet.register(id = "home.nav.settings", text = "平板设置") { tabletClicks++ }
        tablet.register(id = "tablet.only", text = "仅平板") {}

        assertEquals("掌机设置", handheld.find("home.nav.settings")!!.text)
        assertEquals("平板设置", tablet.find("home.nav.settings")!!.text)
        assertNull(handheld.find("tablet.only"))
        assertTrue(tablet.find("tablet.only") != null)

        handheld.click("home.nav.settings")
        assertEquals(1, handheldClicks)
        assertEquals(0, tabletClicks)
        assertEquals(1, handheld.nodes().size)
        assertEquals(2, tablet.nodes().size)

        handheld.clear()
        assertEquals(0, handheld.nodes().size)
        assertEquals(2, tablet.nodes().size)
    }
}
