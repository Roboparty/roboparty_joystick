// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.domain.model.AppRoute
import com.gamepad.controller.domain.model.AppSessionState
import com.gamepad.controller.domain.model.GuideArticle
import com.gamepad.controller.domain.model.GuideCatalog
import com.gamepad.controller.domain.model.GuideDocCard
import com.gamepad.controller.domain.model.GuideGroupItem
import com.gamepad.controller.domain.model.GuideTopic
import com.gamepad.controller.domain.model.TerminalType
import com.gamepad.controller.presentation.components.rp.RpKeycap
import com.gamepad.controller.presentation.components.rp.RpKeycapHint
import com.gamepad.controller.presentation.components.rp.RpPageBackButton
import com.gamepad.controller.presentation.components.rp.rpCenteredTextStyle
import com.gamepad.controller.presentation.theme.RpColors
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction

/**
 * GUIDE 使用引导目录 / 主题阅读页 / 安全须知阅读页（GUIDE 与首页安全须知入口共用）。
 *
 * 页面结构与文案取自 RP UX/UI V0.1 原型：目录 4 组 8 项，主题页编号 article，
 * 安全须知页三张文档卡；返回目标由 [AppSessionState.guideReturnTo] 决定。
 */
@Composable
fun GuideRoute(
    session: AppSessionState,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit,
    onTopicClick: (GuideTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val safetyRoute = session.route == AppRoute.SAFETY
    val topic = if (safetyRoute) GuideTopic.SAFETY else GuideCatalog.resolve(session.guideTopic)
    val isDirectory = topic == null
    val contentFocused = !session.subpageNavFocused
    // 返回按钮固定显示 B 键帽但不再是可聚焦/可选中的目标。
    val backFocused = false
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RpColors.Canvas)
    ) {
        GuideHeader(
            title = topic?.title ?: GuideCatalog.DIRECTORY_TITLE,
            subtitle = GuideCatalog.subtitle(topic),
            backLabel = GuideCatalog.backLabel(session.guideReturnTo, isDirectory || safetyRoute),
            backFocused = backFocused,
            metrics = metrics,
            onBack = onBack
        )
        when {
            isDirectory -> GuideDirectory(
                session = session,
                metrics = metrics,
                contentFocused = contentFocused,
                onTopicClick = onTopicClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = (metrics.contentPaddingDp * 1.6f).dp,
                        end = (metrics.contentPaddingDp * 1.6f).dp,
                        top = (metrics.contentPaddingDp * 1.1f).dp,
                        bottom = (metrics.contentPaddingDp * 3.2f).dp
                    )
            )
            topic == GuideTopic.SAFETY -> GuideSafetyView(
                docs = GuideCatalog.safetyDocs,
                metrics = metrics,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = (metrics.contentPaddingDp * 1.6f).dp,
                        end = (metrics.contentPaddingDp * 1.6f).dp,
                        top = (metrics.contentPaddingDp * 1.1f).dp,
                        bottom = (metrics.contentPaddingDp * 3.2f).dp
                    )
            )
            else -> GuideArticlesView(
                articles = topic?.let { GuideCatalog.articles(it) }.orEmpty(),
                metrics = metrics,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = (metrics.contentPaddingDp * 1.6f).dp,
                        end = (metrics.contentPaddingDp * 1.6f).dp,
                        top = (metrics.contentPaddingDp * 1.1f).dp,
                        bottom = (metrics.contentPaddingDp * 3.2f).dp
                    )
            )
        }
    }
}

@Composable
private fun GuideHeader(
    title: String,
    subtitle: String,
    backLabel: String,
    backFocused: Boolean,
    metrics: RpLayoutMetrics,
    onBack: () -> Unit
) {
    UiTestAction(id = "guide.back", text = backLabel, onAction = onBack)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(RpColors.Sidebar)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.9f).dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 0.7f).dp
                )
        ) {
            RpPageBackButton(
                onClick = onBack,
                metrics = metrics,
                contentDescription = backLabel,
                focused = backFocused
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = RpColors.TextPrimary,
                    fontSize = (metrics.titleSp + 2f * metrics.scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = RpColors.TextSecondary,
                    fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RpColors.Line)
        )
    }
}

@Composable
private fun GuideDirectory(
    session: AppSessionState,
    metrics: RpLayoutMetrics,
    contentFocused: Boolean,
    onTopicClick: (GuideTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val twoColumns = maxWidth >= 560.dp
        val rows = if (twoColumns) {
            GuideCatalog.directoryGroups.chunked(2)
        } else {
            GuideCatalog.directoryGroups.map { listOf(it) }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.85f).dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            rows.forEach { rowGroups ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((metrics.contentPaddingDp * 0.85f).dp),
                    verticalAlignment = Alignment.Top
                ) {
                    rowGroups.forEach { group ->
                        GuideGroupCard(
                            group = group,
                            focusedKey = if (contentFocused) session.guideFocus else null,
                            metrics = metrics,
                            onTopicClick = onTopicClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (twoColumns && rowGroups.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height((metrics.contentPaddingDp * 0.4f).dp))
        }
    }
}

@Composable
private fun GuideGroupCard(
    group: GuideGroupItem,
    focusedKey: String?,
    metrics: RpLayoutMetrics,
    onTopicClick: (GuideTopic) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.15f).dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(RpColors.Surface)
            .border(1.dp, RpColors.Line, shape)
    ) {
        Text(
            text = group.group.title,
            color = RpColors.TextSecondary,
            fontSize = (metrics.smallSp + 1f * metrics.scale).sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(
                start = (metrics.contentPaddingDp * 1.1f).dp,
                end = (metrics.contentPaddingDp * 1.1f).dp,
                top = (metrics.smallSp * 0.8f).dp,
                bottom = (metrics.smallSp * 0.35f).dp
            )
        )
        group.topics.forEachIndexed { index, topic ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (metrics.contentPaddingDp * 2.9f).dp)
                        .height(1.dp)
                        .background(RpColors.Line)
                )
            }
            GuideCardRow(
                topic = topic,
                focused = focusedKey == topic.storageKey,
                metrics = metrics,
                onClick = { onTopicClick(topic) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideCardRow(
    topic: GuideTopic,
    focused: Boolean,
    metrics: RpLayoutMetrics,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 0.65f).dp)
    UiTestAction(
        id = "guide.topic.${topic.storageKey}",
        text = topic.title,
        onAction = onClick
    )
    val bringIntoView = remember(topic) { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused) bringIntoView.bringIntoView()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.8f).dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = (metrics.contentPaddingDp * 0.35f).dp, vertical = 2.dp)
            .bringIntoViewRequester(bringIntoView)
            .clip(shape)
            .background(if (focused) NavFocusedBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(
                horizontal = (metrics.contentPaddingDp * 0.75f).dp,
                vertical = (metrics.contentPaddingDp * 0.55f).dp
            )
    ) {
        Icon(
            imageVector = topic.icon(),
            contentDescription = null,
            tint = RpColors.TextSecondary,
            modifier = Modifier.size((metrics.iconSizeDp * 1.15f).dp)
        )
        Text(
            text = topic.title,
            color = RpColors.TextPrimary,
            fontSize = (metrics.baseSp + 1.5f * metrics.scale).sp,
            lineHeight = (metrics.baseSp + 2f * metrics.scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = rpCenteredTextStyle(),
            modifier = Modifier.weight(1f)
        )
        if (metrics.hasGamepad) {
            RpKeycapHint(label = "A", metrics = metrics, highlighted = focused)
        } else {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = if (focused) RpColors.TextPrimary else RpColors.TextMuted,
                modifier = Modifier.size(metrics.iconSizeDp.dp)
            )
        }
    }
}

@Composable
private fun GuideArticlesView(
    articles: List<GuideArticle>,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.15f).dp)
    Column(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.3f).dp,
                    vertical = (metrics.contentPaddingDp * 0.35f).dp
                )
        ) {
            articles.forEachIndexed { index, article ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(RpColors.Line)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.9f).dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = (metrics.contentPaddingDp * 1.05f).dp)
                ) {
                    Text(
                        text = (index + 1).toString().padStart(2, '0'),
                        color = RpColors.BrandText,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.width((metrics.baseSp * 2.3f).dp)
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.35f).dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = article.title,
                            color = RpColors.TextPrimary,
                            fontSize = (metrics.baseSp + 2f * metrics.scale).sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = article.body,
                            color = RpColors.TextSoft,
                            fontSize = (metrics.smallSp + 2f * metrics.scale).sp,
                            lineHeight = ((metrics.smallSp + 2f) * 1.55f).sp
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height((metrics.contentPaddingDp * 0.5f).dp))
    }
}

@Composable
private fun GuideSafetyView(
    docs: List<GuideDocCard>,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((metrics.cornerRadiusDp * 1.15f).dp)
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(RpColors.Surface)
                .padding(
                    horizontal = (metrics.contentPaddingDp * 1.5f).dp,
                    vertical = (metrics.contentPaddingDp * 0.35f).dp
                )
        ) {
            docs.forEachIndexed { index, doc ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(RpColors.Line)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy((metrics.smallSp * 0.45f).dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = (metrics.contentPaddingDp * 1.1f).dp)
                ) {
                    Text(
                        text = doc.title,
                        color = RpColors.TextPrimary,
                        fontSize = (metrics.baseSp + 3f * metrics.scale).sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = doc.body,
                        color = RpColors.TextSoft,
                        fontSize = (metrics.smallSp + 2.5f * metrics.scale).sp,
                        lineHeight = ((metrics.smallSp + 2.5f) * 1.55f).sp
                    )
                }
            }
        }
    }
}

private fun GuideTopic.icon(): ImageVector = when (this) {
    GuideTopic.QUICKSTART -> Icons.Filled.RocketLaunch
    GuideTopic.CONNECT -> Icons.Filled.Link
    GuideTopic.STARTUP -> Icons.Filled.Power
    GuideTopic.HANDHELD -> Icons.Filled.SportsEsports
    GuideTopic.JOYSTICK -> Icons.Filled.Explore
    GuideTopic.SAFETY -> Icons.Filled.Shield
    GuideTopic.SHUTDOWN -> Icons.Filled.LinkOff
    GuideTopic.FAQ -> Icons.AutoMirrored.Filled.HelpOutline
}
