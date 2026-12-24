// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.GamepadButton
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.InferenceStatus
import kotlin.math.abs
import kotlin.math.hypot

/** 控制工作台的四态步骤条。 */
enum class ControlStep(val label: String) {
    DISABLED("失能"),
    ENABLED("使能"),
    RESET("复位"),
    INFERENCE("推理")
}

enum class ControlStepperRole { ACTIVE, NEXT, BACK, LOCKED }

enum class ControlCameraView(val label: String) {
    THIRD("第三视角"),
    FIRST("第一视角")
}

/**
 * deploy 返回的 active_policy 到产品模式的唯一映射。
 * 只展示/映射机器人实际上报的策略，不在本地硬编码选择逻辑。
 */
enum class ControlMotionKind(val policy: String, val label: String) {
    WALK("default", "行走"),
    RUN("amp", "奔跑"),
    FOLLOW("soft", "跟随");

    companion object {
        fun fromPolicy(policy: String): ControlMotionKind? {
            val normalized = policy.trim().lowercase()
            return entries.firstOrNull { it.policy == normalized }
        }
    }
}

data class ControlModeOption(
    val policy: String,
    val label: String,
    val known: Boolean,
    val selected: Boolean
)

data class ControlModeUi(
    val activePolicy: String,
    val label: String,
    val motion: ControlMotionKind?,
    val options: List<ControlModeOption>
) {
    val hasMode: Boolean get() = motion != null

    /** 界面辅助说明：机器人上报的原始策略名，缺失时明确写“未上报”。 */
    val strategyText: String get() = activePolicy.ifBlank { "未上报" }
}

enum class ControlConfirmKind(
    val title: String,
    val body: String,
    val confirmLabel: String
) {
    RESET_CLEAR(
        title = "确认周围无人",
        body = "进入「复位」后机器人关节将移动至站立准备姿态。\n请确认机器人周围隔离区内无人员及障碍物后再继续。",
        confirmLabel = "确认周围无人，进入复位"
    ),
    DISABLE_FROM_ENABLED(
        title = "确认失能",
        body = "由「使能」切回「失能」后电机将停止输出，机器人可能失去支撑。\n请确认已符合吊绳安全支撑条件后再继续。",
        confirmLabel = "确认失能"
    ),
    DISABLE_HANG_SUPPORT(
        title = "确认已挂好吊绳",
        body = "失能后机器人将失去主动支撑。请确认已挂好吊绳并处于可靠承重状态，再继续失能。",
        confirmLabel = "已挂好吊绳，确认失能"
    )
}

enum class ControlTransitionAction {
    ENABLE,
    RESET,
    START_INFERENCE,
    EXIT_INFERENCE,
    DISABLE
}

/**
 * 真实机器人本体状态请求：通过现有控制按钮路径发送一次按钮脉冲，
 * 再等待 SkillState 快照确认，不做本地状态伪造。
 */
data class ControlTransitionPlan(
    val action: ControlTransitionAction,
    val targetStep: ControlStep,
    val pulseButton: GamepadButton,
    val confirmKind: ControlConfirmKind?,
    val expectedBody: Set<RobotBodyState>,
    val requestLabel: String,
    val successToast: String,
    val timeoutMs: Long
)

data class ControlConfirmRequest(
    val kind: ControlConfirmKind,
    val plan: ControlTransitionPlan
)

data class ControlPendingRequest(
    val targetStep: ControlStep,
    val label: String
)

data class ControlStageAnimation(
    val motionActive: Boolean,
    val frozen: Boolean,
    val anomaly: Boolean
)

/** 推理进程已终止时的明确故障文案（替代笼统的“状态过期/状态未知”）。 */
data class InferenceTerminatedUi(
    val title: String,
    val description: String
)

object InferenceProcessPolicy {
    const val LABEL_TERMINATED = "推理进程已终止"
    const val LABEL_START_FAILED = "推理进程启动失败"

    fun terminatedUi(inference: InferenceStatus?): InferenceTerminatedUi? =
        when (inference?.state) {
            InferenceStatus.State.STATE_STOPPED,
            InferenceStatus.State.STATE_EXITED -> InferenceTerminatedUi(
                title = LABEL_TERMINATED,
                description = "机器人推理进程已终止，无法继续上报本体状态，已暂停操控并冻结画面。请确认现场安全后重新启动推理进程。"
            )
            InferenceStatus.State.STATE_FAILED -> InferenceTerminatedUi(
                title = LABEL_START_FAILED,
                description = "机器人推理进程未能启动，无法上报本体状态，已暂停操控并冻结画面。请排查现场后重新启动推理进程。"
            )
            else -> null
        }

    fun isTerminated(inference: InferenceStatus?): Boolean = terminatedUi(inference) != null
}

data class ControlWorkspaceInput(
    val connected: Boolean,
    val skillState: SkillState? = null,
    val inference: InferenceStatus? = null,
    val leaseState: LeaseState = LeaseState.IDLE,
    val appBlocked: Boolean = false,
    val safetyModalVisible: Boolean = false,
    val inSession: Boolean = true,
    val requestPendingLabel: String? = null,
    val stopPending: Boolean = false,
    val stopUnconfirmed: Boolean = false,
    val protectFailed: Boolean = false,
    val protectionState: ProtectionState = ProtectionState.NONE,
    val stateUnknown: Boolean = false,
    val staleSyncError: Boolean = false,
    val stoppedLocked: Boolean = false,
    val skillLocked: Boolean = false,
    val skillBusy: Boolean = false,
    val movingInput: Boolean = false,
    val view: ControlCameraView = ControlCameraView.THIRD
)

data class ControlWorkspaceUi(
    val input: ControlWorkspaceInput,
    val body: RobotBodyStatusUi,
    val step: ControlStep?,
    val mode: ControlModeUi,
    val roles: Map<ControlStep, ControlStepperRole>,
    val keycapA: ControlStep?,
    val keycapB: ControlStep?,
    val primaryTarget: ControlStep?,
    val backTarget: ControlStep?,
    val canDrive: Boolean,
    val rejectReason: String?,
    val canRequestState: Boolean,
    val requestRejectReason: String?,
    val canReturnHome: Boolean,
    val returnHomeRejectReason: String?,
    val viewSwitchEnabled: Boolean,
    val stage: ControlStageAnimation,
    val protection: ProtectionUi?,
    val inferenceTerminated: InferenceTerminatedUi?,
    /** 状态过期先后台静默同步，不立即弹遮罩；仅明确未知/推理终止/同步失败或用户不可控时显示错误。 */
    val stateErrorVisible: Boolean,
    /** 正在后台静默同步过期状态（顶部仅显示柔和的“正在同步状态…”）。 */
    val staleSyncing: Boolean,
    val alert: String?
) {
    val stateUnknown: Boolean
        get() = body.state == RobotBodyState.UNKNOWN || body.state == RobotBodyState.STALE

    val roleOf: (ControlStep) -> ControlStepperRole
        get() = { target -> roles[target] ?: ControlStepperRole.LOCKED }
}

/**
 * 控制工作台纯规则：deploy 模式映射、四态步骤条角色、真实按钮请求计划、
 * 输入门禁、返回首页/视角开关门禁与 3D 状态冻结映射。
 */
object ControlWorkspacePolicy {

    const val MOTION_DEADZONE = 0.06f
    const val REQUEST_RESET_TIMEOUT_MS = 15_000L
    const val REQUEST_DEFAULT_TIMEOUT_MS = 5_000L
    const val SEQUENCE_HINT = "请按「失能 → 使能 → 复位 → 推理」依次切换"
    const val MODE_DISPLAY_ONLY_HINT = "运动模式由机器人部署策略上报，暂不支持在 App 内切换"

    fun modeUi(skillState: SkillState?): ControlModeUi {
        val active = skillState?.activePolicy?.trim().orEmpty()
        val motion = ControlMotionKind.fromPolicy(active)
        val available = skillState?.availablePoliciesList.orEmpty()
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val policies: List<String> = buildList {
            ControlMotionKind.entries.forEach { kind ->
                if (available.any { it.equals(kind.policy, ignoreCase = true) } ||
                    active.equals(kind.policy, ignoreCase = true)
                ) {
                    if (none { it.equals(kind.policy, ignoreCase = true) }) add(kind.policy)
                }
            }
            if (active.isNotBlank() && none { it.equals(active, ignoreCase = true) }) {
                add(active)
            }
        }
        val options = policies.map { policy ->
            val kind = ControlMotionKind.fromPolicy(policy)
            ControlModeOption(
                policy = policy,
                label = kind?.label ?: policy,
                known = kind != null,
                selected = policy.equals(active, ignoreCase = true)
            )
        }
        return ControlModeUi(
            activePolicy = active,
            label = motion?.label ?: active.ifBlank { "策略未上报" },
            motion = motion,
            options = options
        )
    }

    fun stepOf(bodyState: RobotBodyState): ControlStep? = when (bodyState) {
        RobotBodyState.DISABLED -> ControlStep.DISABLED
        RobotBodyState.ENABLED -> ControlStep.ENABLED
        RobotBodyState.RESETTING, RobotBodyState.RESET -> ControlStep.RESET
        RobotBodyState.INFERENCE -> ControlStep.INFERENCE
        RobotBodyState.UNKNOWN, RobotBodyState.STALE -> null
    }

    private fun isForward(from: ControlStep, to: ControlStep): Boolean =
        (from == ControlStep.DISABLED && to == ControlStep.ENABLED) ||
            (from == ControlStep.ENABLED && to == ControlStep.RESET) ||
            (from == ControlStep.RESET && to == ControlStep.INFERENCE)

    /**
     * 真实机器人按钮映射：
     * X = toggle_motors（使能/失能）、A = reset_joints、B = toggle_inference。
     * 机器人控制器没有“复位直接退回使能”的命令，因此该转移保持锁定而不是伪造状态。
     */
    fun transitionPlan(current: RobotBodyState, target: ControlStep): ControlTransitionPlan? = when (current) {
        RobotBodyState.DISABLED -> when (target) {
            ControlStep.ENABLED -> ControlTransitionPlan(
                action = ControlTransitionAction.ENABLE,
                targetStep = target,
                pulseButton = GamepadButton.X,
                confirmKind = null,
                expectedBody = setOf(RobotBodyState.ENABLED),
                requestLabel = "使能",
                successToast = "机器人已使能",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            else -> null
        }
        RobotBodyState.ENABLED -> when (target) {
            ControlStep.RESET -> ControlTransitionPlan(
                action = ControlTransitionAction.RESET,
                targetStep = target,
                pulseButton = GamepadButton.A,
                confirmKind = ControlConfirmKind.RESET_CLEAR,
                expectedBody = setOf(RobotBodyState.RESET),
                requestLabel = "复位",
                successToast = "机器人复位完成",
                timeoutMs = REQUEST_RESET_TIMEOUT_MS
            )
            ControlStep.DISABLED -> ControlTransitionPlan(
                action = ControlTransitionAction.DISABLE,
                targetStep = target,
                pulseButton = GamepadButton.X,
                confirmKind = ControlConfirmKind.DISABLE_FROM_ENABLED,
                expectedBody = setOf(RobotBodyState.DISABLED),
                requestLabel = "失能",
                successToast = "机器人已失能",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            else -> null
        }
        RobotBodyState.RESET -> when (target) {
            ControlStep.INFERENCE -> ControlTransitionPlan(
                action = ControlTransitionAction.START_INFERENCE,
                targetStep = target,
                pulseButton = GamepadButton.B,
                confirmKind = null,
                expectedBody = setOf(RobotBodyState.INFERENCE),
                requestLabel = "推理",
                successToast = "机器人已开始推理",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            ControlStep.DISABLED -> ControlTransitionPlan(
                action = ControlTransitionAction.DISABLE,
                targetStep = target,
                pulseButton = GamepadButton.X,
                confirmKind = ControlConfirmKind.DISABLE_HANG_SUPPORT,
                expectedBody = setOf(RobotBodyState.DISABLED),
                requestLabel = "失能",
                successToast = "机器人已失能",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            else -> null
        }
        RobotBodyState.INFERENCE -> when (target) {
            ControlStep.RESET -> ControlTransitionPlan(
                action = ControlTransitionAction.EXIT_INFERENCE,
                targetStep = target,
                pulseButton = GamepadButton.B,
                confirmKind = ControlConfirmKind.RESET_CLEAR,
                expectedBody = setOf(RobotBodyState.RESET),
                requestLabel = "退出推理",
                successToast = "已退出推理",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            ControlStep.DISABLED -> ControlTransitionPlan(
                action = ControlTransitionAction.DISABLE,
                targetStep = target,
                pulseButton = GamepadButton.X,
                confirmKind = ControlConfirmKind.DISABLE_HANG_SUPPORT,
                expectedBody = setOf(RobotBodyState.DISABLED),
                requestLabel = "失能",
                successToast = "机器人已失能",
                timeoutMs = REQUEST_DEFAULT_TIMEOUT_MS
            )
            else -> null
        }
        RobotBodyState.RESETTING,
        RobotBodyState.UNKNOWN,
        RobotBodyState.STALE -> null
    }

    /** 真实状态快照是否确认了请求的目标状态（过期状态不算确认）。 */
    fun confirmed(skillState: SkillState?, plan: ControlTransitionPlan): Boolean {
        if (skillState == null || skillState.stale) return false
        return RobotBodyStateMapper.map(skillState).state in plan.expectedBody
    }

    /** 高频控制路径使用的轻量门禁（不构造完整 UI 模型）。 */
    fun canDrive(input: ControlWorkspaceInput): Boolean {
        if (!input.connected || !input.inSession) return false
        if (input.leaseState != LeaseState.HELD || input.appBlocked) return false
        if (input.safetyModalVisible || input.requestPendingLabel != null) return false
        if (input.stopPending || input.stopUnconfirmed || input.stoppedLocked) return false
        if (input.stateUnknown || protectionBlocked(input)) return false
        if (input.skillLocked || input.skillBusy) return false
        val body = RobotBodyStateMapper.map(input.skillState).state
        if (body != RobotBodyState.INFERENCE) return false
        val active = input.skillState?.activePolicy.orEmpty()
        return ControlMotionKind.fromPolicy(active) != null
    }

    private fun protectionFailed(input: ControlWorkspaceInput): Boolean =
        input.protectFailed || ProtectionStatePolicy.protectFailed(input.protectionState)

    private fun protectionBlocked(input: ControlWorkspaceInput): Boolean =
        protectionFailed(input) || ProtectionStatePolicy.blocksMotion(input.protectionState)

    private fun protectionActive(input: ControlWorkspaceInput): Boolean =
        protectionBlocked(input) || input.protectionState == ProtectionState.DISABLED

    fun isMovingInput(snapshot: ControlSnapshot): Boolean {
        val axes = snapshot.effectiveAxes()
        val move = hypot(axes.lx, axes.ly)
        val yaw = maxOf(abs(axes.lt), abs(axes.rt))
        return move > MOTION_DEADZONE || yaw > MOTION_DEADZONE
    }

    /**
     * 统一构造控制工作台输入（页面与 ViewModel 共用）：
     * 服务端真实停止锁存 `controlStopLatched` 与本地 `stoppedLocked` 合并为
     * stoppedLocked，避免重连/重启后页面与 VM 门禁不一致。
     */
    fun workspaceInput(
        connected: Boolean,
        skillState: SkillState?,
        inference: InferenceStatus? = null,
        leaseState: LeaseState,
        stopFeedback: StopFeedbackState,
        controlStopLatched: Boolean,
        appBlocked: Boolean = false,
        safetyModalVisible: Boolean = false,
        inSession: Boolean = true,
        requestPendingLabel: String? = null,
        protectFailed: Boolean = false,
        protectionState: ProtectionState = ProtectionState.NONE,
        stateUnknown: Boolean = false,
        staleSyncError: Boolean = false,
        skillLocked: Boolean = false,
        skillBusy: Boolean = false,
        movingInput: Boolean = false,
        view: ControlCameraView = ControlCameraView.THIRD
    ): ControlWorkspaceInput = ControlWorkspaceInput(
        connected = connected,
        skillState = skillState,
        inference = inference,
        leaseState = leaseState,
        appBlocked = appBlocked,
        safetyModalVisible = safetyModalVisible,
        inSession = inSession,
        requestPendingLabel = requestPendingLabel,
        stopPending = StopSafetyPolicy.isPending(stopFeedback),
        stopUnconfirmed = StopSafetyPolicy.isUnconfirmed(stopFeedback),
        protectFailed = protectFailed,
        protectionState = protectionState,
        stateUnknown = stateUnknown,
        staleSyncError = staleSyncError,
        stoppedLocked = stopFeedback.stoppedLocked || controlStopLatched,
        skillLocked = skillLocked,
        skillBusy = skillBusy,
        movingInput = movingInput,
        view = view
    )

    fun derive(input: ControlWorkspaceInput): ControlWorkspaceUi {
        val body = RobotBodyStateMapper.map(input.skillState)
        val mode = modeUi(input.skillState)
        val step = stepOf(body.state)
        val unknown = input.stateUnknown ||
            body.state == RobotBodyState.UNKNOWN || body.state == RobotBodyState.STALE
        val inferenceTerminated = if (unknown) {
            InferenceProcessPolicy.terminatedUi(input.inference)
        } else {
            null
        }
        val staleSilent = body.state == RobotBodyState.STALE &&
            inferenceTerminated == null &&
            !input.stateUnknown &&
            !input.staleSyncError
        val stateErrorVisible = inferenceTerminated != null ||
            input.stateUnknown ||
            body.state == RobotBodyState.UNKNOWN ||
            (body.state == RobotBodyState.STALE && input.staleSyncError)
        val requestPending = input.requestPendingLabel != null
        val stoppedLike = input.stopPending || input.stopUnconfirmed || input.stoppedLocked
        val protectionBlock = protectionBlocked(input)
        val protectionAny = protectionActive(input) || protectionBlock
        val transitionBlocked = !input.connected || requestPending || stoppedLike ||
            protectionBlock || input.safetyModalVisible || unknown || input.movingInput ||
            input.skillLocked || input.skillBusy

        val roles = ControlStep.entries.associateWith { target ->
            if (unknown) {
                ControlStepperRole.LOCKED
            } else if (target == step) {
                ControlStepperRole.ACTIVE
            } else if (!transitionBlocked && step != null && transitionPlan(body.state, target) != null) {
                if (isForward(step, target)) ControlStepperRole.NEXT else ControlStepperRole.BACK
            } else {
                ControlStepperRole.LOCKED
            }
        }
        val primaryTarget = when (body.state) {
            RobotBodyState.DISABLED -> ControlStep.ENABLED
            RobotBodyState.ENABLED -> ControlStep.RESET
            RobotBodyState.RESET -> ControlStep.INFERENCE
            else -> null
        }?.takeIf { roles[it] == ControlStepperRole.NEXT }
        val backTarget = when (body.state) {
            RobotBodyState.ENABLED -> ControlStep.DISABLED
            RobotBodyState.RESET -> ControlStep.DISABLED
            RobotBodyState.INFERENCE -> ControlStep.RESET
            else -> null
        }?.takeIf { roles[it] == ControlStepperRole.BACK }
        val keycapA = primaryTarget
        val keycapB = backTarget

        val canDrive = input.connected &&
            input.inSession &&
            input.leaseState == LeaseState.HELD &&
            !input.appBlocked &&
            !input.safetyModalVisible &&
            !requestPending &&
            !stoppedLike &&
            !protectionBlock &&
            !unknown &&
            !input.skillLocked &&
            !input.skillBusy &&
            body.state == RobotBodyState.INFERENCE &&
            mode.hasMode
        val rejectReason = when {
            canDrive -> null
            input.safetyModalVisible -> "请先完成首次控制安全须知确认"
            !input.connected -> "连接已中断，无法控制移动"
            inferenceTerminated != null -> "${inferenceTerminated.title}，请重新启动推理进程"
            unknown -> "机器人状态未知，请先重新同步状态"
            protectionFailed(input) -> "失能失败，请先排查现场并重新同步状态"
            protectionBlock -> ProtectionStatePolicy.ui(input.protectionState)?.title
                ?: "机器人正在执行保护，暂不能操控"
            input.stopPending -> "正在等待机器人停止确认"
            input.stopUnconfirmed -> "未收到停止确认，请再次停止或重新同步状态"
            input.stoppedLocked -> "机器人已停止并锁定操控，请先解除停止"
            requestPending -> "正在等待机器人确认"
            input.skillLocked || input.skillBusy -> "动作执行中，摇杆暂时锁定"
            !input.inSession -> "当前没有进行中的控制会话"
            input.appBlocked -> "手柄已接入机器人，掌机暂不能控制"
            input.leaseState == LeaseState.BUSY -> ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE
            input.leaseState != LeaseState.HELD -> ControlLeaseUiPolicy.NO_LEASE_MESSAGE
            body.state != RobotBodyState.INFERENCE ->
                "当前处于「${body.label}」态，请先依次切换至「推理」"
            !mode.hasMode -> if (mode.activePolicy.isBlank()) {
                "机器人未上报运动模式，请等待部署状态"
            } else {
                "当前策略「${mode.activePolicy}」不在支持的运动模式映射中"
            }
            else -> "当前状态不可操控"
        }

        val canRequestState = input.connected &&
            input.inSession &&
            input.leaseState == LeaseState.HELD &&
            !input.appBlocked &&
            !input.safetyModalVisible &&
            !requestPending &&
            !stoppedLike &&
            !protectionBlock &&
            !input.skillLocked &&
            !input.skillBusy &&
            !input.movingInput &&
            !unknown &&
            body.state != RobotBodyState.RESETTING
        val requestRejectReason = when {
            canRequestState -> null
            !input.connected -> "连接已中断，无法请求机器人状态"
            input.safetyModalVisible -> "请先完成首次控制安全须知确认"
            requestPending -> "正在等待机器人确认"
            protectionFailed(input) -> "失能失败，请先排查现场并重新同步状态"
            protectionBlock -> "机器人正在执行报错保护，暂不能切换状态"
            input.stopPending || input.stopUnconfirmed -> "请先完成停止确认"
            input.stoppedLocked -> "已停止锁定，暂不能切换状态"
            input.skillLocked || input.skillBusy -> "动作执行中，暂不能切换状态"
            input.appBlocked -> "手柄已接入机器人，掌机暂不能控制"
            input.leaseState == LeaseState.BUSY -> ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE
            input.leaseState != LeaseState.HELD -> ControlLeaseUiPolicy.NO_LEASE_MESSAGE
            inferenceTerminated != null -> "${inferenceTerminated.title}，请重新启动推理进程"
            unknown -> "机器人状态未知，请先重新同步状态"
            !input.inSession -> "当前没有进行中的控制会话"
            else -> "机器人正在执行状态转换，请稍候"
        }

        val canReturnHome = input.connected &&
            !input.safetyModalVisible &&
            !requestPending &&
            !input.stopPending &&
            !input.stopUnconfirmed &&
            !protectionAny &&
            !input.stoppedLocked &&
            !unknown &&
            !input.skillLocked &&
            !input.skillBusy &&
            !input.movingInput
        val returnHomeRejectReason = when {
            canReturnHome -> null
            input.movingInput -> "机器人运动中，请先停止运动"
            !input.connected -> "连接已中断，请先确认现场安全"
            unknown -> "当前状态异常，请先同步状态或现场排查"
            protectionAny -> "当前状态异常，请先同步状态或现场排查"
            requestPending || input.stopPending -> "正在等待机器人确认，请稍候"
            input.stopUnconfirmed -> "当前状态异常，请先同步状态或现场排查"
            input.stoppedLocked -> "已停止锁定，请先处理停止状态"
            input.skillLocked || input.skillBusy -> "动作执行中，请先结束动作"
            input.safetyModalVisible -> "请先完成安全须知确认"
            else -> "当前状态不可返回首页"
        }

        val viewSwitchEnabled = input.connected &&
            !input.safetyModalVisible &&
            !requestPending &&
            !input.stopPending &&
            !input.stopUnconfirmed &&
            !protectionAny &&
            !input.stoppedLocked &&
            !unknown

        val anomaly = !input.connected || unknown || protectionBlock ||
            input.protectionState == ProtectionState.PROTECTING ||
            input.stopUnconfirmed || input.stoppedLocked || input.stopPending
        val motionActive = canDrive && input.movingInput && !anomaly
        val stage = ControlStageAnimation(
            motionActive = motionActive,
            frozen = !motionActive,
            anomaly = anomaly
        )
        val protectionUi = ProtectionStatePolicy.ui(
            when {
                protectionFailed(input) -> ProtectionState.PROTECT_FAILED
                input.protectionState != ProtectionState.NONE -> input.protectionState
                else -> ProtectionState.NONE
            }
        )
        val alert = when {
            !input.connected -> "连接已中断 · 状态未知"
            input.stopUnconfirmed -> "未收到停止确认 · 请用现场急停"
            protectionFailed(input) -> "失能失败 · 请现场排查"
            input.protectionState == ProtectionState.PROTECTING -> "报错保护处理中 · 操控已锁定"
            input.protectionState == ProtectionState.DISABLED -> "保护完成 · 机器人已失能"
            input.protectionState == ProtectionState.UNKNOWN -> "保护状态未知 · 请重新同步"
            inferenceTerminated != null -> "${inferenceTerminated.title} · 请重新启动推理"
            staleSilent -> null
            body.state == RobotBodyState.STALE -> "状态过期 · 请重新同步"
            unknown -> "状态未知 · 请重新同步"
            input.stoppedLocked -> "已停止 · 操控已锁定"
            input.requestPendingLabel != null -> "正在处理「${input.requestPendingLabel}」"
            else -> null
        }
        return ControlWorkspaceUi(
            input = input,
            body = body,
            step = step,
            mode = mode,
            roles = roles,
            keycapA = keycapA,
            keycapB = keycapB,
            primaryTarget = primaryTarget,
            backTarget = backTarget,
            canDrive = canDrive,
            rejectReason = rejectReason,
            canRequestState = canRequestState,
            requestRejectReason = requestRejectReason,
            canReturnHome = canReturnHome,
            returnHomeRejectReason = returnHomeRejectReason,
            viewSwitchEnabled = viewSwitchEnabled,
            stage = stage,
            protection = protectionUi,
            inferenceTerminated = inferenceTerminated,
            stateErrorVisible = stateErrorVisible,
            staleSyncing = staleSilent,
            alert = alert
        )
    }
}
