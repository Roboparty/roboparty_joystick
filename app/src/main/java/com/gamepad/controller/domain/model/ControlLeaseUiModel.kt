// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/**
 * 主界面控制权提示。
 *
 * HELD 不再常驻“正在操控机器人”，IDLE 不再常驻“未持有控制权”，
 * 自动重取租约过程中的 LOST 也不提示；只有确实被其他控制端占用才提醒。
 */
enum class ControlLeaseBanner {
    NONE,
    BUSY_BY_OTHER
}

/** 设置 → 网络里的控制权切换动作。 */
enum class ControlLeaseAction {
    RELEASE,
    REQUEST
}

/** 控制权切换入口的展示文案与可用状态。 */
data class ControlLeaseActionUi(
    val action: ControlLeaseAction,
    val label: String,
    val description: String,
    val enabled: Boolean
)

/**
 * 控制权展示与设置入口的纯规则（不依赖 Compose，便于单测）。
 */
object ControlLeaseUiPolicy {

    const val RELEASE_LABEL = "释放控制权"
    const val REQUEST_LABEL = "重新获取控制权"
    const val BUSY_BY_OTHER_MESSAGE =
        "控制权被其他控制端占用，请先在上一个掌机上释放控制权后再重试"

    private const val RELEASE_DESCRIPTION =
        "释放控制权后仍保持与机器人的连接和遥测/状态接收，但不再发送控制指令、不会自动抢回；其他掌机可立即获取控制权。"
    private const val REQUEST_DESCRIPTION =
        "当前未持有控制权；重新获取将再次申请控制租约，保持现有连接不变。"
    private const val DISCONNECTED_DESCRIPTION =
        "未连接机器人；连接后可在本页释放或重新获取控制权。"

    /**
     * 主界面只提示被其他控制端占用；物理手柄占用时租约也是 busy，
     * 但那由手柄提示表达，不再显示“其他控制端”。
     */
    fun mainBanner(leaseState: LeaseState, appBlocked: Boolean): ControlLeaseBanner =
        if (leaseState == LeaseState.BUSY && !appBlocked) {
            ControlLeaseBanner.BUSY_BY_OTHER
        } else {
            ControlLeaseBanner.NONE
        }

    /**
     * 设置页控制权按钮：当前持有控制权时可释放；未持有（包括刚释放后的
     * IDLE、被占用、自动重取中的 LOST）时显示重新获取。
     */
    fun action(leaseState: LeaseState, connected: Boolean): ControlLeaseActionUi = when {
        !connected -> ControlLeaseActionUi(
            action = ControlLeaseAction.REQUEST,
            label = REQUEST_LABEL,
            description = DISCONNECTED_DESCRIPTION,
            enabled = false
        )
        leaseState == LeaseState.HELD -> ControlLeaseActionUi(
            action = ControlLeaseAction.RELEASE,
            label = RELEASE_LABEL,
            description = RELEASE_DESCRIPTION,
            enabled = true
        )
        else -> ControlLeaseActionUi(
            action = ControlLeaseAction.REQUEST,
            label = REQUEST_LABEL,
            description = REQUEST_DESCRIPTION,
            enabled = true
        )
    }
}
