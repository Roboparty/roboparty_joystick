// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillState

class SkillStateMapperTest {

    private fun state(
        active: String = "",
        selected: String = "",
        progress: Float = 0f,
        executable: List<String> = emptyList()
    ): SkillState = SkillState.newBuilder()
        .setTimestampMs(1234)
        .setState("inference")
        .setActiveSkill(active)
        .setSelectedSkill(selected)
        .setPlaybackProgress(progress)
        .addAllExecutableSkills(executable)
        .setCanReturn(active.isNotBlank())
        .build()

    @Test
    fun nullStateIsIdle() {
        val ui = SkillStateMapper.map(null)
        assertEquals("当前动作：无", ui.activeLabel)
        assertEquals("预选动作：无", ui.selectedLabel)
        assertEquals("当前无动作", ui.statusText)
        assertEquals(0, ui.progressPercent)
        assertFalse(ui.playing)
        assertFalse(ui.completed)
    }

    @Test
    fun playingStateShowsMappedNamesRealPercentAndNoFakeDuration() {
        val ui = SkillStateMapper.map(
            state(
                active = "wave/motion/wave",
                selected = "dance0/motion/dance0",
                progress = 0.42f,
                executable = listOf("wave/motion/wave", "dance0/motion/dance0")
            )
        )
        assertEquals("wave/motion/wave", ui.activeSkillId)
        assertEquals("挥手", ui.activeName)
        assertEquals("当前动作：挥手", ui.activeLabel)
        assertEquals("舞蹈一", ui.selectedName)
        assertEquals("预选动作：舞蹈一", ui.selectedLabel)
        assertEquals(42, ui.progressPercent)
        assertTrue(ui.playing)
        assertFalse(ui.completed)
        assertEquals("播放中 42%", ui.statusText)
        assertEquals(setOf("wave/motion/wave", "dance0/motion/dance0"), ui.executableSkillIds)
        assertFalse(ui.statusText.contains("剩余"))
        assertFalse(ui.statusText.contains("总时长"))
        assertFalse(ui.activeLabel.contains("剩余"))
    }

    @Test
    fun progressAtOneIsCompletedHoldLastFrameNotPlaying() {
        val ui = SkillStateMapper.map(
            state(active = "dance1/motion/dance1", progress = 1.0f)
        )
        assertEquals("舞蹈二", ui.activeName)
        assertEquals(100, ui.progressPercent)
        assertTrue(ui.completed)
        assertFalse(ui.playing)
        assertTrue(ui.statusText.contains("已完成"))
        assertTrue(ui.statusText.contains("保持末帧"))
        assertTrue(ui.statusText.contains("100%"))
        assertFalse(ui.statusText.contains("播放中"))
        assertFalse(ui.statusText.contains("正在播放"))
    }

    @Test
    fun unknownSkillFallsBackToRawIdAndProgressResetsOnReplay() {
        val unknown = SkillStateMapper.map(
            state(active = "brand_new/motion/brand_new", selected = "reach/motion/reach",
                progress = 0.5f)
        )
        assertEquals("brand_new/motion/brand_new", unknown.activeName)
        assertEquals("当前动作：brand_new/motion/brand_new", unknown.activeLabel)
        assertEquals("伸手", unknown.selectedName)

        // 同一动作重复播放：进度从 1.0 重置回 0，界面同步回播放中。
        val completed = SkillStateMapper.map(
            state(active = "wave/motion/wave", progress = 1.0f)
        )
        val replay = SkillStateMapper.map(
            state(active = "wave/motion/wave", progress = 0.0f)
        )
        assertTrue(completed.completed)
        assertFalse(replay.completed)
        assertTrue(replay.playing)
        assertEquals(0, replay.progressPercent)
        assertEquals("播放中 0%", replay.statusText)
    }

    @Test
    fun resetWithNoActiveSkillRestoresSelectedFirstEntry() {
        val ui = SkillStateMapper.map(
            state(active = "", selected = "getup/motion/getup", progress = 0f)
        )
        assertEquals("当前动作：无", ui.activeLabel)
        assertEquals("预选动作：起身", ui.selectedLabel)
        assertEquals("当前无动作", ui.statusText)
        assertFalse(ui.playing)
        assertFalse(ui.completed)
        assertTrue(ui.executableSkillIds.isEmpty())
    }

    @Test
    fun progressIsClampedForOutOfRangeRobotValues() {
        val over = SkillStateMapper.map(state(active = "wave/motion/wave", progress = 1.5f))
        assertTrue(over.completed)
        assertEquals(100, over.progressPercent)

        val under = SkillStateMapper.map(state(active = "wave/motion/wave", progress = -0.3f))
        assertTrue(under.playing)
        assertEquals(0, under.progressPercent)

        val nan = SkillStateMapper.map(state(active = "wave/motion/wave", progress = Float.NaN))
        assertEquals(0, nan.progressPercent)
        assertTrue(nan.playing)
    }
}
