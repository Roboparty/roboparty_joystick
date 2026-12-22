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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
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
import com.gamepad.controller.domain.model.SkillCategory
import com.gamepad.controller.domain.model.SkillCatalogMapper
import com.gamepad.controller.domain.model.SkillItem
import com.gamepad.controller.domain.model.SkillStateMapper
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillState

/**
 * 技能库面板 — 屏幕下半部分，保留表情/动作/才艺三标签页。
 *
 * 数据来自 rp_server 按 `skill-direct-v1` 推送的真实 motion 目录，经本地
 * 中文映射渲染；不支持该能力的机器人显示明确不可用提示。执行链路在后续迭代接入。
 */
@Composable
fun SkillLibraryPanel(
    catalog: SkillCatalog?,
    supported: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    state: SkillState? = null
) {
    var selectedTabIndex by remember { mutableStateOf(1) }

    val tabs = listOf(SkillCategory.EXPRESSION, SkillCategory.ACTION, SkillCategory.TALENT)
    val items = remember(catalog) { SkillCatalogMapper.map(catalog) }
    val playback = remember(state) { SkillStateMapper.map(state) }
    val selectedCategory = tabs[selectedTabIndex.coerceIn(tabs.indices)]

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
                            SkillCard(item)
                        }
                    }
                }
            }
        }
    }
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
private fun SkillCard(item: SkillItem) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF2D7FF9), Color(0xFF6C5CE7))
                )
            )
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
    }
}
