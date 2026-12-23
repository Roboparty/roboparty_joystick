// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation.pairing

import com.gamepad.controller.data.auth.PairFailureCodes
import com.gamepad.controller.domain.model.PairingEntryPolicy
import com.gamepad.controller.domain.model.PairingMethod
import com.gamepad.controller.domain.model.PairingOccupiedInfo
import com.gamepad.controller.domain.model.PairingPageMode
import com.gamepad.controller.domain.model.PairingTarget
import com.gamepad.controller.presentation.components.settings.CodePairingState
import com.gamepad.controller.presentation.components.settings.ColorPairingStage
import com.gamepad.controller.presentation.components.settings.ColorPairingState
import com.gamepad.controller.presentation.components.settings.CodePairingStage

enum class PairingModalAction {
    NONE,
    RETURN_LIST,
    RETRY,
    REFRESH_REPLAY,
    SWITCH_CODE,
    SWITCH_COLOR,
    COMPLETE_CONNECT
}

data class PairingModalUi(
    val title: String,
    val message: String,
    val primaryLabel: String? = null,
    val primaryAction: PairingModalAction = PairingModalAction.NONE,
    val secondaryLabel: String? = null,
    val secondaryAction: PairingModalAction = PairingModalAction.NONE
)

/** T-03c/T-04 页面状态：流程状态由 ViewModel 持有，界面只消费这份快照。 */
data class PairingPageState(
    val mode: PairingPageMode = PairingPageMode.IDLE,
    val target: PairingTarget? = null,
    val colorSupported: Boolean = true,
    val color: ColorPairingState = ColorPairingState(),
    val code: CodePairingState = CodePairingState(),
    val occupied: PairingOccupiedInfo? = null,
    val notice: String? = null,
    val entryError: String? = null
) {
    val activeMethod: PairingMethod?
        get() = when (mode) {
            PairingPageMode.COLOR -> PairingMethod.COLOR
            PairingPageMode.CODE -> PairingMethod.CODE
            else -> null
        }

    val isFlowVisible: Boolean
        get() = mode in setOf(
            PairingPageMode.CHECKING,
            PairingPageMode.COLOR,
            PairingPageMode.CODE,
            PairingPageMode.OCCUPIED
        )

    val activeErrorCode: String?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.errorCode
            PairingPageMode.CODE -> code.errorCode
            else -> null
        }

    val activeErrorMessage: String?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.error ?: color.message.takeIf { color.stage == ColorPairingStage.ERROR }
            PairingPageMode.CODE -> code.error ?: code.message.takeIf { code.stage == CodePairingStage.ERROR }
            else -> null
        }

    val activeErrorRemainingSeconds: Long?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.remainingSeconds
            PairingPageMode.CODE -> code.remainingSeconds
            else -> null
        }

    val activeErrorRemainingAttempts: Int?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.remainingAttempts
            PairingPageMode.CODE -> code.remainingAttempts
            else -> null
        }

    val activeSuccessOutcome: com.gamepad.controller.data.auth.PairingUseCase.Outcome?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.outcome
            PairingPageMode.CODE -> code.outcome
            else -> null
        }

    val activeSuccessMessage: String?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.message.takeIf { color.stage == ColorPairingStage.SUCCESS }
            PairingPageMode.CODE -> code.message.takeIf { code.stage == CodePairingStage.SUCCESS }
            else -> null
        }

    val activeBusy: Boolean
        get() = when (mode) {
            PairingPageMode.COLOR -> color.busy
            PairingPageMode.CODE -> code.busy
            else -> false
        }

    val activeDeadlineMs: Long?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.deadlineMs
            PairingPageMode.CODE -> code.deadlineMs
            else -> null
        }

    val activeSessionTtl: Int?
        get() = when (mode) {
            PairingPageMode.COLOR -> color.session?.ttl
            PairingPageMode.CODE -> code.session?.ttl
            else -> null
        }
}

private val PAIR_CODE_SUFFIX = Regex("""\s*\(PAIR_[A-Z_]+\)\s*$""")
private val PAIR_FAILURE_PREFIX = Regex("""^配对(?:失败)?[:：]\s*""")

/** 去掉内部错误码后缀/通用前缀，得到面向用户的配对提示文案。 */
fun cleanPairingMessage(raw: String?): String? =
    raw
        ?.replace(PAIR_CODE_SUFFIX, "")
        ?.replace(PAIR_FAILURE_PREFIX, "")
        ?.trim()
        ?.takeIf { it.isNotBlank() }

/** 配对错误/成功提示的纯映射（测试可直接断言文案与动作）。 */
object PairingModalFactory {

    fun errorModal(
        method: PairingMethod,
        errorCode: String?,
        message: String?,
        colorSupported: Boolean,
        remainingSeconds: Long? = null
    ): PairingModalUi? {
        val text = cleanPairingMessage(message) ?: "配对失败，请重试"
        val retryLabel = if (method == PairingMethod.COLOR) "重新闪灯" else "重新获取配对码"
        return when (errorCode) {
            "PAIR_CODE_INVALID" -> null
            "PAIR_COLOR_INVALID" -> if (method == PairingMethod.COLOR) {
                PairingModalUi(
                    title = "配对颜色顺序不一致",
                    message = text,
                    primaryLabel = "重新闪灯",
                    primaryAction = PairingModalAction.REFRESH_REPLAY,
                    secondaryLabel = "取消配对",
                    secondaryAction = PairingModalAction.RETURN_LIST
                )
            } else {
                null
            }
            "PAIR_BLOCKED" -> {
                val banLine = if (text.contains("封禁剩余") || text.contains("剩余时间")) {
                    ""
                } else if (remainingSeconds != null) {
                    "\n封禁剩余时间：${PairFailureCodes.formatRemaining(remainingSeconds)}"
                } else {
                    ""
                }
                PairingModalUi(
                    title = "已禁止配对",
                    message = text + banLine +
                        "\n连续 6 次验证失败后需等待 2 小时才能再次配对；机器人已记录本次封禁的安全告警。",
                    primaryLabel = "返回设备列表",
                    primaryAction = PairingModalAction.RETURN_LIST
                )
            }
            "PAIR_TIMEOUT" -> PairingModalUi(
                title = "配对已超时",
                message = text,
                primaryLabel = retryLabel,
                primaryAction = PairingModalAction.RETRY,
                secondaryLabel = "返回设备列表",
                secondaryAction = PairingModalAction.RETURN_LIST
            )
            "PAIR_SESSION_MISMATCH" -> PairingModalUi(
                title = "配对会话不匹配",
                message = "$text\n请返回设备列表后重新发起配对。",
                primaryLabel = "重新发起配对",
                primaryAction = PairingModalAction.RETRY,
                secondaryLabel = "返回设备列表",
                secondaryAction = PairingModalAction.RETURN_LIST
            )
            "PAIR_SESSION_EXPIRED", "PAIR_SESSION_INVALID" -> PairingModalUi(
                title = "配对会话已失效",
                message = "$text\n请重新发起配对。",
                primaryLabel = "重新发起配对",
                primaryAction = PairingModalAction.RETRY,
                secondaryLabel = "返回设备列表",
                secondaryAction = PairingModalAction.RETURN_LIST
            )
            "PAIR_CODE_LOCKED", "PAIR_COLOR_LOCKED" -> PairingModalUi(
                title = "配对验证次数过多",
                message = "$text\n请重新发起配对。",
                primaryLabel = "重新发起配对",
                primaryAction = PairingModalAction.RETRY,
                secondaryLabel = "返回设备列表",
                secondaryAction = PairingModalAction.RETURN_LIST
            )
            "PAIR_METHOD_UNSUPPORTED", "PAIR_COLOR_UNAVAILABLE" -> when {
                method == PairingMethod.COLOR && colorSupported -> PairingModalUi(
                    title = "灯色配对不可用",
                    message = text,
                    primaryLabel = "使用 6 位配对码",
                    primaryAction = PairingModalAction.SWITCH_CODE,
                    secondaryLabel = "返回设备列表",
                    secondaryAction = PairingModalAction.RETURN_LIST
                )
                method == PairingMethod.COLOR -> PairingModalUi(
                    title = "该机器人不支持灯色配对",
                    message = "$text\n请使用 6 位配对码完成配对。",
                    primaryLabel = "使用 6 位配对码",
                    primaryAction = PairingModalAction.SWITCH_CODE,
                    secondaryLabel = "返回设备列表",
                    secondaryAction = PairingModalAction.RETURN_LIST
                )
                else -> PairingModalUi(
                    title = "配对方式不可用",
                    message = text,
                    primaryLabel = "返回设备列表",
                    primaryAction = PairingModalAction.RETURN_LIST
                )
            }
            "PAIR_BUSY" -> PairingModalUi(
                title = "配对正在进行中",
                message = text,
                primaryLabel = "返回设备列表",
                primaryAction = PairingModalAction.RETURN_LIST
            )
            "PAIR_SESSION_ACTIVE", "PAIR_BUSY_CONTROLLING", "CONTROL_BUSY" -> PairingModalUi(
                title = "设备已被占用",
                message = text,
                primaryLabel = "返回设备列表",
                primaryAction = PairingModalAction.RETURN_LIST
            )
            else -> PairingModalUi(
                title = "配对失败",
                message = text,
                primaryLabel = "重试",
                primaryAction = PairingModalAction.RETRY,
                secondaryLabel = "返回设备列表",
                secondaryAction = PairingModalAction.RETURN_LIST
            )
        }
    }

    fun successModal(
        method: PairingMethod,
        message: String?
    ): PairingModalUi = PairingModalUi(
        title = "配对成功",
        message = message?.takeIf { it.isNotBlank() } ?: if (method == PairingMethod.COLOR) {
            "已通过灯色序列完成配对并保存机器人绑定"
        } else {
            "已通过 6 位配对码完成配对并保存机器人绑定"
        },
        primaryLabel = "完成并连接",
        primaryAction = PairingModalAction.COMPLETE_CONNECT
    )

    fun occupiedInfo(code: String?, targetName: String): PairingOccupiedInfo? =
        PairingEntryPolicy.occupiedInfo(code, targetName)
}
