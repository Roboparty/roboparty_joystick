// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.settings.DeveloperModeStore
import com.gamepad.controller.platform.AppClock
import kotlinx.coroutines.flow.StateFlow

/** 一次「关于应用 → 当前版本」点击后的共享结果与提示文案。 */
data class DeveloperTapFeedback(
    val result: DeveloperTapResult,
    val toast: String? = null,
    val warning: Boolean = false
)

/**
 * 开发者模式共享状态与交互逻辑：
 * 连续点击当前版本 10 次解锁，状态写入平台存储；Android 与桌面共用同一套规则。
 */
class DeveloperModeController(
    private val store: DeveloperModeStore,
    private val clock: AppClock
) {
    private val gesture = DeveloperUnlockGesture()

    val enabledFlow: StateFlow<Boolean> = store.enabledFlow
    val showVirtualDebugFlow: StateFlow<Boolean> = store.showVirtualDebugFlow

    val enabled: Boolean get() = store.enabled
    val showVirtualDebug: Boolean get() = store.showVirtualDebug

    fun onAboutVersionTap(): DeveloperTapFeedback {
        val result = gesture.registerTap(
            nowMs = clock.uptimeMs(),
            alreadyUnlocked = store.enabled
        )
        return when (result) {
            DeveloperTapResult.AlreadyUnlocked -> DeveloperTapFeedback(
                result = result,
                toast = TOAST_ALREADY_UNLOCKED
            )
            DeveloperTapResult.Unlocked -> {
                store.enabled = true
                DeveloperTapFeedback(
                    result = result,
                    toast = TOAST_UNLOCKED
                )
            }
            is DeveloperTapResult.Progress -> DeveloperTapFeedback(
                result = result,
                toast = if (result.showHint) {
                    "再点击 ${result.remaining} 次进入开发者模式"
                } else {
                    null
                }
            )
        }
    }

    fun onAboutVersionLeft() {
        gesture.reset()
    }

    fun setEnabled(enabled: Boolean) {
        store.enabled = enabled
    }

    fun setShowVirtualDebug(enabled: Boolean) {
        store.showVirtualDebug = enabled
    }

    /** 关闭开发者模式或离开相关页面时清空连续点击进度。 */
    fun resetGesture() {
        gesture.reset()
    }

    companion object {
        const val TOAST_UNLOCKED = "开发者模式已开启"
        const val TOAST_ALREADY_UNLOCKED = "开发者模式已开启"
    }
}
