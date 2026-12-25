// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.PairTiming
import com.gamepad.controller.data.auth.PairingColors
import com.gamepad.controller.data.auth.PairingUseCase
import com.gamepad.controller.data.auth.colorFlashStatus
import com.gamepad.controller.data.virtual.VirtualMethods
import com.gamepad.controller.data.virtual.VirtualRobotProfile
import com.gamepad.controller.data.virtual.VirtualTargets
import com.gamepad.controller.presentation.components.settings.CodePairingStage
import com.gamepad.controller.presentation.components.settings.CodePairingState
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import com.gamepad.controller.presentation.components.settings.ColorPairingState
import com.gamepad.controller.presentation.pairing.PairingPageState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class VirtualPairingLampTest {

    private val profile = VirtualRobotProfile(
        id = "1",
        name = "客厅",
        pairingMethod = VirtualMethods.COLOR,
        pairingColors = listOf("red", "red", "blue", "green"),
        pairingCode = "123456",
        pairingSessionId = "s1"
    )
    private val host = VirtualTargets.host(profile.id)
    private val target = PairingTarget("虚拟 · 客厅", host, 9000, virtual = true)
    private val timing = PairTiming(prepareS = 3.0, onS = 1.5, gapS = 0.5, count = 4)
    private val session = PairingUseCase.Session("s1", "color", 0L, 3600, timing)

    private fun colorPage(
        stage: ColorPairingStage = ColorPairingStage.SELECTING,
        startedAt: Long? = 1_000L
    ) = PairingPageState(
        mode = PairingPageMode.COLOR,
        target = target,
        colorSupported = true,
        color = ColorPairingState(
            stage = stage,
            session = if (stage == ColorPairingStage.SELECTING) session else null,
            flashStartedAtMs = startedAt,
            flashTiming = timing
        )
    )

    @Test
    fun `color lamp follows shared schedule and uses prompt colors`() {
        val page = colorPage()
        val prepare = VirtualPairingLampPolicy.build(page, profile, nowMs = 1_000L)!!
        assertEquals("color", prepare.method)
        assertEquals(profile.pairingColors, prepare.colors)
        assertEquals("虚拟 · 客厅", prepare.displayName)
        assertNull(prepare.litColor)
        assertNull(prepare.litCaption)

        // prepare 3s 后第 1 次亮红（相邻同色也按索引取色）。
        val first = VirtualPairingLampPolicy.build(page, profile, nowMs = 4_000L)!!
        assertEquals("red", first.litColor)
        assertEquals("红", first.litColorLabel)
        assertEquals("当前亮灯：红", first.litCaption)
        assertEquals(0, first.position().index)

        // 间隔 0.5s 熄灯。
        val gap = VirtualPairingLampPolicy.build(page, profile, nowMs = 5_500L)!!
        assertNull(gap.litColor)
        assertNull(gap.litCaption)

        val second = VirtualPairingLampPolicy.build(page, profile, nowMs = 6_000L)!!
        assertEquals("red", second.litColor)
        assertEquals(1, second.position().index)

        val third = VirtualPairingLampPolicy.build(page, profile, nowMs = 8_000L)!!
        assertEquals("blue", third.litColor)

        // 完成后停在 DONE，不自动循环、不亮灯。
        val done = VirtualPairingLampPolicy.build(page, profile, nowMs = 60_000L)!!
        assertNull(done.litColor)
    }

    @Test
    fun `replay resets flash start and prompt refresh updates lamp content`() {
        val page = colorPage(startedAt = 1_000L)
        val before = VirtualPairingLampPolicy.build(page, profile, nowMs = 1_000L + 3_500L)!!
        assertEquals("red", before.litColor)

        // 重新闪灯：开始时间重置后先回到准备阶段。
        val replayed = VirtualPairingLampPolicy.build(page.copy(
            color = page.color.copy(flashStartedAtMs = 5_000L)
        ), profile, nowMs = 5_500L)!!
        assertNull(replayed.litColor)

        // 开发者页刷新提示后（同一虚拟机器人提示数据源）灯窗取新序列。
        val refreshed = profile.copy(pairingColors = listOf("yellow", "green", "red", "blue"))
        val updated = VirtualPairingLampPolicy.build(page, refreshed, nowMs = 4_000L)!!
        assertEquals("yellow", updated.litColor)
    }

    @Test
    fun `color invalid retry keeps lamp visible while success cancel and switch close or update`() {
        val invalidRetry = colorPage(
            stage = ColorPairingStage.SELECTING,
            startedAt = 1_000L
        ).copy(color = ColorPairingState(
            stage = ColorPairingStage.SELECTING,
            session = session,
            errorCode = "PAIR_COLOR_INVALID",
            flashStartedAtMs = 1_000L,
            flashTiming = timing
        ))
        assertNotNull(VirtualPairingLampPolicy.build(invalidRetry, profile, nowMs = 4_000L))

        // 成功、终止错误、取消/返回空闲后灯窗关闭。
        val success = colorPage(stage = ColorPairingStage.SUCCESS, startedAt = null)
        assertNull(VirtualPairingLampPolicy.build(success, profile, nowMs = 4_000L))
        val error = colorPage(stage = ColorPairingStage.ERROR, startedAt = null)
        assertNull(VirtualPairingLampPolicy.build(error, profile, nowMs = 4_000L))
        assertNull(VirtualPairingLampPolicy.build(PairingPageState(), profile, nowMs = 4_000L))
        // 非虚拟目标不弹桌面灯窗。
        val real = colorPage().copy(target = target.copy(virtual = false))
        assertNull(VirtualPairingLampPolicy.build(real, profile, nowMs = 4_000L))
    }

    @Test
    fun `switching to code shows prompt code and immediately hides old color lamp`() {
        val codePage = PairingPageState(
            mode = PairingPageMode.CODE,
            target = target,
            colorSupported = true,
            code = CodePairingState(
                stage = CodePairingStage.ENTERING,
                session = session.copy(method = "code"),
                deadlineMs = 10_000L
            )
        )
        val codeLamp = VirtualPairingLampPolicy.build(
            codePage,
            profile.copy(pairingMethod = VirtualMethods.CODE),
            nowMs = 4_000L
        )!!
        assertEquals("code", codeLamp.method)
        assertEquals("123456", codeLamp.code)
        assertNull(codeLamp.litColor)

        val success = codePage.copy(code = codePage.code.copy(stage = CodePairingStage.SUCCESS))
        assertNull(VirtualPairingLampPolicy.build(success, profile, nowMs = 4_000L))
    }

    @Test
    fun `color flash status helper is shared and deterministic`() {
        assertEquals("准备闪灯… 2 秒", colorFlashStatus(timing, 1_000L, 2_000L, ""))
        assertEquals("机器人灯板第 1/4 次闪灯", colorFlashStatus(timing, 1_000L, 4_000L, ""))
        assertEquals("颜色间隔…", colorFlashStatus(timing, 1_000L, 5_500L, ""))
        assertEquals("闪灯完成，请按顺序选择颜色", colorFlashStatus(timing, 1_000L, 60_000L, ""))
        assertEquals(PairingColors.ROUNDS, profile.pairingColors.size)
    }
}
