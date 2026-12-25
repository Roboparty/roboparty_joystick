// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.stage

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.gamepad.controller.presentation.theme.RpLayoutMetrics
import com.gamepad.controller.presentation.ui.UiTestAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import kotlin.math.roundToInt

/** 桌面窗口当前舞台追踪器（每个窗口独立）；由 Main.kt 注入。 */
val LocalDesktopStageTracker = compositionLocalOf<DesktopStageTracker?> { null }

private val StageBackground = Color(0xFF0A0E16)
private fun nowMs(): Long = System.nanoTime() / 1_000_000L

/** Compose 侧的离屏帧回读：定时拷贝最新 RGBA 并转为 ImageBitmap，同时推进原生节拍/状态。 */
@Composable
private fun DesktopStageFrames(
    stage: DesktopRobotStage,
    modifier: Modifier = Modifier
) {
    val pixelBytes = remember(stage) { ByteArray(stage.pixelWidth * stage.pixelHeight * 4) }
    var bitmap by remember(stage) { mutableStateOf<ImageBitmap?>(null) }
    var lastSeq by remember(stage) { mutableStateOf(0L) }
    LaunchedEffect(stage) {
        var nextTickNs = 0L
        var lastPeriodNs = 0L
        while (isActive) {
            delay(16)
            val cfg = stage.config.value
            val frameTimeNs = System.nanoTime()
            // 复用共享时间分频策略：控制页 30fps / 首页按需渲染，避免固定 90/120fps 过绘。
            val decision = StageQualityPolicy.nextPacingTick(
                frameTimeNanos = frameTimeNs,
                nextTickNs = nextTickNs,
                lastPeriodNs = lastPeriodNs,
                targetFps = cfg.targetFps,
                refreshHz = 60.0
            )
            nextTickNs = decision.nextTickNs
            lastPeriodNs = decision.periodNs
            if (decision.sendTick) stage.requestVsyncTick()
            stage.refreshStats()
            val seq = stage.frameSeq()
            if (seq > lastSeq) {
                val n = runCatching { stage.copyFrame(pixelBytes) }.getOrDefault(0)
                if (n == pixelBytes.size) {
                    val info = ImageInfo(
                        stage.pixelWidth,
                        stage.pixelHeight,
                        ColorType.RGBA_8888,
                        ColorAlphaType.PREMUL
                    )
                    runCatching {
                        SkiaImage.makeRaster(info, pixelBytes.copyOf(), stage.pixelWidth * 4)
                            .toComposeImageBitmap()
                    }.onSuccess { image ->
                        bitmap = image
                        lastSeq = seq
                    }
                }
            }
        }
    }
    Box(modifier = modifier.background(StageBackground)) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )
        }
    }
}

private fun maxWidthDpToPx(maxWidth: Dp, density: Float): Float =
    (maxWidth.value * density).coerceAtLeast(1f)

/** 对齐到 32px 网格，避免窗口初始布局的几像素抖动反复重建离屏 renderer。 */
private fun quantizeStageHeight(heightPx: Int): Int =
    ((heightPx.coerceAtLeast(16) + 16) / 32) * 32

/**
 * 桌面首页/发现/确认/配对背景舞台：离屏渲染真实机器人，支持鼠标拖拽旋转、
 * 滚轮缩放、双击回正；同时注册无坐标语义动作 `home.stage.*` 供 UI 自动化验证。
 */
@Composable
fun HomeRobotStage(
    assetDir: String,
    detailMode: Boolean,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    centerRequest: Int = 0,
    onViewChanged: (StageView) -> Unit = {},
    rightStickX: Float = 0f,
    rightStickY: Float = 0f
) {
    val params = remember { resolveDesktopStageParams() }
    BoxWithConstraints(modifier = modifier.background(StageBackground)) {
        val density = LocalDensity.current.density
        val pixelWidth = params.homeMaxWidthPx
        val pixelHeight = quantizeStageHeight(
            computeDesktopStageHeightPx(pixelWidth, maxWidth.value, maxHeight.value)
        )
        val stageConfig = remember(pixelHeight, params) { buildDesktopStageConfig(StageScene.HOME, params) }
        val stage = remember(assetDir, pixelWidth, pixelHeight) {
            DesktopRobotStage(assetDir = assetDir, pixelWidth = pixelWidth, pixelHeight = pixelHeight)
        }
        val tracker = LocalDesktopStageTracker.current
        DisposableEffect(stage, stageConfig) {
            stage.configure(stageConfig)
            stage.attach()
            tracker?.register(stage)
            onDispose {
                tracker?.unregister(stage)
                stage.release()
            }
        }
        val currentOnViewChanged by rememberUpdatedState(onViewChanged)
        var viewSummary by remember(stage) { mutableStateOf(StageView()) }
        val controller = remember(stage, density) {
            HomeStageController(stage, density) { view ->
                viewSummary = view
                currentOnViewChanged(view)
            }
        }
        val scope = rememberCoroutineScope()
        fun startResetAnimation() {
            scope.launch {
                while (controller.isResetAnimating) {
                    delay(16)
                    if (!controller.advanceReset(nowMs())) break
                }
            }
        }
        LaunchedEffect(stage, pixelWidth, pixelHeight) {
            controller.updateWidth(maxWidthDpToPx(maxWidth, density))
            controller.syncView(nowMs())
        }
        LaunchedEffect(detailMode) {
            controller.setDetailMode(detailMode, nowMs())
        }
        var lastCenterRequest by remember(stage) { mutableStateOf(0) }
        LaunchedEffect(centerRequest) {
            if (centerRequest != lastCenterRequest) {
                lastCenterRequest = centerRequest
                controller.centerView(nowMs())
                startResetAnimation()
            }
        }
        LaunchedEffect(controller, rightStickX, rightStickY) {
            if (rightStickX == 0f && rightStickY == 0f) return@LaunchedEffect
            var last = nowMs()
            while (isActive) {
                delay(16)
                val now = nowMs()
                val moving = controller.onRightStick(rightStickX, rightStickY, (now - last).toFloat(), now)
                last = now
                if (!moving) break
            }
        }
        val interactive = !detailMode
        UiTestAction(
            id = "home.stage.view",
            text = String.format(
                java.util.Locale.US,
                "yaw=%.3f pitch=%.3f zoom=%.3f",
                viewSummary.yaw,
                viewSummary.pitch,
                viewSummary.zoom
            ),
            onAction = {}
        )
        UiTestAction(
            id = "home.stage.rotate.left",
            enabled = interactive,
            text = "旋转视角左",
            onAction = { controller.nudge(-0.35, 0.0, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.rotate.right",
            enabled = interactive,
            text = "旋转视角右",
            onAction = { controller.nudge(0.35, 0.0, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.rotate.up",
            enabled = interactive,
            text = "旋转视角上",
            onAction = { controller.nudge(0.0, -0.10, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.rotate.down",
            enabled = interactive,
            text = "旋转视角下",
            onAction = { controller.nudge(0.0, 0.10, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.zoom.in",
            enabled = interactive,
            text = "放大视角",
            onAction = { controller.zoomBy(1.15, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.zoom.out",
            enabled = interactive,
            text = "缩小视角",
            onAction = { controller.zoomBy(1.0 / 1.15, nowMs()) }
        )
        UiTestAction(
            id = "home.stage.reset",
            text = "回正视角",
            onAction = {
                val t = nowMs()
                controller.centerView(t)
                controller.advanceReset(t + HomeStageController.RESET_DURATION_MS + 10L)
            }
        )
        DesktopStageFrames(
            stage = stage,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controller) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id.value.toInt()
                        controller.onDown(StagePointer(pointerId, down.position.x, down.position.y), nowMs())
                        down.consume()
                        var lastPosition = down.position
                        var upChange: PointerInputChange? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                if (event.changes.none { it.pressed }) break
                                continue
                            }
                            lastPosition = change.position
                            if (change.pressed) {
                                val positions = event.changes.map {
                                    StagePointer(it.id.value.toInt(), it.position.x, it.position.y)
                                }
                                controller.onMove(positions, nowMs())
                                event.changes.forEach { it.consume() }
                            } else {
                                upChange = change
                                break
                            }
                        }
                        if (upChange != null) {
                            val reset = controller.onUp(
                                StagePointer(pointerId, lastPosition.x, lastPosition.y),
                                nowMs()
                            )
                            if (reset) startResetAnimation()
                        }
                    }
                }
                .pointerInput(controller) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Scroll) {
                                val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (delta != 0f) {
                                    val factor = if (delta > 0f) 0.9 else 1.1
                                    if (controller.zoomBy(factor, nowMs())) {
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    }
                }
        )
    }
}

/** 桌面控制页舞台：接收共享控制工作台的 drive/sceneState，驱动原生步态与路线。 */
@Composable
fun ControlRobotStage(
    assetDir: String,
    sceneState: StageSceneState,
    metrics: RpLayoutMetrics,
    modifier: Modifier = Modifier,
    drive: () -> StageDrive = { StageDrive.ZERO }
) {
    val params = remember { resolveDesktopStageParams() }
    BoxWithConstraints(modifier = modifier.background(StageBackground)) {
        val pixelWidth = params.controlMaxWidthPx
        val pixelHeight = quantizeStageHeight(
            computeDesktopStageHeightPx(pixelWidth, maxWidth.value, maxHeight.value)
        )
        val stageConfig = remember(pixelHeight, params) { buildDesktopStageConfig(StageScene.CONTROL, params) }
        val stage = remember(assetDir, pixelWidth, pixelHeight) {
            DesktopRobotStage(assetDir = assetDir, pixelWidth = pixelWidth, pixelHeight = pixelHeight)
        }
        val tracker = LocalDesktopStageTracker.current
        DisposableEffect(stage, stageConfig) {
            stage.configure(stageConfig)
            stage.attach()
            tracker?.register(stage)
            onDispose {
                tracker?.unregister(stage)
                stage.release()
            }
        }
        val currentDrive by rememberUpdatedState(drive)
        LaunchedEffect(stage, sceneState) {
            stage.setSceneState(sceneState)
        }
        LaunchedEffect(stage) {
            snapshotFlow { currentDrive() }
                .distinctUntilChanged()
                .collect { d -> stage.setControlDrive(d.x, d.y, d.yaw) }
        }
        // 首次挂载即同步当前 drive，避免 snapshotFlow 初始值遗漏。
        LaunchedEffect(stage, sceneState) {
            val d = currentDrive()
            stage.setControlDrive(d.x, d.y, d.yaw)
        }
        DesktopStageFrames(stage = stage, modifier = Modifier.fillMaxSize())
    }
}
