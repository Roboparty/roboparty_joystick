// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkWifi
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsVoice
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.domain.model.AboutState
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.OtaState
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.presentation.components.settings.AboutSettings
import com.gamepad.controller.presentation.components.settings.AuthPasswordSettings
import com.gamepad.controller.presentation.components.settings.MotionSettings
import com.gamepad.controller.presentation.components.settings.NetworkSettings
import com.gamepad.controller.presentation.components.settings.OtaSettings
import com.gamepad.controller.presentation.components.settings.ScreenSettings
import com.gamepad.controller.presentation.components.settings.VoiceSettings
import com.gamepad.controller.presentation.components.settings.VolumeSettings
import com.gamepad.controller.presentation.components.settings.navigation.LocalSettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.NavDirection
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavController
import com.gamepad.controller.presentation.components.settings.navigation.SettingsNavGesture
import com.gamepad.controller.presentation.components.settings.navigation.SettingsPane
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 设置导航项
 */
private data class SettingsNavItem(
    val icon: ImageVector,
    val label: String
)

private val SETTINGS_NAV_ITEMS = listOf(
    SettingsNavItem(Icons.Filled.NetworkWifi, "网络"),
    SettingsNavItem(Icons.Filled.Key, "授权与绑定"),
    SettingsNavItem(Icons.Filled.Speed, "运动"),
    SettingsNavItem(Icons.Filled.Brightness6, "屏幕"),
    SettingsNavItem(Icons.Filled.SettingsVoice, "语音"),
    SettingsNavItem(Icons.AutoMirrored.Filled.VolumeUp, "音量"),
    SettingsNavItem(Icons.Filled.Info, "关于"),
    SettingsNavItem(Icons.Filled.SystemUpdate, "OTA更新"),
    SettingsNavItem(Icons.Filled.Refresh, "还原")
)

/**
 * 设置面板 — 屏幕下半部分，左右双卡片布局
 *
 * 左侧窄卡片：标题 + 功能导航列表（触屏/方向键可滚动）
 * 右侧宽卡片：对应功能的具体设置内容
 *
 * 打开期间通过 [onSettingsModalActiveChanged] 告知 ViewModel 屏蔽机器人控制输入，
 * 物理摇杆/十字键/A/B 只用于设置页导航（A+B 急停除外）。
 */
@Composable
fun SettingsPanel(
    onBack: () -> Unit,
    isEstopping: Boolean = false,
    estopStatus: com.gamepad.controller.domain.model.EstopStatus = com.gamepad.controller.domain.model.EstopStatus.IDLE,
    onEstopChanged: (Boolean) -> Unit,
    serverHost: String = "10.43.21.32",
    serverPort: Int = 9000,
    onServerConfigChanged: (host: String, port: Int) -> Unit = { _, _ -> },
    connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    leaseState: LeaseState = LeaseState.IDLE,
    onReleaseControl: () -> Unit = {},
    onRequestControl: () -> Unit = {},
    aboutState: AboutState = AboutState(),
    onRefreshAbout: () -> Unit = {},
    initialNavIndex: Int = 0,
    onOpenSafety: () -> Unit = {},
    otaState: OtaState = OtaState(),
    onCheckOtaUpdate: () -> Unit = {},
    onDownloadOta: () -> Unit = {},
    onInstallOta: () -> Unit = {},
    screenOffTimeoutMs: Long = SystemScreenTimeout.DEFAULT_SCREEN_OFF_TIMEOUT_MS.toLong(),
    screenTimeoutWritable: Boolean = true,
    onScreenOffTimeoutChanged: (Long) -> Unit = {},
    settingsInputEvents: SharedFlow<RawInput>? = null,
    onSettingsModalActiveChanged: (Boolean) -> Unit = {},
    onEstop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val navController = remember { SettingsNavController() }
    val gesture = remember { SettingsNavGesture() }
    val scope = rememberCoroutineScope()
    val measurementScrollState = rememberScrollState()
    val contentScroll = remember { Animatable(0f) }
    val sidebarScroll = remember { Animatable(0f) }
    // 右侧内容延迟到左侧选中稳定后再切换，避免左边移动时同时加载右侧真实数据导致卡顿。
    var displayedNavIndex by remember { mutableIntStateOf(navController.selectedNavIndex) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var contentHeightPx by remember { mutableIntStateOf(0) }
    var sidebarViewportHeightPx by remember { mutableIntStateOf(0) }
    val viewportHolder = remember { ViewportHolder() }
    var initialTabApplied by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onSettingsModalActiveChanged(true)
        onDispose { onSettingsModalActiveChanged(false) }
    }

    SideEffect {
        navController.navItemCount = SETTINGS_NAV_ITEMS.size
        if (!initialTabApplied) {
            initialTabApplied = true
            if (initialNavIndex in 0 until SETTINGS_NAV_ITEMS.size) {
                navController.selectNav(initialNavIndex)
                displayedNavIndex = navController.selectedNavIndex
            }
        }
        navController.onClosePanel = onBack
        navController.onEstop = onEstop
        navController.onScrollContent = scroll@{ direction ->
            val viewportHeight = viewportHeightPx.toFloat()
            if (viewportHeight <= 0f) return@scroll
            val maxScroll = (contentHeightPx - viewportHeightPx).coerceAtLeast(0).toFloat()
            val step = (viewportHeight * 0.5f).coerceAtLeast(1f)
            val current = contentScroll.value
            val rawTarget = when (direction) {
                NavDirection.DOWN -> current + step
                NavDirection.UP -> current - step
                else -> current
            }
            val target = rawTarget.coerceIn(0f, maxScroll)
            if (abs(target - current) >= 1f) {
                scope.launch {
                    contentScroll.animateTo(
                        target,
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                    )
                }
            }
        }
    }

    LaunchedEffect(settingsInputEvents) {
        settingsInputEvents?.collect { input ->
            val now = SystemClock.uptimeMillis()
            val events = when {
                input.isButtonEvent && input.button != null ->
                    gesture.onButton(input.button, input.isActionDown, now)
                input.isAxisEvent -> gesture.onAxes(input.axes, now)
                else -> emptyList()
            }
            events.forEach(navController::handle)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(50L)
            gesture.tick(SystemClock.uptimeMillis()).forEach(navController::handle)
        }
    }

    // 从左侧进入右侧时立即展示当前分类（不等左边动画）。
    LaunchedEffect(navController.pane) {
        if (navController.pane == SettingsPane.CONTENT) {
            displayedNavIndex = navController.selectedNavIndex
        }
    }
    LaunchedEffect(displayedNavIndex) {
        contentScroll.snapTo(0f)
    }


    CompositionLocalProvider(LocalSettingsNavController provides navController) {
        FocusValidator(navController)
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(400.dp)
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ---- 左侧窄卡片：导航 ----
            Column(
                modifier = Modifier
                    .width(184.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .graphicsLayer()
                    .padding(16.dp)
            ) {
                // 标题行 + 返回按钮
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
                        text = "设置",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A1A2E)
                    )
                }

                // 导航列表（可触摸滚动 + 方向键自动滚动 + 蓝框滑动）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 12.dp)
                        .onSizeChanged { sidebarViewportHeightPx = it.height }
                ) {
                    val density = LocalDensity.current
                    val rowCount = SETTINGS_NAV_ITEMS.size
                    val pitchPx = with(density) { (SIDEBAR_ROW_HEIGHT + SIDEBAR_ROW_SPACING).toPx() }
                    val rowHeightPx = with(density) { SIDEBAR_ROW_HEIGHT.toPx() }
                    val viewportHeightPx = sidebarViewportHeightPx.toFloat()
                    val viewportHeightDp = with(density) { sidebarViewportHeightPx.toDp() }
                    val totalHeightPx = rowHeightPx * rowCount +
                        with(density) { SIDEBAR_ROW_SPACING.toPx() } * (rowCount - 1)
                    val maxScrollPx = (totalHeightPx - viewportHeightPx).coerceAtLeast(0f)
                    val totalHeightDp = SIDEBAR_ROW_HEIGHT * rowCount +
                        SIDEBAR_ROW_SPACING * (rowCount - 1)
                    val itemShape = RoundedCornerShape(8.dp)
                    val highlightOffset = remember { Animatable(0f) }
                    var labelSelectedIndex by remember { mutableIntStateOf(navController.selectedNavIndex) }

                    // 用 snapshotFlow 在协程里读选中索引，左侧移动不触发任何重组；
                    // 蓝框平移与列表滚动都只更新 graphicsLayer 变换。
                    LaunchedEffect(viewportHeightPx, maxScrollPx) {
                        if (viewportHeightPx <= 0f) return@LaunchedEffect
                        snapshotFlow { navController.selectedNavIndex }.collectLatest { index ->
                            val itemTop = index * pitchPx
                            val itemBottom = itemTop + rowHeightPx
                            coroutineScope {
                                launch {
                                    val targetHighlight = index * pitchPx
                                    if (abs(targetHighlight - highlightOffset.value) >= 0.5f) {
                                        highlightOffset.animateTo(
                                            targetValue = targetHighlight,
                                            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                                        )
                                    }
                                }
                                launch {
                                    val current = sidebarScroll.value
                                    val target = when {
                                        itemTop < current -> itemTop
                                        itemBottom > current + viewportHeightPx ->
                                            itemBottom - viewportHeightPx
                                        else -> current
                                    }.coerceIn(0f, maxScrollPx)
                                    if (abs(target - current) >= 1f) {
                                        sidebarScroll.animateTo(
                                            target,
                                            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                                        )
                                    }
                                }
                            }
                            labelSelectedIndex = index
                            // 左侧动画稳定后再展示右侧内容
                            if (navController.selectedNavIndex == index) {
                                displayedNavIndex = index
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .pointerInput(maxScrollPx) {
                                detectVerticalDragGestures { change, dragAmount ->
                                    change.consume()
                                    scope.launch {
                                        val next = (sidebarScroll.value - dragAmount)
                                            .coerceIn(0f, maxScrollPx)
                                        sidebarScroll.snapTo(next)
                                    }
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(measurementScrollState, enabled = false)
                        ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(totalHeightDp)
                                .padding(end = 6.dp)
                                .graphicsLayer { translationY = -sidebarScroll.value }
                        ) {
                            // 选中背景/蓝框作为独立图层移动，不随选中项消失重建
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(SIDEBAR_ROW_HEIGHT)
                                    .graphicsLayer { translationY = highlightOffset.value }
                                    .clip(itemShape)
                                    .background(Color(0xFFF0F4FF))
                                    .then(
                                        if (navController.pane == SettingsPane.SIDEBAR) {
                                            Modifier.border(2.dp, Color(0xFF2D7FF9), itemShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                            )
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(SIDEBAR_ROW_SPACING)
                            ) {
                                SETTINGS_NAV_ITEMS.forEachIndexed { index, item ->
                                    val isSelected = index == labelSelectedIndex
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(SIDEBAR_ROW_HEIGHT)
                                            .clickable { navController.focusSidebarFromTap(index) }
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = item.label,
                                            modifier = Modifier.width(18.dp),
                                            tint = if (isSelected) Color(0xFF2D7FF9) else Color(0xFF666666)
                                        )
                                        Text(
                                            text = item.label,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelected) Color(0xFF2D7FF9) else Color(0xFF1A1A2E),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                        }

                        // 细滚动条：内容超出视野时显示；偏移只改图层变换
                        if (totalHeightPx > viewportHeightPx && viewportHeightPx > 0f) {
                            val thumbHeight = (viewportHeightDp * (viewportHeightPx / totalHeightPx))
                                .coerceAtLeast(20.dp)
                            val thumbRangePx = with(density) {
                                (viewportHeightDp - thumbHeight).toPx().coerceAtLeast(0f)
                            }
                            val maxScrollSafe = maxScrollPx.coerceAtLeast(1f)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .width(3.dp)
                                    .height(viewportHeightDp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0x11000000))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(thumbHeight)
                                        .graphicsLayer {
                                            val fraction = (sidebarScroll.value / maxScrollSafe)
                                                .coerceIn(0f, 1f)
                                            translationY = thumbRangePx * fraction
                                        }
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color(0x55000000))
                                )
                            }
                        }
                    }
                }

                // 游戏式按键提示（调整态会切换提示）
                SettingsHint(navController)
            }

            // ---- 右侧宽卡片：内容 ----
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .graphicsLayer()
                    .padding(24.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .onSizeChanged { viewportHeightPx = it.height }
                        .onGloballyPositioned { coordinates ->
                            val bounds = coordinates.boundsInWindow()
                            viewportHolder.bounds = bounds
                            navController.setViewport(bounds)
                        }
                        .pointerInput(contentHeightPx, viewportHeightPx) {
                            detectVerticalDragGestures { change, dragAmount ->
                                change.consume()
                                val maxScroll = (contentHeightPx - viewportHeightPx)
                                    .coerceAtLeast(0).toFloat()
                                scope.launch {
                                    val next = (contentScroll.value - dragAmount)
                                        .coerceIn(0f, maxScroll)
                                    contentScroll.snapTo(next)
                                }
                            }
                        }
                ) {
                    // 用禁用的 verticalScroll 只为拿到无界高度测量；滚动由 graphicsLayer 平移完成，
                    // 动画期间不重排、不重绘整页内容。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(measurementScrollState, enabled = false)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { contentHeightPx = it.height }
                                .graphicsLayer { translationY = -contentScroll.value }
                        ) {
                    when (displayedNavIndex) {
                        0 -> NetworkSettings(
                            serverHost = serverHost,
                            serverPort = serverPort,
                            onServerConfigChanged = onServerConfigChanged,
                            connected = connectionStatus == ConnectionStatus.CONNECTED,
                            leaseState = leaseState,
                            onReleaseControl = onReleaseControl,
                            onRequestControl = onRequestControl
                        )
                        1 -> AuthPasswordSettings()
                        2 -> MotionSettings(
                            isEstopping = isEstopping,
                            estopStatus = estopStatus,
                            onEstopChanged = onEstopChanged
                        )
                        3 -> ScreenSettings(
                            timeoutMs = screenOffTimeoutMs,
                            writable = screenTimeoutWritable,
                            onTimeoutChanged = onScreenOffTimeoutChanged
                        )
                        4 -> VoiceSettings()
                        5 -> VolumeSettings()
                        6 -> AboutSettings(
                            aboutState = aboutState,
                            connectionStatus = connectionStatus,
                            serverHost = serverHost,
                            serverPort = serverPort,
                            onRefresh = onRefreshAbout,
                            onOpenSafety = onOpenSafety
                        )
                        7 -> OtaSettings(
                            otaState = otaState,
                            onCheckUpdate = onCheckOtaUpdate,
                            onDownload = onDownloadOta,
                            onInstall = onInstallOta
                        )
                        8 -> {
                            // 还原 — 空内容（纯展示页：上下滚动页面）
                            Text(
                                text = "还原设置",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF999999)
                            )
                        }
                    }
                        }
                    }
                }
            }
        }
    }
}

private class ViewportHolder {
    var bounds: Rect? = null
}

private val SIDEBAR_ROW_HEIGHT = 40.dp
private val SIDEBAR_ROW_SPACING = 4.dp

@Composable
private fun FocusValidator(navController: SettingsNavController) {
    LaunchedEffect(
        navController.registryVersion,
        navController.pane,
        navController.selectedNavIndex
    ) {
        navController.validateFocus()
    }
}

@Composable
private fun SettingsHint(navController: SettingsNavController) {
    val adjusting = navController.adjustingId != null
    Column {
        Text(
            text = if (adjusting) "左右 调整" else "方向键 导航",
            fontSize = 10.sp,
            color = Color(0xFF999999),
            modifier = Modifier.padding(top = 6.dp)
        )
        Text(
            text = if (adjusting) "A 完成  B 退出" else "A 确认  B 返回",
            fontSize = 10.sp,
            color = Color(0xFF999999),
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
