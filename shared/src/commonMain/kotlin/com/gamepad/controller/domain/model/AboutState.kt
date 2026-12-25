// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout

/** 「关于设备」页的一次读取结果；公开信息与完整信息分开保存。 */
data class AboutState(
    val isLoading: Boolean = false,
    val publicAbout: PublicAbout? = null,
    val fullAbout: FullAbout? = null,
    /** 完整信息来自带 Bearer token 与 TLS pin 的 /api/about。 */
    val verified: Boolean = false,
    val error: String? = null,
    val warning: String? = null,
    val appVersion: String = "",
    val connectionMode: String = "",
    val fetchedAtMs: Long = 0L
)
