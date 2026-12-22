// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import roboparty.v1.Status.Notice
import roboparty.v1.Status.NoticeSeverity

private const val TRANSIENT_NOTICE_MS = 6_000L

/**
 * 顶部提示条：显示一条机器人通知。
 *
 * 非粘性通知 6 秒后自动消失，也可以点 × 或点整条划掉；粘性通知只能等服务端
 * 条件解除，所以不给关闭入口。
 */
@Composable
fun NoticeBanner(
    notice: Notice,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val seq = notice.seq
    if (!notice.sticky) {
        LaunchedEffect(seq) {
            delay(TRANSIENT_NOTICE_MS)
            onDismiss(seq)
        }
    }
    StatusBanner(
        text = notice.text.ifBlank { notice.code },
        severity = notice.severity,
        modifier = modifier,
        onDismiss = if (notice.sticky) null else ({ onDismiss(seq) })
    )
}

/**
 * 提示条本体：按严重级别上色，[onDismiss] 为 null 表示这条不能关。
 */
@Composable
fun StatusBanner(
    text: String,
    severity: NoticeSeverity,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val (background, foreground) = when (severity) {
        NoticeSeverity.NOTICE_SEVERITY_ERROR -> Color(0xFFFFEBEE) to Color(0xFFEF4444)
        NoticeSeverity.NOTICE_SEVERITY_WARNING -> Color(0xFFFFF8E1) to Color(0xFFB45309)
        else -> Color(0xFFF0F4FF) to Color(0xFF1A1A2E)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .padding(top = 8.dp)
            .then(if (actionLabel != null) Modifier.widthIn(max = 380.dp) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .then(
                if (onDismiss != null) Modifier.clickable { onDismiss() } else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = foreground,
            maxLines = if (actionLabel != null) 3 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = foreground,
                modifier = Modifier
                    .clickable { onAction() }
                    .padding(horizontal = 4.dp)
            )
        }
        if (onDismiss != null) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "关闭提示",
                tint = foreground,
                modifier = Modifier
                    .size(14.dp)
                    .clickable { onDismiss() }
            )
        }
    }
}
