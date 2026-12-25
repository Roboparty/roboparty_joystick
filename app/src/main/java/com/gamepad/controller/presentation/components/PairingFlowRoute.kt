// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.gamepad.controller.presentation.RobotControlViewModel
import com.gamepad.controller.presentation.stage.HomeRobotStage
import com.gamepad.controller.presentation.stage.RobotStage
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.stage.AndroidRobotStage

/**
 * Android 配对流程页路由：共享 [com.gamepad.controller.presentation.components.PairingFlowPage]
 * 渲染 ViewModel 持有的共享 [com.gamepad.controller.presentation.pairing.PairingPageController] 状态，
 * 背景复用首页机器人舞台。
 */
@Composable
fun PairingFlowRoute(
    viewModel: RobotControlViewModel,
    metrics: RpLayoutMetrics,
    stage: AndroidRobotStage,
    modifier: Modifier = Modifier
) {
    val page by viewModel.pairingPage.collectAsState()
    val background: @Composable () -> Unit = {
        HomeRobotStage(
            stage = stage,
            detailMode = false,
            metrics = metrics,
            modifier = Modifier.fillMaxSize()
        )
    }
    PairingFlowPage(
        page = page,
        controller = viewModel.pairingPageController,
        metrics = metrics,
        background = background,
        modifier = modifier
    )
}
