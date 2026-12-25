// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import android.content.Context
import com.gamepad.controller.platform.SharedPreferencesKeyValueStorage

/** Android 侧绑定存储工厂：沿用 SharedPreferences 文件与键名，核心逻辑在共享 RobotBindingStore。 */
fun RobotBindingStore(context: Context): RobotBindingStore =
    RobotBindingStore(
        KeyValueRobotBindingStorage(
            SharedPreferencesKeyValueStorage(context.applicationContext, RobotBindingStore.PREFS_NAME)
        )
    )
