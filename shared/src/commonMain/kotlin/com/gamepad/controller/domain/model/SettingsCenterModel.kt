// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import kotlin.math.abs
import kotlin.math.roundToInt

/** 设置中心分组；开发者模式解锁后额外显示隐藏的开发者分组。 */
enum class SettingsGroup(val storageKey: String, val label: String) {
    MOTION("motion", "运动设置"),
    CONTROLLER("controller", "手柄设置"),
    ABOUT("about", "关于应用"),
    DEVELOPER("developer", "开发者");

    companion object {
        fun fromKey(raw: String?): SettingsGroup? {
            val key = raw?.trim().orEmpty()
            if (key.isEmpty()) return null
            return entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) }
        }
    }
}

/**
 * 速度界面可操作条件。
 *
 * 只跟真实连接/校验状态走；当前版本没有速度协议，不能把“已连接”解释成“速度可同步”。
 */
data class SpeedUiAvailability(
    val connected: Boolean = false,
    val disconnectedInSession: Boolean = false,
    val validationError: Boolean = false
)

/** 设置中心纯模型产生的副作用。 */
sealed interface SettingsCenterEffect {
    data class Toast(val message: String, val warning: Boolean = false) : SettingsCenterEffect
    data object Close : SettingsCenterEffect
}

data class SettingsCenterState(
    val group: SettingsGroup = SettingsGroup.MOTION,
    /** 待调整值，单位 0.1 m/s（4..12）。 */
    val pendingSpeedTenths: Int = SettingsCenterPolicy.SPEED_DEFAULT_TENTHS,
    /**
     * 界面内已确认过的预览基线，仅用于判断“待调整值是否有变化”和恢复默认；
     * 不代表机器人真实速度，当前不会下发/持久化。
     */
    val baselineSpeedTenths: Int = SettingsCenterPolicy.SPEED_DEFAULT_TENTHS,
    /** 非空表示高速运行安全提醒弹窗正在显示，值为待确认目标速度。 */
    val highSpeedWarningTenths: Int? = null
)

data class SettingsCenterTransition(
    val state: SettingsCenterState,
    val effects: List<SettingsCenterEffect> = emptyList()
)

sealed interface SettingsCenterEvent {
    data class SelectGroup(val group: SettingsGroup) : SettingsCenterEvent
    data class SelectGroupIndex(val index: Int) : SettingsCenterEvent
    data class MoveGroup(val delta: Int) : SettingsCenterEvent
    data class TerminalChanged(val terminal: TerminalType) : SettingsCenterEvent
    data class SetPendingSpeed(val tenths: Int) : SettingsCenterEvent
    data class StepSpeed(val deltaSteps: Int) : SettingsCenterEvent
    data object DecreaseSpeed : SettingsCenterEvent
    data object IncreaseSpeed : SettingsCenterEvent
    data object ResetDefault : SettingsCenterEvent
    data object ConfirmApply : SettingsCenterEvent
    data object ConfirmSliderFocus : SettingsCenterEvent
    data object ConfirmHighSpeedWarning : SettingsCenterEvent
    data object CancelHighSpeedWarning : SettingsCenterEvent
    data object DiscardSpeed : SettingsCenterEvent
    data object Exit : SettingsCenterEvent
    data object Back : SettingsCenterEvent
}

/**
 * 设置中心分组、速度界面与返回规则。
 *
 * 速度全程只做界面与 HTML 交互：不接协议、不下发、不回读、不持久化；
 * “当前生效上限”在已连接时也显示“未同步”，确认后只提示仅界面预览。
 */
object SettingsCenterPolicy {
    const val SPEED_MIN_TENTHS = 4
    const val SPEED_MAX_TENTHS = 12
    const val SPEED_DEFAULT_TENTHS = 8
    const val SPEED_HIGH_THRESHOLD_TENTHS = 8
    const val SPEED_SLIDER_STEPS = 7

    const val UI_ONLY_NOTICE =
        "当前版本仅提供速度界面，尚未接入机器人速度协议：调整不会下发到机器人、不会持久化，也不代表已生效。"
    const val UI_ONLY_CONFIRMED_TOAST =
        "仅界面预览：未向机器人下发速度设置，实际速度未改变"
    const val OFFLINE_NOTICE = "当前未连接机器人，连接后方可调整移动速度上限。"
    const val INTERRUPTED_NOTICE = "连接已中断，暂时无法向机器人同步速度设置。"
    const val VALIDATION_NOTICE = "当前设备校验未通过，无法修改移动速度上限。"
    const val EFFECTIVE_UNCONNECTED = "未连接"
    const val EFFECTIVE_UNSYNCED = "未同步"
    const val SPEED_APPLY_HINT = "请使用左右方向键调整速度后再按 A 提交"
    const val SPEED_NO_CHANGE_TOAST = "当前速度未发生变化"
    const val SPEED_DISCARDED_TOAST = "已放弃未提交的速度调整"
    const val SPEED_BLOCKED_TOAST = "请先连接机器人后再调整速度"
    const val SPEED_INTERRUPTED_TOAST = "连接已中断，暂时无法调整速度"
    const val SPEED_VALIDATION_TOAST = "当前设备校验未通过，无法修改移动速度上限"

    const val HIGH_SPEED_TITLE = "高速运行安全提醒"

    val ABOUT_APP_NAME: String get() = "RP1-App"
    const val ABOUT_APPLICABLE_MODEL = "RP1.3 系列人形机器人"

    /** 设置中心默认三组；开发者模式解锁后增加隐藏的「开发者」分组。 */
    fun visibleGroups(
        @Suppress("UNUSED_PARAMETER") terminal: TerminalType,
        developerModeEnabled: Boolean = false
    ): List<SettingsGroup> = buildList {
        add(SettingsGroup.MOTION)
        add(SettingsGroup.CONTROLLER)
        add(SettingsGroup.ABOUT)
        if (developerModeEnabled) add(SettingsGroup.DEVELOPER)
    }

    fun supportsHaptics(@Suppress("UNUSED_PARAMETER") terminal: TerminalType): Boolean = true

    fun enforceTerminal(group: SettingsGroup, @Suppress("UNUSED_PARAMETER") terminal: TerminalType): SettingsGroup =
        group

    fun resolveInitialGroup(
        tab: String?,
        terminal: TerminalType,
        developerModeEnabled: Boolean = false
    ): SettingsGroup {
        val requested = SettingsGroup.fromKey(tab) ?: SettingsGroup.MOTION
        val group = enforceTerminal(requested, terminal)
        return if (group in visibleGroups(terminal, developerModeEnabled)) group else SettingsGroup.MOTION
    }

    fun initialState(
        tab: String?,
        terminal: TerminalType,
        developerModeEnabled: Boolean = false
    ): SettingsCenterState =
        SettingsCenterState(group = resolveInitialGroup(tab, terminal, developerModeEnabled))

    fun groupIndex(
        group: SettingsGroup,
        terminal: TerminalType,
        developerModeEnabled: Boolean = false
    ): Int =
        visibleGroups(terminal, developerModeEnabled)
            .indexOf(enforceTerminal(group, terminal))
            .coerceAtLeast(0)

    fun canModifySpeed(availability: SpeedUiAvailability): Boolean =
        availability.connected &&
            !availability.disconnectedInSession &&
            !availability.validationError

    fun offlineNotice(availability: SpeedUiAvailability): String? = when {
        !availability.connected -> OFFLINE_NOTICE
        availability.disconnectedInSession -> INTERRUPTED_NOTICE
        availability.validationError -> VALIDATION_NOTICE
        else -> null
    }

    /** 没有真实速度回读/下发协议，因此如实显示未连接/未同步，绝不伪装已生效。 */
    fun effectiveSpeedLabel(availability: SpeedUiAvailability): String =
        if (!availability.connected) EFFECTIVE_UNCONNECTED else EFFECTIVE_UNSYNCED

    fun clampTenths(tenths: Int): Int =
        tenths.coerceIn(SPEED_MIN_TENTHS, SPEED_MAX_TENTHS)

    fun clampTenths(value: Float): Int =
        (value * 10f).roundToInt().coerceIn(SPEED_MIN_TENTHS, SPEED_MAX_TENTHS)

    fun stepSpeed(tenths: Int, deltaSteps: Int): Int =
        clampTenths(tenths + deltaSteps)

    fun speedSliderValue(tenths: Int): Float = clampTenths(tenths) / 10f

    fun formatSpeed(tenths: Int): String {
        val clamped = clampTenths(tenths)
        return "${clamped / 10}.${clamped % 10} m/s"
    }

    fun hasDiff(pendingTenths: Int, baselineTenths: Int): Boolean =
        abs(pendingTenths - baselineTenths) >= 1

    fun isHighSpeed(tenths: Int): Boolean = tenths > SPEED_HIGH_THRESHOLD_TENTHS

    fun canApply(
        pendingTenths: Int,
        baselineTenths: Int,
        availability: SpeedUiAvailability
    ): Boolean = canModifySpeed(availability) && hasDiff(pendingTenths, baselineTenths)

    fun canResetDefault(
        pendingTenths: Int,
        baselineTenths: Int,
        availability: SpeedUiAvailability
    ): Boolean = canModifySpeed(availability) &&
        !(pendingTenths == SPEED_DEFAULT_TENTHS && baselineTenths == SPEED_DEFAULT_TENTHS)

    fun canDecrease(pendingTenths: Int, availability: SpeedUiAvailability): Boolean =
        canModifySpeed(availability) && pendingTenths > SPEED_MIN_TENTHS

    fun canIncrease(pendingTenths: Int, availability: SpeedUiAvailability): Boolean =
        canModifySpeed(availability) && pendingTenths < SPEED_MAX_TENTHS

    fun speedBlockedToast(availability: SpeedUiAvailability): String = when {
        !availability.connected -> SPEED_BLOCKED_TOAST
        availability.disconnectedInSession -> SPEED_INTERRUPTED_TOAST
        availability.validationError -> SPEED_VALIDATION_TOAST
        else -> SPEED_BLOCKED_TOAST
    }

    fun highSpeedWarningBody(tenths: Int): String {
        val speed = formatSpeed(tenths)
        return "即将把移动速度上限调整为 $speed（高于默认安全值 0.8 m/s）。\n" +
            "高速运行可能增加碰撞与失稳风险，请确保周围场地空旷且安全防护到位后再确认。\n" +
            "当前版本仅提供界面预览，确认后不会向机器人下发或改变实际速度。"
    }

    fun hasUncommittedSpeed(
        state: SettingsCenterState,
        availability: SpeedUiAvailability
    ): Boolean = state.group == SettingsGroup.MOTION &&
        availability.connected &&
        hasDiff(state.pendingSpeedTenths, state.baselineSpeedTenths)

    /** 真实 App 版本格式化：空值返回 null，由界面隐藏该行。 */
    fun formatAppVersion(raw: String?): String? {
        val version = raw?.trim().orEmpty()
        if (version.isEmpty()) return null
        return if (version.startsWith("v", ignoreCase = true)) {
            "V${version.substring(1)}"
        } else {
            "V$version"
        }
    }

    fun aboutRows(appVersion: String?): List<Pair<String, String>> = buildList {
        add("应用名称" to ABOUT_APP_NAME)
        formatAppVersion(appVersion)?.let { add("当前版本" to it) }
        add("适用机型" to ABOUT_APPLICABLE_MODEL)
    }

    fun hasRobotInfo(
        connected: Boolean,
        hasPublicAbout: Boolean,
        hasFullAbout: Boolean
    ): Boolean = connected || hasPublicAbout || hasFullAbout
}

object SettingsCenterReducer {

    fun reduce(
        state: SettingsCenterState,
        event: SettingsCenterEvent,
        terminal: TerminalType,
        availability: SpeedUiAvailability,
        developerModeEnabled: Boolean = false
    ): SettingsCenterTransition = when (event) {
        is SettingsCenterEvent.SelectGroup -> {
            val group = SettingsCenterPolicy.enforceTerminal(event.group, terminal)
            if (group in SettingsCenterPolicy.visibleGroups(terminal, developerModeEnabled)) {
                SettingsCenterTransition(state.copy(group = group, highSpeedWarningTenths = null))
            } else {
                SettingsCenterTransition(state)
            }
        }
        is SettingsCenterEvent.SelectGroupIndex -> {
            val groups = SettingsCenterPolicy.visibleGroups(terminal, developerModeEnabled)
            val group = groups.getOrNull(event.index) ?: state.group
            SettingsCenterTransition(
                state.copy(
                    group = SettingsCenterPolicy.enforceTerminal(group, terminal),
                    highSpeedWarningTenths = null
                )
            )
        }
        is SettingsCenterEvent.MoveGroup -> {
            val groups = SettingsCenterPolicy.visibleGroups(terminal, developerModeEnabled)
            val index = groups.indexOf(state.group).coerceAtLeast(0)
            val next = groups[(index + event.delta).coerceIn(0, groups.lastIndex)]
            SettingsCenterTransition(state.copy(group = next, highSpeedWarningTenths = null))
        }
        is SettingsCenterEvent.TerminalChanged -> {
            val enforced = SettingsCenterPolicy.enforceTerminal(state.group, event.terminal)
            val group = if (enforced in SettingsCenterPolicy.visibleGroups(event.terminal, developerModeEnabled)) {
                enforced
            } else {
                SettingsGroup.MOTION
            }
            SettingsCenterTransition(
                state.copy(
                    group = group,
                    highSpeedWarningTenths = if (group != state.group) null else state.highSpeedWarningTenths
                )
            )
        }
        is SettingsCenterEvent.SetPendingSpeed ->
            adjustSpeed(state, availability) { SettingsCenterPolicy.clampTenths(event.tenths) }
        is SettingsCenterEvent.StepSpeed ->
            adjustSpeed(state, availability) {
                SettingsCenterPolicy.stepSpeed(state.pendingSpeedTenths, event.deltaSteps)
            }
        SettingsCenterEvent.DecreaseSpeed ->
            adjustSpeed(state, availability) {
                SettingsCenterPolicy.stepSpeed(state.pendingSpeedTenths, -1)
            }
        SettingsCenterEvent.IncreaseSpeed ->
            adjustSpeed(state, availability) {
                SettingsCenterPolicy.stepSpeed(state.pendingSpeedTenths, 1)
            }
        SettingsCenterEvent.ResetDefault -> resetDefault(state, availability)
        SettingsCenterEvent.ConfirmApply -> confirmApply(state, availability, fromSlider = false)
        SettingsCenterEvent.ConfirmSliderFocus -> confirmApply(state, availability, fromSlider = true)
        SettingsCenterEvent.ConfirmHighSpeedWarning ->
            confirmHighSpeedWarning(state, availability)
        SettingsCenterEvent.CancelHighSpeedWarning -> cancelHighSpeedWarning(state)
        SettingsCenterEvent.DiscardSpeed -> discardSpeed(state)
        SettingsCenterEvent.Exit -> SettingsCenterTransition(
            state.copy(
                pendingSpeedTenths = state.baselineSpeedTenths,
                highSpeedWarningTenths = null
            ),
            listOf(SettingsCenterEffect.Close)
        )
        SettingsCenterEvent.Back -> back(state, availability)
    }

    private fun adjustSpeed(
        state: SettingsCenterState,
        availability: SpeedUiAvailability,
        transform: () -> Int
    ): SettingsCenterTransition {
        if (!SettingsCenterPolicy.canModifySpeed(availability)) {
            return unavailable(state, availability)
        }
        return SettingsCenterTransition(
            state.copy(
                pendingSpeedTenths = transform(),
                highSpeedWarningTenths = null
            )
        )
    }

    private fun resetDefault(
        state: SettingsCenterState,
        availability: SpeedUiAvailability
    ): SettingsCenterTransition {
        if (!SettingsCenterPolicy.canModifySpeed(availability)) {
            return unavailable(state, availability)
        }
        val hadPreviewBaseline =
            state.baselineSpeedTenths != SettingsCenterPolicy.SPEED_DEFAULT_TENTHS
        val next = state.copy(
            pendingSpeedTenths = SettingsCenterPolicy.SPEED_DEFAULT_TENTHS,
            baselineSpeedTenths = SettingsCenterPolicy.SPEED_DEFAULT_TENTHS,
            highSpeedWarningTenths = null
        )
        val effects = if (hadPreviewBaseline) {
            listOf(
                SettingsCenterEffect.Toast(
                    SettingsCenterPolicy.UI_ONLY_CONFIRMED_TOAST,
                    warning = true
                )
            )
        } else {
            emptyList()
        }
        return SettingsCenterTransition(next, effects)
    }

    private fun confirmApply(
        state: SettingsCenterState,
        availability: SpeedUiAvailability,
        fromSlider: Boolean
    ): SettingsCenterTransition {
        if (!SettingsCenterPolicy.canModifySpeed(availability)) {
            return unavailable(state, availability)
        }
        if (!SettingsCenterPolicy.hasDiff(state.pendingSpeedTenths, state.baselineSpeedTenths)) {
            val message = if (fromSlider) {
                SettingsCenterPolicy.SPEED_APPLY_HINT
            } else {
                SettingsCenterPolicy.SPEED_NO_CHANGE_TOAST
            }
            return SettingsCenterTransition(
                state,
                listOf(SettingsCenterEffect.Toast(message, warning = !fromSlider))
            )
        }
        if (SettingsCenterPolicy.isHighSpeed(state.pendingSpeedTenths)) {
            return SettingsCenterTransition(
                state.copy(highSpeedWarningTenths = state.pendingSpeedTenths)
            )
        }
        return applyPreview(state, state.pendingSpeedTenths)
    }

    private fun confirmHighSpeedWarning(
        state: SettingsCenterState,
        availability: SpeedUiAvailability
    ): SettingsCenterTransition {
        val target = state.highSpeedWarningTenths ?: return SettingsCenterTransition(state)
        if (!SettingsCenterPolicy.canModifySpeed(availability)) {
            return unavailable(
                state.copy(
                    pendingSpeedTenths = state.baselineSpeedTenths,
                    highSpeedWarningTenths = null
                ),
                availability
            )
        }
        return applyPreview(state.copy(highSpeedWarningTenths = null), target)
    }

    private fun cancelHighSpeedWarning(state: SettingsCenterState): SettingsCenterTransition {
        if (state.highSpeedWarningTenths == null) return SettingsCenterTransition(state)
        return SettingsCenterTransition(
            state.copy(
                pendingSpeedTenths = state.baselineSpeedTenths,
                highSpeedWarningTenths = null
            )
        )
    }

    private fun discardSpeed(state: SettingsCenterState): SettingsCenterTransition {
        if (!SettingsCenterPolicy.hasDiff(
                state.pendingSpeedTenths,
                state.baselineSpeedTenths
            )
        ) {
            return SettingsCenterTransition(state)
        }
        return SettingsCenterTransition(
            state.copy(
                pendingSpeedTenths = state.baselineSpeedTenths,
                highSpeedWarningTenths = null
            ),
            listOf(SettingsCenterEffect.Toast(SettingsCenterPolicy.SPEED_DISCARDED_TOAST))
        )
    }

    private fun back(
        state: SettingsCenterState,
        availability: SpeedUiAvailability
    ): SettingsCenterTransition {
        if (state.highSpeedWarningTenths != null) {
            return SettingsCenterTransition(
                state.copy(
                    pendingSpeedTenths = state.baselineSpeedTenths,
                    highSpeedWarningTenths = null
                )
            )
        }
        if (SettingsCenterPolicy.hasUncommittedSpeed(state, availability)) {
            return SettingsCenterTransition(
                state.copy(pendingSpeedTenths = state.baselineSpeedTenths),
                listOf(SettingsCenterEffect.Toast(SettingsCenterPolicy.SPEED_DISCARDED_TOAST))
            )
        }
        return SettingsCenterTransition(state, listOf(SettingsCenterEffect.Close))
    }

    private fun applyPreview(
        state: SettingsCenterState,
        targetTenths: Int
    ): SettingsCenterTransition {
        val clamped = SettingsCenterPolicy.clampTenths(targetTenths)
        return SettingsCenterTransition(
            state.copy(
                pendingSpeedTenths = clamped,
                baselineSpeedTenths = clamped,
                highSpeedWarningTenths = null
            ),
            listOf(
                SettingsCenterEffect.Toast(
                    SettingsCenterPolicy.UI_ONLY_CONFIRMED_TOAST,
                    warning = true
                )
            )
        )
    }

    private fun unavailable(
        state: SettingsCenterState,
        availability: SpeedUiAvailability
    ): SettingsCenterTransition = SettingsCenterTransition(
        state,
        listOf(
            SettingsCenterEffect.Toast(
                SettingsCenterPolicy.speedBlockedToast(availability),
                warning = true
            )
        )
    )
}
