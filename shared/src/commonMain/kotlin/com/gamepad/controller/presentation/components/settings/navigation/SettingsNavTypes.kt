// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.components.settings.navigation

/** 设置页导航方向。 */
enum class NavDirection { UP, DOWN, LEFT, RIGHT }

/** 手势解析后交给导航控制器的语义事件。 */
sealed interface NavGestureEvent {
    data class Direction(val direction: NavDirection) : NavGestureEvent
    data object Confirm : NavGestureEvent
    data object Back : NavGestureEvent
    data object PreviousTab : NavGestureEvent
    data object NextTab : NavGestureEvent
    data object Estop : NavGestureEvent
}
