// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * 当前界面是否有文本输入框获得焦点。
 *
 * 桌面键盘适配器用它避免把输入框里的字母/方向键抢成手柄按键；Android 也提供
 * 同一追踪器以保持共享 UI 行为一致。
 */
class TextInputFocusTracker {
    private var activeKey: Any? = null

    val isFocused: Boolean get() = activeKey != null

    fun onFocusChanged(key: Any, focused: Boolean) {
        if (focused) {
            activeKey = key
        } else if (activeKey === key) {
            activeKey = null
        }
    }

    fun clear() {
        activeKey = null
    }
}

val LocalTextInputFocus = compositionLocalOf { TextInputFocusTracker() }
