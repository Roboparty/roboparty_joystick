// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillState

/**
 * 技能播放状态展示模型。
 *
 * 所有进度都来自机器人遥控快照 [SkillState.playbackProgress]（0..1），
 * 不使用本地定时器估算，也不展示机器人当前不提供的剩余时间/总时长。
 */
data class SkillPlaybackUi(
    val activeSkillId: String = "",
    val activeName: String = "",
    val selectedSkillId: String = "",
    val selectedName: String = "",
    val progressPercent: Int = 0,
    val completed: Boolean = false,
    val playing: Boolean = false,
    val activeLabel: String = "当前动作：无",
    val selectedLabel: String = "预选动作：无",
    val statusText: String = "当前无动作",
    val executableSkillIds: Set<String> = emptySet()
)

object SkillStateMapper {

    fun map(state: SkillState?): SkillPlaybackUi {
        if (state == null) return SkillPlaybackUi()

        val activeId = state.activeSkill
        val selectedId = state.selectedSkill
        val activeName = SkillCatalogMapper.displayName(activeId)
        val selectedName = SkillCatalogMapper.displayName(selectedId)
        val progress = state.playbackProgress.let { value ->
            if (value.isNaN()) 0f else value.coerceIn(0f, 1f)
        }
        val hasActive = activeId.isNotBlank()
        val completed = hasActive && progress >= 1f
        val playing = hasActive && !completed
        val percent = when {
            completed -> 100
            hasActive -> (progress * 100f).toInt()
            else -> 0
        }
        val statusText = when {
            completed -> "已完成（保持末帧） · $percent%"
            playing -> "播放中 $percent%"
            else -> "当前无动作"
        }
        return SkillPlaybackUi(
            activeSkillId = activeId,
            activeName = activeName,
            selectedSkillId = selectedId,
            selectedName = selectedName,
            progressPercent = percent,
            completed = completed,
            playing = playing,
            activeLabel = "当前动作：${activeName.ifBlank { "无" }}",
            selectedLabel = "预选动作：${selectedName.ifBlank { "无" }}",
            statusText = statusText,
            executableSkillIds = state.executableSkillsList.toSet()
        )
    }
}
