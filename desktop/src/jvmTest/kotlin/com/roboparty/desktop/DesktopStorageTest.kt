// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.domain.model.DeveloperModeController
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopStorageTest {

    @Test
    fun `file storage persists values and reloads from disk`() {
        val dir = Files.createTempDirectory("rp-desktop-storage")
        try {
            val storage = FilePlatformStorage(dir)
            val dev = storage.open("developer_mode")
            assertFalse(dev.getBoolean("enabled", false))
            dev.putBoolean("enabled", true)
            dev.putString("name", "掌机")
            dev.putInt("count", 3)
            dev.putLong("ts", 123456789L)

            val reloaded = FilePlatformStorage(dir).open("developer_mode")
            assertTrue(reloaded.getBoolean("enabled", false))
            assertEquals("掌机", reloaded.getString("name"))
            assertEquals(3, reloaded.getInt("count"))
            assertEquals(123456789L, reloaded.getLong("ts"))
            assertTrue(reloaded.contains("name"))

            reloaded.remove("name")
            assertFalse(FilePlatformStorage(dir).open("developer_mode").contains("name"))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `handheld and tablet profiles are isolated and survive controller restart`() {
        val root = Files.createTempDirectory("rp-desktop-profiles")
        try {
            val handheldDir = root.resolve("profiles").resolve("handheld")
            val tabletDir = root.resolve("profiles").resolve("tablet")
            val handheld = DeveloperModeController(
                DeveloperModeStore(FilePlatformStorage(handheldDir)),
                DesktopClock()
            )
            val tablet = DeveloperModeController(
                DeveloperModeStore(FilePlatformStorage(tabletDir)),
                DesktopClock()
            )
            handheld.setEnabled(true)
            handheld.setShowVirtualDebug(true)

            assertTrue(handheld.enabled)
            assertTrue(handheld.showVirtualDebug)
            assertFalse(tablet.enabled)
            assertFalse(tablet.showVirtualDebug)

            val reopenedHandheld = DeveloperModeController(
                DeveloperModeStore(FilePlatformStorage(handheldDir)),
                DesktopClock()
            )
            val reopenedTablet = DeveloperModeController(
                DeveloperModeStore(FilePlatformStorage(tabletDir)),
                DesktopClock()
            )
            assertTrue(reopenedHandheld.enabled)
            assertTrue(reopenedHandheld.showVirtualDebug)
            assertFalse(reopenedTablet.enabled)
            assertFalse(reopenedTablet.showVirtualDebug)
            assertTrue(Files.isRegularFile(handheldDir.resolve("developer_mode.properties")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `user data dir follows platform conventions`() {
        assertEquals(
            java.nio.file.Paths.get("/custom/data", "roboparty-joystick"),
            resolveUserDataDir(
                env = mapOf("XDG_DATA_HOME" to "/custom/data"),
                osName = "Linux",
                userHome = "/home/user"
            )
        )
        assertEquals(
            java.nio.file.Paths.get("/home/user", ".local", "share", "roboparty-joystick"),
            resolveUserDataDir(env = emptyMap(), osName = "Linux", userHome = "/home/user")
        )
        assertEquals(
            java.nio.file.Paths.get("C:\\Users\\u\\AppData\\Local", "roboparty-joystick"),
            resolveUserDataDir(
                env = mapOf("LOCALAPPDATA" to "C:\\Users\\u\\AppData\\Local"),
                osName = "Windows 11",
                userHome = "C:\\Users\\u"
            )
        )
        assertEquals(
            java.nio.file.Paths.get("/Users/u", "Library", "Application Support", "roboparty-joystick"),
            resolveUserDataDir(env = emptyMap(), osName = "Mac OS X", userHome = "/Users/u")
        )
    }

    @Test
    fun `initial window positions keep both windows visible and separated`() {
        val screens = listOf(
            DesktopScreen(4096, 490, 2048, 1152),
            DesktopScreen(0, 0, 2048, 1152)
        )
        val positions = computeWindowPositions(screens, 808f, 479f, 1280f, 824f)
        val handheld = positions.getValue("handheld")
        val tablet = positions.getValue("tablet")
        assertTrue(handheld.first >= 0 && handheld.first + 808 <= 2048)
        assertTrue(handheld.second >= 0 && handheld.second + 479 <= 1152)
        assertTrue(tablet.first >= 4096 && tablet.first + 1280 <= 6144)
        assertTrue(tablet.second >= 490 && tablet.second + 824 <= 1642)

        val singleWide = computeWindowPositions(
            listOf(DesktopScreen(0, 0, 2560, 1440)),
            808f, 479f, 1280f, 824f
        )
        assertTrue(singleWide.getValue("handheld").first + 808 <= singleWide.getValue("tablet").first)

        val singleSmall = computeWindowPositions(
            listOf(DesktopScreen(0, 0, 1920, 1080)),
            808f, 479f, 1280f, 824f
        )
        assertTrue(singleSmall.getValue("handheld").first >= 0)
        assertTrue(singleSmall.getValue("tablet").first + 1280 <= 1920)
        assertTrue(singleSmall.getValue("tablet").second + 824 <= 1080)
    }

    @Test
    fun `window profiles match device geometry and titles`() {
        assertEquals(listOf("掌机", "平板"), windowProfiles.map { it.title })
        val handheld = windowProfiles.first { it.title == "掌机" }
        val tablet = windowProfiles.first { it.title == "平板" }
        assertEquals(808.42105f, handheld.widthDp, 0.01f)
        assertEquals(454.73685f, handheld.heightDp, 0.01f)
        assertEquals(808, handheld.configWidthDp)
        assertEquals(383, handheld.configHeightDp)
        assertTrue(handheld.hasGamepad)
        assertEquals(1280f, tablet.widthDp, 0.01f)
        assertEquals(800f, tablet.heightDp, 0.01f)
        assertEquals(1280, tablet.configWidthDp)
        assertEquals(746, tablet.configHeightDp)
        assertFalse(tablet.hasGamepad)
    }

    @Test
    fun `virtual robot profiles are isolated per window profile and persisted`() {
        val root = Files.createTempDirectory("rp-desktop-virtual-robots")
        try {
            val handheldDir = root.resolve("profiles").resolve("handheld")
            val tabletDir = root.resolve("profiles").resolve("tablet")
            val handheld = VirtualRobotManager(FilePlatformStorage(handheldDir), DesktopClock())
            val tablet = VirtualRobotManager(FilePlatformStorage(tabletDir), DesktopClock())

            val first = handheld.add("掌机虚拟")
            handheld.add("掌机第二台")
            tablet.add("平板虚拟")

            assertEquals(listOf("掌机虚拟", "掌机第二台"), handheld.all().map { it.name })
            assertEquals(listOf("平板虚拟"), tablet.all().map { it.name })

            val reloadedHandheld = VirtualRobotManager(FilePlatformStorage(handheldDir), DesktopClock())
            val reloadedTablet = VirtualRobotManager(FilePlatformStorage(tabletDir), DesktopClock())
            assertEquals(listOf("掌机虚拟", "掌机第二台"), reloadedHandheld.all().map { it.name })
            assertEquals(listOf("平板虚拟"), reloadedTablet.all().map { it.name })
            assertEquals(first.pairingCode, reloadedHandheld.get(first.id)?.pairingCode)
            assertTrue(Files.isRegularFile(handheldDir.resolve("virtual_robots.properties")))
            assertTrue(Files.isRegularFile(tabletDir.resolve("virtual_robots.properties")))

            assertEquals("改名后", reloadedHandheld.rename(first.id, "改名后")?.name)
            assertTrue(reloadedHandheld.remove("2"))
            assertEquals(listOf("改名后"), reloadedHandheld.all().map { it.name })
            assertEquals(1, reloadedHandheld.clear().size)
            assertTrue(reloadedHandheld.all().isEmpty())
            assertEquals(listOf("平板虚拟"), reloadedTablet.all().map { it.name })
        } finally {
            root.toFile().deleteRecursively()
        }
    }


    @Test
    fun `work area subtracts taskbar insets and keeps placements inside`() {
        val area = DesktopGeometry.workArea(
            DesktopRect(0, 0, 1920, 1080),
            DesktopInsets(top = 32, bottom = 48)
        )
        assertEquals(DesktopRect(0, 32, 1920, 1000), area)
        val (x, y) = DesktopGeometry.placeInArea(area, 808f, 479f)
        assertTrue(x >= 0 && x + 808 <= 1920)
        assertTrue(y >= 32 && y + 479 <= 1032)
        val (cx, cy) = DesktopGeometry.clampFramePosition(5000, -500, 808, 492, area, margin = 8)
        assertTrue(cx >= 8 && cx + 808 <= 1920 - 8)
        assertTrue(cy >= 32 + 8 && cy + 492 <= 1032 - 8)
    }

    @Test
    fun `initial placements support negative monitors and clamp inside work areas`() {
        val left = DesktopRect(-1920, 0, 1920, 1040)
        val right = DesktopRect(0, 0, 2560, 1440)
        val positions = DesktopGeometry.computePositions(
            screens = listOf(right, left),
            handheldWidthDp = 808f,
            handheldHeightDp = 479f,
            tabletWidthDp = 1280f,
            tabletHeightDp = 824f
        )
        val handheld = positions.getValue("handheld")
        val tablet = positions.getValue("tablet")
        assertTrue(handheld.first >= -1920 && handheld.first + 808 <= 0)
        assertTrue(handheld.second >= 0 && handheld.second + 479 <= 1040)
        assertTrue(tablet.first >= 0 && tablet.first + 1280 <= 2560)
        assertTrue(tablet.second >= 0 && tablet.second + 824 <= 1440)

        val clamp = DesktopGeometry.clampFramePosition(-2500, 900, 808, 492, left, margin = 8)
        assertTrue(clamp.first >= -1920 + 8 && clamp.first + 808 <= -8)
        assertTrue(clamp.second >= 8 && clamp.second + 492 <= 1040 - 8)
    }

    @Test
    fun `frame size keeps content at device viewport dp across display scales`() {
        val insets = DesktopInsets(top = 37)
        val (frameW, frameH) = DesktopGeometry.frameSize(808.42f, 454.74f, insets)
        assertEquals(808, frameW)
        assertEquals(455 + 37, frameH)

        val scale1 = DesktopGeometry.physicalViewportSize(808.42f, 454.74f, 1f)
        val scale15 = DesktopGeometry.physicalViewportSize(808.42f, 454.74f, 1.5f)
        val scale2 = DesktopGeometry.physicalViewportSize(808.42f, 454.74f, 2f)
        assertEquals(808 to 455, scale1)
        assertEquals(1213 to 682, scale15)
        assertEquals(1617 to 909, scale2)
        assertTrue(scale1.first < scale15.first && scale15.first < scale2.first)
    }

    @Test
    fun `initial page resolves only from args or environment`() {
        assertEquals(
            DesktopPage.SETTINGS,
            resolveInitialPage("handheld", emptyArray(), emptyMap())
        )
        assertEquals(
            DesktopPage.DISCOVERY,
            resolveInitialPage("handheld", arrayOf("--page", "discovery"), emptyMap())
        )
        assertEquals(
            DesktopPage.DISCOVERY,
            resolveInitialPage("tablet", arrayOf("--tablet-page=nearby"), emptyMap())
        )
        assertEquals(
            DesktopPage.SETTINGS,
            resolveInitialPage(
                "tablet",
                arrayOf("--page", "discovery", "--tablet-page", "settings"),
                emptyMap()
            )
        )
        assertEquals(
            DesktopPage.DISCOVERY,
            resolveInitialPage(
                "handheld",
                emptyArray(),
                mapOf("ROBOPARTY_DESKTOP_PAGE" to "nearby")
            )
        )
        assertEquals(
            DesktopPage.SETTINGS,
            resolveInitialPage(
                "handheld",
                arrayOf("--page", "discovery"),
                mapOf("ROBOPARTY_DESKTOP_HANDHELD_PAGE" to "settings")
            )
        )
    }


    @Test
    fun `desktop virtual pairing saves binding per profile and enables paired direct connect lookup`() = runBlocking {
        val dir = Files.createTempDirectory("rp-desktop-pairing")
        val otherDir = Files.createTempDirectory("rp-desktop-pairing-other")
        try {
            val session = DesktopWindowSession(windowProfiles.first { it.id == "handheld" }, dir)
            val other = DesktopWindowSession(windowProfiles.first { it.id == "tablet" }, otherDir)
            try {
                val robot = session.virtualRobots.add("客厅")
                val host = VirtualTargets.host(robot.id)
                assertFalse(session.isVirtualPaired(robot))
                session.settings.serverHost = host
                session.settings.serverPort = VirtualTargets.DEFAULT_PORT
                val colorSession = session.pairingUseCase.startColorPairing()
                val outcome = session.pairingUseCase.submitColors(
                    colorSession.sessionId,
                    session.virtualRobots.get(robot.id)!!.pairingColors
                )
                assertEquals(VirtualTargets.serial(robot.id), outcome.serial)
                assertTrue(session.isVirtualPaired(session.virtualRobots.get(robot.id)!!))
                assertTrue(session.bindingStore.load()?.virtualId == robot.id)
                assertEquals(host, session.settings.serverHost)
                // 另一窗口 profile 完全隔离，仍显示未配对。
                assertFalse(other.isVirtualPaired(robot))
                assertTrue(other.bindingStore.loadAll().isEmpty())
                // 重新加载同一 profile 仍保留“历史已配对”绑定，可跳过配对直接连接。
                val reopened = DesktopWindowSession(windowProfiles.first { it.id == "handheld" }, dir)
                assertTrue(reopened.isVirtualPaired(reopened.virtualRobots.get(robot.id)!!))
                assertTrue(reopened.bindingStore.loadAll().any { it.virtualId == robot.id })
            } finally {
                Unit
            }
        } finally {
            dir.toFile().deleteRecursively()
            otherDir.toFile().deleteRecursively()
        }
    }
}
