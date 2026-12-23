// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.SkillActionPhase
import com.gamepad.controller.domain.model.SkillCategory
import com.gamepad.controller.domain.model.SkillCatalogMapper
import com.gamepad.controller.domain.model.SkillExecutionPolicy
import com.gamepad.controller.domain.model.SkillItem
import com.gamepad.controller.domain.model.SkillStateMapper
import com.gamepad.controller.domain.model.SkillUiState
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillState

/**
 * 技能库面板 — 屏幕下半部分，保留表情/动作/才艺三标签页。
 *
 * 数据来自 rp_server 按 `skill-direct-v1` 推送的真实 motion 目录与裁剪后的
 * 技能状态；点击卡片先弹统一安全确认（映射预留高动态滑动确认），确认后走
 * 高层 execute_skill，活动期间（播放中或完成保持末帧）锁定普通操控与其他技能，
 * 通过明确的“返回/退出”发 abort_skill 并等待状态快照清空。
 */
@Composable
fun SkillLibraryPanel(
    catalog: SkillCatalog?,
    state: SkillState?,
    skillUi: SkillUiState,
    supported: Boolean,
    onBack: () -> Unit,
    onSkillClick: (SkillItem) -> Unit,
    onConfirmSkill: () -> Unit,
    onCancelConfirm: () -> Unit,
    onAbortSkill: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTabIndex by remember { mutableStateOf(1) }

    val tabs = listOf(SkillCategory.EXPRESSION, SkillCategory.ACTION, SkillCategory.TALENT)
    val items = remember(catalog) { SkillCatalogMapper.map(catalog) }
    val playback = remember(state) { SkillStateMapper.map(state) }
    val selectedCategory = tabs[selectedTabIndex.coerceIn(tabs.indices)]
    val aborting = skillUi.phase == SkillActionPhase.ABORTING ||
        skillUi.phase == SkillActionPhase.AWAITING_CLEAR
    val showAbort = SkillExecutionPolicy.isLocked(state) || aborting
    val abortDisabledReason = if (aborting) null
        else SkillExecutionPolicy.abortDisabledReason(state)
    val staleMessage = SkillExecutionPolicy.staleMessage(state)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(400.dp)
            .padding(horizontal = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .shadow(4.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier
                        .clickable(onClick = onBack)
                        .padding(4.dp),
                    tint = Color(0xFF666666)
                )
                Text(
                    text = "技能库",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1A1A2E)
                )
                Spacer(modifier = Modifier.weight(1f))
                if (showAbort) {
                    TextButton(
                        onClick = onAbortSkill,
                        enabled = !aborting && abortDisabledReason == null
                    ) {
                        Text(if (aborting) "正在返回…" else "返回/退出")
                    }
                }
            }

            // 当前动作/预选动作与真实进度：进度只来自机器人快照，不展示时长。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = playback.activeLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1A1A2E)
                    )
                    Text(
                        text = playback.statusText,
                        fontSize = 13.sp,
                        color = if (playback.completed) Color(0xFF2D7FF9) else Color(0xFF666666)
                    )
                }
                Text(
                    text = playback.selectedLabel,
                    fontSize = 12.sp,
                    color = Color(0xFF666666)
                )
                if (playback.activeSkillId.isNotBlank()) {
                    LinearProgressIndicator(
                        progress = { playback.progressPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Color(0xFF2D7FF9),
                        trackColor = Color(0xFFE0E0E0)
                    )
                }
                if (skillUi.locked) {
                    Text(
                        text = "动作执行中或已完成保持末帧：普通操控与其他技能已锁定，请先返回/退出",
                        fontSize = 12.sp,
                        color = Color(0xFFB8561A)
                    )
                }
                if (staleMessage != null) {
                    Text(
                        text = staleMessage,
                        fontSize = 12.sp,
                        color = Color(0xFFD93025)
                    )
                }
                abortDisabledReason?.takeIf {
                    aborting.not() && showAbort && staleMessage == null
                }?.let { reason ->
                    Text(
                        text = reason,
                        fontSize = 12.sp,
                        color = Color(0xFF666666)
                    )
                }
                skillUi.message?.let { message ->
                    Text(
                        text = message,
                        fontSize = 12.sp,
                        color = if (skillUi.errorCode != null) Color(0xFFD93025) else Color(0xFF2D7FF9)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFFF5F5F5))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = index == selectedTabIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (isSelected) Brush.linearGradient(
                                    colors = listOf(Color(0xFF2D7FF9), Color(0xFF6C5CE7))
                                ) else Brush.linearGradient(
                                    colors = listOf(Color.Transparent, Color.Transparent)
                                )
                            )
                            .clickable { selectedTabIndex = index },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) Color.White else Color(0xFF1A1A2E)
                        )
                    }
                }
            }

            if (!supported) {
                SkillEmptyState(
                    category = selectedCategory,
                    text = "当前机器人不支持技能库（需要 skill-direct-v1）"
                )
            } else {
                val categoryItems = remember(items, selectedCategory) {
                    SkillCatalogMapper.itemsFor(items, selectedCategory)
                }
                when {
                    catalog == null -> SkillEmptyState(
                        category = selectedCategory,
                        text = "正在获取技能目录…"
                    )
                    categoryItems.isEmpty() -> SkillEmptyState(
                        category = selectedCategory,
                        text = "暂无${selectedCategory.label}技能"
                    )
                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(categoryItems, key = { it.id }) { item ->
                            val disabledReason = if (skillUi.busy) {
                                "正在处理技能请求…"
                            } else {
                                SkillExecutionPolicy.disabledReason(state, item.id)
                            }
                            val enabled = disabledReason == null
                            SkillCard(
                                item = item,
                                enabled = enabled,
                                disabledReason = disabledReason,
                                onClick = { onSkillClick(item) }
                            )
                        }
                    }
                }
            }
        }
    }

    skillUi.confirmingSkill?.let { item ->
        SkillConfirmDialog(
            item = item,
            onConfirm = onConfirmSkill,
            onCancel = onCancelConfirm
        )
    }
}

@Composable
private fun SkillConfirmDialog(
    item: SkillItem,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    var slideValue by remember(item.id) { mutableStateOf(0f) }
    val needsSlide = item.requireSlideConfirm
    val canConfirm = !needsSlide || slideValue >= 0.95f
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("确认执行技能") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(SkillExecutionPolicy.confirmMessage(item.name))
                if (needsSlide) {
                    Text(
                        text = "高动态动作需滑动确认：请向右滑动到末尾",
                        fontSize = 12.sp,
                        color = Color(0xFFB8561A)
                    )
                    Slider(
                        value = slideValue,
                        onValueChange = { slideValue = it },
                        valueRange = 0f..1f
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = canConfirm) {
                Text("确认执行")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun SkillEmptyState(category: SkillCategory, text: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = when (category) {
                SkillCategory.EXPRESSION -> Icons.Filled.Mood
                SkillCategory.TALENT -> Icons.Filled.MusicNote
                SkillCategory.ACTION -> Icons.Filled.Handshake
            },
            contentDescription = null,
            modifier = Modifier.width(48.dp),
            tint = Color(0xFFCCCCCC)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            color = Color(0xFF999999)
        )
    }
}

@Composable
private fun SkillCard(
    item: SkillItem,
    enabled: Boolean,
    disabledReason: String?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (enabled) {
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF2D7FF9), Color(0xFF6C5CE7))
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(Color(0xFFB8B8C2), Color(0xFF9A9AA8))
                    )
                }
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = item.name,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
        if (item.description.isNotBlank()) {
            Text(
                text = item.description,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.85f)
            )
        }
        if (!enabled && disabledReason != null) {
            Text(
                text = disabledReason,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.9f)
            )
        }
    }
}
