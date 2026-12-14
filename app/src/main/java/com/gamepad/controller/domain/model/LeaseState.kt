// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * 控制租约现状。
 *
 * 除了 [HELD]，其余状态都只是「当前发不了控制帧」：会话还在，遥测照收，
 * 不能当成连接故障去重连。
 */
enum class LeaseState {
    /** 还没申请，或自己释放/急停后清空。 */
    IDLE,

    /** 持有控制权。 */
    HELD,

    /** 服务端回 busy：别的控制端拿着，等它让出。 */
    BUSY,

    /** 曾经持有，被服务端回收（released / expired）。 */
    LOST,
}
