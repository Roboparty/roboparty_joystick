// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.di.appGraph
import com.gamepad.controller.data.service.GamepadInputManager
import com.gamepad.controller.data.settings.SystemScreenTimeout
import com.gamepad.controller.presentation.components.MainScreen
import com.gamepad.controller.presentation.loadtest.LoadTestController
import com.gamepad.controller.presentation.theme.GamepadControllerTheme
import kotlin.math.abs

/**
 * 主 Activity
 *
 * 职责：
 * - 横屏模式
 * - 分发输入事件到 GamepadInputManager
 * - 管理生命周期（onPause/onResume → Fail-safe）
 * - 熄屏超时：系统设置负责计时，App 只在操作中或常亮档持有 KEEP_SCREEN_ON
 */
class MainActivity : ComponentActivity() {

    private val viewModel: RobotControlViewModel by viewModels {
        applicationContext.appGraph.robotControlViewModelFactory()
    }

    private val gamepadInputManager: GamepadInputManager
        get() = applicationContext.appGraph.gamepadInputManager

    private val systemScreenTimeout: SystemScreenTimeout
        get() = applicationContext.appGraph.systemScreenTimeout

    private val loadTestController: LoadTestController
        get() = applicationContext.appGraph.loadTestController

    private val focusRequester = FocusRequester()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 最近一次用户输入的 uptime，熄屏倒计时从这里开始 */
    private var lastInputUptimeMs = 0L

    /** 当前是否持有 KEEP_SCREEN_ON，避免每次 tick 都重复 add/clear */
    private var keepScreenOn = false

    /** 按在屏幕上的手指数，按住期间不熄屏 */
    private var touchPointers = 0

    private val screenTimeoutTicker = object : Runnable {
        override fun run() {
            updateKeepScreenOn()
            mainHandler.postDelayed(this, SCREEN_TIMEOUT_TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 沉浸式全屏：隐藏系统状态栏和导航栏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        // 有限超时直接写进了系统 SCREEN_OFF_TIMEOUT，由系统计时；
        // 这里只负责操作中不熄屏，以及“关（常亮）”档在前台常亮。
        // TODO(机器人使能状态接入后)：行驶/使能期间应禁止熄屏，目前只按输入。
        setKeepScreenOn(true)

        gamepadInputManager.startListening()

        setContent {
            GamepadControllerTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester)
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            // 用原始 KeyEvent，避免合成 deviceId=0 导致设备名变成 Synthetic。
                            gamepadInputManager.processKeyEvent(keyEvent.nativeKeyEvent)
                        },
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(viewModel = viewModel, loadTest = loadTestController)
                }
            }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        markUserActivity()
        if (gamepadInputManager.processKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        markUserActivity()
        if (gamepadInputManager.processMotionEvent(event)) {
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touchPointers = 1
            MotionEvent.ACTION_POINTER_DOWN -> touchPointers++
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchPointers = 0
            MotionEvent.ACTION_POINTER_UP -> touchPointers = (touchPointers - 1).coerceAtLeast(0)
        }
        markUserActivity()
        return super.dispatchTouchEvent(event)
    }

    override fun onPause() {
        super.onPause()
        viewModel.onPause()
        mainHandler.removeCallbacks(screenTimeoutTicker)
        // 触摸序列可能被系统打断而收不到 UP/CANCEL，不能让计数卡住。
        touchPointers = 0
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
        markUserActivity()
        mainHandler.removeCallbacks(screenTimeoutTicker)
        mainHandler.post(screenTimeoutTicker)
        // 熄屏唤醒后输入焦点可能丢失，重新请求，保证物理按键仍能到达。
        window.decorView.post { runCatching { focusRequester.requestFocus() } }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(screenTimeoutTicker)
        gamepadInputManager.stopListening()
    }

    private fun markUserActivity() {
        lastInputUptimeMs = SystemClock.uptimeMillis()
    }

    private fun updateKeepScreenOn() {
        val now = SystemClock.uptimeMillis()
        val shouldKeepOn = systemScreenTimeout.isAlwaysOn() || isUserActive(now) ||
            loadTestController.state.value.visible
        setKeepScreenOn(shouldKeepOn)
    }

    /** 摇杆偏移或按键/触摸按住都算“正在操作”，此时不熄屏。 */
    private fun isUserActive(now: Long): Boolean {
        if (touchPointers > 0) return true
        // 输入状态以“最近有事件”为准：设备掉线时收不到抬起/回中事件，
        // 否则 pressedButtons / 摇杆值会永久停在最后状态，屏幕就再也不熄了。
        if (now - lastInputUptimeMs >= INPUT_FRESH_MS) return false
        if (viewModel.uiState.value.pressedButtons.isNotEmpty()) return true
        val deadzone = DeviceProfile.DEFAULT_DEADZONE
        val sticks = viewModel.sticks
        return abs(sticks.leftX) > deadzone || abs(sticks.leftY) > deadzone ||
            abs(sticks.rightX) > deadzone || abs(sticks.rightY) > deadzone ||
            sticks.leftTrigger > AxesState.TRIGGER_EPSILON ||
            sticks.rightTrigger > AxesState.TRIGGER_EPSILON
    }

    private fun setKeepScreenOn(on: Boolean) {
        if (keepScreenOn == on) return
        keepScreenOn = on
        if (on) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private companion object {
        const val SCREEN_TIMEOUT_TICK_MS = 500L

        /** 输入状态的有效期：超过这么久没有输入事件，就不再认为它"正在操作"。 */
        const val INPUT_FRESH_MS = 2_000L
    }
}
