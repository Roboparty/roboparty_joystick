// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PairTiming(
    @SerialName("prepareS") val prepareS: Double = 3.0,
    @SerialName("onS") val onS: Double = 1.5,
    @SerialName("gapS") val gapS: Double = 0.5,
    @SerialName("count") val count: Int = 4
)
