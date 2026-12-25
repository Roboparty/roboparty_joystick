// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import com.gamepad.controller.domain.model.TakeoverStatus
import com.gamepad.controller.presentation.components.rp.RpBanner
import com.gamepad.controller.presentation.components.rp.RpBannerLevel
import com.gamepad.controller.presentation.theme.RpColors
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

/** 接管请求/结果横幅（Android 与桌面共享同一套文案与交互）。 */
@Composable
fun TakeoverRequestBanner(
    request: TakeoverRequest,
    onReject: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(RpColors.Raise)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = "接管控制权请求",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = RpColors.WarnFg
            )
            Text(
                text = "${request.displayName} 请求接管；确认后释放当前控制权，拒绝则继续操控",
                fontSize = 12.sp,
                color = RpColors.TextSecondary
            )
        }
        TextButton(onClick = onReject) {
            Text("拒绝", fontSize = 13.sp, color = RpColors.TextSecondary)
        }
        TextButton(onClick = onAccept) {
            Text("确认让出", fontSize = 13.sp, color = RpColors.BrandText)
        }
    }
}

@Composable
fun TakeoverOutcomeBanner(
    outcome: TakeoverOutcome,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val retryable = outcome.status in setOf(
        TakeoverStatus.WAITING,
        TakeoverStatus.REJECTED,
        TakeoverStatus.EXPIRED,
        TakeoverStatus.SUPERSEDED,
        TakeoverStatus.CANCELLED
    )
    val level = if (outcome.status in setOf(
            TakeoverStatus.ACCEPTED,
            TakeoverStatus.RELEASED
        )
    ) {
        RpBannerLevel.INFO
    } else {
        RpBannerLevel.WARN
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        RpBanner(
            text = outcome.displayMessage,
            level = level,
            fontSizeSp = 13f
        )
        if (retryable) {
            TextButton(onClick = onRetry) {
                Text("重试", color = RpColors.BrandText, fontSize = 13.sp)
            }
        }
    }
}
