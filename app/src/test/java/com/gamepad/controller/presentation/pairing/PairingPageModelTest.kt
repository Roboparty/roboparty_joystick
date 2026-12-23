// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.pairing

import com.gamepad.controller.domain.model.PairingEntryPolicy
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingPageModelTest {

    @Test
    fun `entry method falls back to code without color capability`() {
        assertTrue(PairingEntryPolicy.colorSupported(listOf("pair-code-v1", "pair-color-v1")))
        assertFalse(PairingEntryPolicy.colorSupported(listOf("pair-code-v1")))
        assertEquals(PairingMethod.COLOR, PairingEntryPolicy.initialMethod(true))
        assertEquals(PairingMethod.CODE, PairingEntryPolicy.initialMethod(false))
        assertTrue(PairingEntryPolicy.fallbackToCode("PAIR_METHOD_UNSUPPORTED"))
        assertTrue(PairingEntryPolicy.fallbackToCode("PAIR_COLOR_UNAVAILABLE"))
        assertFalse(PairingEntryPolicy.fallbackToCode("PAIR_BLOCKED"))
    }

    @Test
    fun `occupied codes map to reason page without takeover or retry`() {
        assertTrue(PairingEntryPolicy.isOccupiedCode("PAIR_BUSY_CONTROLLING"))
        assertTrue(PairingEntryPolicy.isOccupiedCode("PAIR_SESSION_ACTIVE"))
        assertTrue(PairingEntryPolicy.isOccupiedCode("CONTROL_BUSY"))
        assertFalse(PairingEntryPolicy.isOccupiedCode("PAIR_CODE_INVALID"))
        assertTrue(PairingEntryPolicy.isBusyCode("PAIR_BUSY"))
        assertFalse(PairingEntryPolicy.isOccupiedCode("PAIR_BUSY"))

        val controlling = PairingEntryPolicy.occupiedInfo(
            "PAIR_BUSY_CONTROLLING",
            "robo-ap"
        )!!
        assertEquals("robo-ap", controlling.targetName)
        assertTrue(controlling.reason.contains("释放控制权"))
        assertTrue(controlling.reason.contains("超时"))

        val trustedBusy = PairingEntryPolicy.occupiedInfo("CONTROL_BUSY", "robo-ap")!!
        assertTrue(trustedBusy.reason.contains("释放控制权"))
        val pairing = PairingEntryPolicy.occupiedInfo("PAIR_SESSION_ACTIVE", "robo-ap")!!
        assertTrue(pairing.reason.contains("配对"))
        assertNull(PairingEntryPolicy.occupiedInfo("PAIR_BLOCKED", "robo-ap"))
    }

    @Test
    fun `local pairing busy gets a specific no-retry state`() {
        val busy = PairingModalFactory.errorModal(
            method = PairingMethod.COLOR,
            errorCode = "PAIR_BUSY",
            message = "已有配对任务正在进行，请稍后再试",
            colorSupported = true
        )!!
        assertEquals("配对正在进行中", busy.title)
        assertTrue(busy.message.contains("已有配对任务正在进行"))
        assertEquals("返回设备列表", busy.primaryLabel)
        assertEquals(PairingModalAction.RETURN_LIST, busy.primaryAction)
        assertNull(busy.secondaryLabel)

        val controlBusy = PairingModalFactory.errorModal(
            method = PairingMethod.CODE,
            errorCode = "CONTROL_BUSY",
            message = "上一个掌机正在操控，请先在上一个掌机上释放控制权后再连接",
            colorSupported = false
        )!!
        assertEquals("设备已被占用", controlBusy.title)
        assertEquals(PairingModalAction.RETURN_LIST, controlBusy.primaryAction)
        assertNull(controlBusy.secondaryLabel)
    }

    @Test
    fun `blocked modal shows two hour ban and only return action with truthful alert copy`() {
        val modal = PairingModalFactory.errorModal(
            method = PairingMethod.CODE,
            errorCode = "PAIR_BLOCKED",
            message = "配对失败: 该设备公钥已被禁止配对，封禁剩余时间 2小时0分0秒 (PAIR_BLOCKED)",
            colorSupported = false,
            remainingSeconds = 7200
        )!!
        assertEquals("已禁止配对", modal.title)
        assertTrue(modal.message.contains("2小时0分0秒"))
        assertTrue(modal.message.contains("已记录本次封禁的安全告警"))
        assertFalse(modal.message.contains("下次连接设备"))
        assertEquals("返回设备列表", modal.primaryLabel)
        assertEquals(PairingModalAction.RETURN_LIST, modal.primaryAction)
        assertNull(modal.secondaryLabel)
    }

    @Test
    fun `timeout mismatch and color mismatch actions follow safe recovery`() {
        val timeoutColor = PairingModalFactory.errorModal(
            method = PairingMethod.COLOR,
            errorCode = "PAIR_TIMEOUT",
            message = "配对超时，机器人灯板已恢复默认灯色，请重新发起配对",
            colorSupported = true
        )!!
        assertEquals("配对已超时", timeoutColor.title)
        assertEquals("重新闪灯", timeoutColor.primaryLabel)
        assertEquals(PairingModalAction.RETRY, timeoutColor.primaryAction)
        assertEquals("返回设备列表", timeoutColor.secondaryLabel)
        assertEquals(PairingModalAction.RETURN_LIST, timeoutColor.secondaryAction)

        val timeoutCode = PairingModalFactory.errorModal(
            method = PairingMethod.CODE,
            errorCode = "PAIR_TIMEOUT",
            message = "配对超时",
            colorSupported = false
        )!!
        assertEquals("重新获取配对码", timeoutCode.primaryLabel)

        val mismatch = PairingModalFactory.errorModal(
            method = PairingMethod.CODE,
            errorCode = "PAIR_SESSION_MISMATCH",
            message = "配对会话与当前设备不匹配，请重新发起配对",
            colorSupported = false
        )!!
        assertEquals("配对会话不匹配", mismatch.title)
        assertTrue(mismatch.message.contains("重新发起配对"))
        assertEquals(PairingModalAction.RETRY, mismatch.primaryAction)
        assertEquals(PairingModalAction.RETURN_LIST, mismatch.secondaryAction)

        val colorInvalid = PairingModalFactory.errorModal(
            method = PairingMethod.COLOR,
            errorCode = "PAIR_COLOR_INVALID",
            message = "颜色序列错误，剩余 2 次尝试",
            colorSupported = true
        )!!
        assertEquals("配对颜色顺序不一致", colorInvalid.title)
        assertEquals("重新闪灯", colorInvalid.primaryLabel)
        assertEquals(PairingModalAction.REFRESH_REPLAY, colorInvalid.primaryAction)
        assertEquals("取消配对", colorInvalid.secondaryLabel)
        assertEquals(PairingModalAction.RETURN_LIST, colorInvalid.secondaryAction)

        // 6 位码输错保持页面内重试，不弹模态。
        assertNull(
            PairingModalFactory.errorModal(
                method = PairingMethod.CODE,
                errorCode = "PAIR_CODE_INVALID",
                message = "配对码错误，剩余 4 次尝试",
                colorSupported = false
            )
        )
    }

    @Test
    fun `unsupported color offers code fallback while success completes and connects`() {
        val unsupported = PairingModalFactory.errorModal(
            method = PairingMethod.COLOR,
            errorCode = "PAIR_METHOD_UNSUPPORTED",
            message = "机器人不支持该配对方式",
            colorSupported = false
        )!!
        assertEquals("该机器人不支持灯色配对", unsupported.title)
        assertEquals("使用 6 位配对码", unsupported.primaryLabel)
        assertEquals(PairingModalAction.SWITCH_CODE, unsupported.primaryAction)
        assertEquals(PairingModalAction.RETURN_LIST, unsupported.secondaryAction)

        val success = PairingModalFactory.successModal(PairingMethod.CODE, null)
        assertEquals("配对成功", success.title)
        assertEquals("完成并连接", success.primaryLabel)
        assertEquals(PairingModalAction.COMPLETE_CONNECT, success.primaryAction)
        assertNull(success.secondaryLabel)
    }

    @Test
    fun `raw pairing errors are cleaned for user facing text`() {
        assertEquals(
            "配对码错误，请检查后重试，剩余 5 次尝试",
            cleanPairingMessage("配对失败: 配对码错误，请检查后重试，剩余 5 次尝试 (PAIR_CODE_INVALID)")
        )
        assertEquals(
            "该设备公钥已被禁止配对，封禁剩余时间 2小时0分0秒",
            cleanPairingMessage("配对失败: 该设备公钥已被禁止配对，封禁剩余时间 2小时0分0秒 (PAIR_BLOCKED)")
        )
        assertNull(cleanPairingMessage("   "))
    }

    @Test
    fun `page state exposes active flow metadata for color and code`() {
        val colorPage = PairingPageState(
            mode = PairingPageMode.COLOR,
            target = PairingTarget("robo-ap", "192.168.50.1", 9000),
            colorSupported = true
        )
        assertEquals(PairingMethod.COLOR, colorPage.activeMethod)
        assertTrue(colorPage.isFlowVisible)

        val occupiedPage = PairingPageState(
            mode = PairingPageMode.OCCUPIED,
            target = PairingTarget("robo-ap", "192.168.50.1", 9000),
            occupied = PairingEntryPolicy.occupiedInfo("PAIR_BUSY_CONTROLLING", "robo-ap")
        )
        assertTrue(occupiedPage.isFlowVisible)
        assertNull(occupiedPage.activeMethod)
        assertNotNull(occupiedPage.occupied)
        val idle = PairingPageState()
        assertFalse(idle.isFlowVisible)
        assertEquals(PairingPageMode.IDLE, idle.mode)
    }
}
