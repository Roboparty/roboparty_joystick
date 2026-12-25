// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.domain.model.DeveloperModeController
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
}
