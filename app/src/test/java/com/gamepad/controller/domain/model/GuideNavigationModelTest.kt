// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideNavigationModelTest {

    private fun home(): HomeUiModel = HomeUiModelFactory.derive(
        HomeInput(
            connectionStatus = ConnectionStatus.DISCONNECTED,
            serverHost = "192.168.50.1",
            serverPort = 9000
        )
    )

    private fun dispatch(
        state: AppSessionState,
        event: AppSessionEvent
    ): AppSessionState = AppSessionReducer.reduce(state, event, home())

    @Test
    fun directoryHasFourGroupsAndAllEightTopicsWithNonEmptyContent() {
        assertEquals(4, GuideCatalog.directoryGroups.size)
        assertEquals(8, GuideCatalog.directoryTopics.size)
        assertEquals(
            listOf(
                "快速上手",
                "连接与配对",
                "开机及起身",
                "实体手柄操作",
                "虚拟摇杆操作",
                "安全须知",
                "结束控制与关机",
                "常见问题"
            ),
            GuideCatalog.directoryTopics.map { it.title }
        )
        for (topic in GuideCatalog.directoryTopics) {
            if (topic == GuideTopic.SAFETY) continue
            val articles = GuideCatalog.articles(topic)
            assertTrue("empty guide topic: $topic", articles.isNotEmpty())
            assertTrue(articles.all { it.title.isNotBlank() && it.body.isNotBlank() })
        }
        assertEquals(3, GuideCatalog.safetyDocs.size)
        assertEquals(
            listOf("吊绳使用与关机规程", "无线通信与软件停止边界", "现场物理安全防护"),
            GuideCatalog.safetyDocs.map { it.title }
        )
        assertTrue(GuideCatalog.safetyDocs.all { it.body.isNotBlank() })
        assertTrue(GuideCatalog.safetyDocs[1].body.contains("软件停止请求"))
        assertTrue(GuideCatalog.safetyDocs[1].body.contains("硬件急停"))
    }

    @Test
    fun resolveSupportsHtmlIdsLegacyHomeLabelsAndTitles() {
        assertEquals(GuideTopic.QUICKSTART, GuideCatalog.resolve("quickstart"))
        assertEquals(GuideTopic.QUICKSTART, GuideCatalog.resolve("快速上手"))
        assertEquals(GuideTopic.CONNECT, GuideCatalog.resolve("connect"))
        assertEquals(GuideTopic.CONNECT, GuideCatalog.resolve("连接方式"))
        assertEquals(GuideTopic.CONNECT, GuideCatalog.resolve("连接与配对"))
        assertEquals(GuideTopic.HANDHELD, GuideCatalog.resolve("操控方式"))
        assertEquals(GuideTopic.SAFETY, GuideCatalog.resolve("safety"))
        assertEquals(GuideTopic.SAFETY, GuideCatalog.resolve("安全须知"))
        assertNull(GuideCatalog.resolve(""))
        assertNull(GuideCatalog.resolve("不存在"))
    }

    @Test
    fun guideFeatureOpensDirectoryAndBackReturnsHome() {
        var state = dispatch(AppSessionState(), AppSessionEvent.FeatureClick(HomeFeatureId.GUIDE))
        assertEquals(AppRoute.GUIDE, state.route)
        assertNull(state.guideTopic)
        assertEquals(GuideReturnTarget.HOME, state.guideReturnTo)
        assertEquals(GuideCatalog.focusOrder.first(), state.guideFocus)

        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.HOME, state.route)
        assertNull(state.guideTopic)
        assertNull(state.guideFocus)
    }

    @Test
    fun directoryTopicBackReturnsToDirectoryThenHome() {
        var state = dispatch(AppSessionState(), AppSessionEvent.FeatureClick(HomeFeatureId.GUIDE))
        state = dispatch(state, AppSessionEvent.GuideTopicClick(GuideTopic.SAFETY))
        assertEquals(AppRoute.GUIDE, state.route)
        assertEquals("安全须知", state.guideTopic)
        assertEquals(GuideReturnTarget.HOME, state.guideReturnTo)
        assertEquals(GuideCatalog.backFocusKey, state.guideFocus)

        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.GUIDE, state.route)
        assertNull(state.guideTopic)
        assertEquals(GuideCatalog.focusOrder.first(), state.guideFocus)

        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.HOME, state.route)
    }

    @Test
    fun homeShortcutTopicsBackReturnDirectlyHome() {
        for (action in listOf(
            HomeCalloutAction.OPEN_GUIDE_CONNECT,
            HomeCalloutAction.OPEN_GUIDE_CONTROL
        )) {
            var state = dispatch(AppSessionState(), AppSessionEvent.CalloutClick(action))
            assertEquals(AppRoute.GUIDE, state.route)
            assertEquals(GuideReturnTarget.HOME_SHORTCUT, state.guideReturnTo)
            assertNotNull(GuideCatalog.resolve(state.guideTopic))
            assertEquals(GuideCatalog.backFocusKey, state.guideFocus)
            state = dispatch(state, AppSessionEvent.Back)
            assertEquals(AppRoute.HOME, state.route)
            assertNull(state.guideTopic)
        }
        for (tool in listOf(HomeToolId.QUICKSTART, HomeToolId.FAQ)) {
            var state = dispatch(AppSessionState(), AppSessionEvent.ToolClick(tool))
            assertEquals(AppRoute.GUIDE, state.route)
            assertEquals(GuideReturnTarget.HOME_SHORTCUT, state.guideReturnTo)
            state = dispatch(state, AppSessionEvent.Back)
            assertEquals(AppRoute.HOME, state.route)
        }
    }

    @Test
    fun homeSafetyFeatureOpensSafetyDocAndBackReturnsHome() {
        var state = dispatch(AppSessionState(), AppSessionEvent.FeatureClick(HomeFeatureId.SAFETY))
        assertEquals(AppRoute.SAFETY, state.route)
        assertEquals(GuideTopic.SAFETY, GuideCatalog.resolve(state.guideTopic))
        assertEquals(GuideReturnTarget.HOME_SHORTCUT, state.guideReturnTo)
        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.HOME, state.route)
    }

    @Test
    fun settingsSafetyBackReturnsToSettingsAbout() {
        var state = dispatch(
            AppSessionState(),
            AppSessionEvent.OpenGuide(GuideTopic.SAFETY, GuideReturnTarget.SETTINGS)
        )
        assertEquals(AppRoute.GUIDE, state.route)
        assertEquals("安全须知", state.guideTopic)
        assertEquals(GuideReturnTarget.SETTINGS, state.guideReturnTo)

        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.SETTINGS, state.route)
        assertEquals("about", state.settingsTab)
        assertNull(state.guideTopic)
        assertEquals(GuideReturnTarget.HOME, state.guideReturnTo)

        state = dispatch(state, AppSessionEvent.Back)
        assertEquals(AppRoute.HOME, state.route)
        assertNull(state.settingsTab)
    }

    @Test
    fun physicalConfirmOpensFocusedCardAndBackReturns() {
        var state = dispatch(AppSessionState(), AppSessionEvent.FeatureClick(HomeFeatureId.GUIDE))
        val first = GuideCatalog.focusOrder.first()
        assertEquals(first, state.guideFocus)
        state = dispatch(state, AppSessionEvent.Confirm)
        assertEquals(AppRoute.GUIDE, state.route)
        assertEquals(first, state.guideTopic)
        assertEquals(GuideReturnTarget.HOME, state.guideReturnTo)
        assertEquals(GuideCatalog.backFocusKey, state.guideFocus)

        state = dispatch(state, AppSessionEvent.MoveFocus(SessionDirection.DOWN))
        assertEquals(GuideCatalog.backFocusKey, state.guideFocus)
        state = dispatch(state, AppSessionEvent.Confirm)
        assertEquals(AppRoute.GUIDE, state.route)
        assertNull(state.guideTopic)
    }

    @Test
    fun directoryFocusIncludesBackAndCyclesCards() {
        var state = dispatch(AppSessionState(), AppSessionEvent.FeatureClick(HomeFeatureId.GUIDE))
        val count = GuideCatalog.focusOrder.size + 1
        val seen = mutableSetOf<String>()
        repeat(count) {
            seen += state.guideFocus.orEmpty()
            state = dispatch(state, AppSessionEvent.MoveFocus(SessionDirection.RIGHT))
        }
        assertEquals(count, seen.size)
        assertTrue(GuideCatalog.backFocusKey in seen)
        assertTrue(GuideCatalog.focusOrder.all { it in seen })
    }

    @Test
    fun backLabelsFollowReturnRules() {
        assertEquals("返回首页", GuideCatalog.backLabel(GuideReturnTarget.HOME, directory = true))
        assertEquals("返回首页", GuideCatalog.backLabel(GuideReturnTarget.HOME_SHORTCUT, directory = false))
        assertEquals("返回使用引导", GuideCatalog.backLabel(GuideReturnTarget.HOME, directory = false))
        assertEquals("返回设置", GuideCatalog.backLabel(GuideReturnTarget.SETTINGS, directory = false))
        assertFalse(GuideCatalog.articles(GuideTopic.SAFETY).isNotEmpty())
    }
}
