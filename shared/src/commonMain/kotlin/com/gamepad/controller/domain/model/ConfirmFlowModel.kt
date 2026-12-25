// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.PublicAbout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.roundToInt

/** 确认页四态：T-03 / T-03x / T-03s / T-23。 */
enum class ConfirmPageMode {
    FIRST_CONFIRM,
    VALIDATION_ERROR,
    CURRENT_DEVICE,
    SESSION_ENDED
}

/** 首页快捷 CTA 对应的确认/会话状态；null 表示保持旧版默认（用于纯模型兼容）。 */
enum class HomeConfirmStatus { NOT_CONFIRMED, VALIDATION_ERROR, CONFIRMED }

/** 连接门禁类型。 */
enum class ValidationGateKind { IDENTITY, PROTOCOL, CAPABILITY, SPEED_SYNC }

/**
 * 速度同步状态。
 *
 * 目前 App 尚未接入真实速度下发/回读协议：默认 [Unavailable] 只表示界面按
 * 安全默认上限 0.8 m/s 展示，不伪装已经与机器人完成同步。
 */
sealed interface SpeedSyncState {
    data object Unavailable : SpeedSyncState
    data class Synced(val effectiveMaxSpeedMps: Double) : SpeedSyncState
    data class Failed(
        val detail: String? = null,
        val recoverable: Boolean = true
    ) : SpeedSyncState
}

const val CONFIRM_MIN_PROTOCOL_VERSION = 2
const val CONFIRM_DEFAULT_SPEED_MPS = 0.8
val CONFIRM_REQUIRED_CONTROL_FEATURES: Set<String> = setOf(
    "pair-pin-v2",
    "control-lock-v2",
    "stop-receipt-v2"
)

/** 校验失败原因；永久不兼容（recoverable=false）不提供重试，只允许断开。 */
data class ConfirmGateFailure(
    val kind: ValidationGateKind,
    val title: String,
    val description: String,
    val recoverable: Boolean
)

/** 连接阶段发现的身份/协议门禁失败；由 ViewModel 映射到 T-03x，而不是普通断连。 */
class RobotGateException(val failure: ConfirmGateFailure) :
    IllegalStateException("${failure.title}: ${failure.description}")

object RobotGateFailures {
    fun identityNotBound(): ConfirmGateFailure = ConfirmGateFailure(
        kind = ValidationGateKind.IDENTITY,
        title = "无法确认机器人身份",
        description = "本机没有该机器人的有效安全绑定（缺少 TLS SPKI 指纹），" +
            "为防止连接到未知设备已禁止控制；请重新配对后再连接，或断开连接。",
        recoverable = false
    )

    fun identityUnavailable(detail: String? = null): ConfirmGateFailure {
        val suffix = detail?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
        return ConfirmGateFailure(
            kind = ValidationGateKind.IDENTITY,
            title = "无法确认机器人身份",
            description = "未能读取并校验机器人身份（/identity）$suffix。" +
                "请断开后重新连接；若仍失败请重新配对机器人。",
            recoverable = false
        )
    }

    fun identityTlsDisabled(): ConfirmGateFailure = ConfirmGateFailure(
        kind = ValidationGateKind.IDENTITY,
        title = "无法确认机器人身份",
        description = "机器人未启用 TLS 认证，无法验证设备身份；请检查机器人配置或断开连接。",
        recoverable = false
    )

    fun identityTlsMismatch(): ConfirmGateFailure = ConfirmGateFailure(
        kind = ValidationGateKind.IDENTITY,
        title = "无法确认机器人身份",
        description = "机器人 TLS 证书指纹与本机绑定不一致，可能不是已配对的目标设备；" +
            "请重新配对或断开连接。",
        recoverable = false
    )

    fun identitySpkiMismatch(): ConfirmGateFailure = ConfirmGateFailure(
        kind = ValidationGateKind.IDENTITY,
        title = "无法确认机器人身份",
        description = "机器人设备公钥指纹与本机绑定不一致；请重新配对或断开连接。",
        recoverable = false
    )

    fun protocolIncompatible(
        actual: Int,
        required: Int = CONFIRM_MIN_PROTOCOL_VERSION,
        missingFeatures: List<String> = emptyList()
    ): ConfirmGateFailure {
        val description = if (missingFeatures.isNotEmpty()) {
            "目标设备未声明安全配对协议能力（${missingFeatures.joinToString("、")}），" +
                "暂不支持开始控制；请升级机器人固件或断开连接。"
        } else {
            "目标设备协议版本为 v$actual，需要 v$required 及以上才可开始控制；" +
                "请升级机器人固件后重新连接，或断开连接。"
        }
        return ConfirmGateFailure(
            kind = ValidationGateKind.PROTOCOL,
            title = "协议版本不兼容",
            description = description,
            recoverable = false
        )
    }
}

data class ConfirmGateInput(
    val bindingPresent: Boolean = false,
    val bindingTlsPin: String? = null,
    val bindingDeviceSpki: String? = null,
    val identity: DeviceIdentity? = null,
    val protocolVersion: Int? = null,
    val features: Set<String> = emptySet(),
    val minProtocolVersion: Int = CONFIRM_MIN_PROTOCOL_VERSION,
    val requiredFeatures: Set<String> = CONFIRM_REQUIRED_CONTROL_FEATURES,
    val speedSync: SpeedSyncState = SpeedSyncState.Unavailable
)

/** 身份、协议兼容、最小能力与速度同步门禁（纯逻辑，便于 JVM 单测覆盖）。 */
object RobotValidationGate {

    fun validate(input: ConfirmGateInput): ConfirmGateFailure? =
        identityFailure(input)
            ?: protocolFailure(input)
            ?: capabilityFailure(input)
            ?: speedSyncFailure(input)

    private fun identityFailure(input: ConfirmGateInput): ConfirmGateFailure? {
        if (!input.bindingPresent || input.bindingTlsPin.isNullOrBlank()) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.IDENTITY,
                title = "无法确认机器人身份",
                description = "本机没有该机器人的有效安全绑定（缺少 TLS SPKI 指纹），" +
                    "为防止连接到未知设备已禁止控制；请重新配对后再连接，或断开连接。",
                recoverable = false
            )
        }
        val identity = input.identity
        if (identity == null) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.IDENTITY,
                title = "无法确认机器人身份",
                description = "未能读取并校验机器人身份（/identity）。请断开后重新连接；" +
                    "若仍失败请重新配对机器人。",
                recoverable = false
            )
        }
        if (identity.tlsEnabled != true) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.IDENTITY,
                title = "无法确认机器人身份",
                description = "机器人未启用 TLS 认证，无法验证设备身份；请检查机器人配置或断开连接。",
                recoverable = false
            )
        }
        val expectedTls = input.bindingTlsPin.trim()
        val actualTls = identity.tlsSpkiSha256.orEmpty()
        if (actualTls.isBlank() || actualTls != expectedTls) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.IDENTITY,
                title = "无法确认机器人身份",
                description = "机器人 TLS 证书指纹与本机绑定不一致，可能不是已配对的目标设备；" +
                    "请重新配对或断开连接。",
                recoverable = false
            )
        }
        val expectedSpki = input.bindingDeviceSpki?.trim().orEmpty()
        val actualSpki = identity.spkiSha256.orEmpty()
        if (expectedSpki.isNotEmpty() && (actualSpki.isBlank() || actualSpki != expectedSpki)) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.IDENTITY,
                title = "无法确认机器人身份",
                description = "机器人设备公钥指纹与本机绑定不一致；请重新配对或断开连接。",
                recoverable = false
            )
        }
        return null
    }

    private fun protocolFailure(input: ConfirmGateInput): ConfirmGateFailure? {
        val actual = input.protocolVersion ?: input.identity?.protocolVersion
        val required = input.minProtocolVersion
        if (actual == null || actual < required) {
            val actualText = actual?.let { "v$it" } ?: "未知"
            return ConfirmGateFailure(
                kind = ValidationGateKind.PROTOCOL,
                title = "协议版本不兼容",
                description = "目标设备协议版本为 $actualText，需要 v$required 及以上才可开始控制；" +
                    "请升级机器人固件后重新连接，或断开连接。",
                recoverable = false
            )
        }
        val features = input.features + input.identity?.features.orEmpty()
        val missingPairing = listOf("pair-pin-v2").filterNot { it in features }
        if (missingPairing.isNotEmpty()) {
            return ConfirmGateFailure(
                kind = ValidationGateKind.PROTOCOL,
                title = "协议版本不兼容",
                description = "目标设备未声明安全配对协议能力（${missingPairing.joinToString("、")}），" +
                    "暂不支持开始控制；请升级机器人固件或断开连接。",
                recoverable = false
            )
        }
        return null
    }

    private fun capabilityFailure(input: ConfirmGateInput): ConfirmGateFailure? {
        val features = input.features + input.identity?.features.orEmpty()
        val missing = input.requiredFeatures.filterNot { it in features }.sorted()
        if (missing.isEmpty()) return null
        return ConfirmGateFailure(
            kind = ValidationGateKind.CAPABILITY,
            title = "缺少必要运动能力",
            description = "目标设备未声明必要控制能力：${missing.joinToString("、")}；" +
                "暂无法安全开始控制，请升级机器人固件后重新连接，或断开连接。",
            recoverable = false
        )
    }

    private fun speedSyncFailure(input: ConfirmGateInput): ConfirmGateFailure? {
        val speed = input.speedSync as? SpeedSyncState.Failed ?: return null
        val detail = speed.detail?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
        return ConfirmGateFailure(
            kind = ValidationGateKind.SPEED_SYNC,
            title = "速度设置同步失败",
            description = "无法确认机器人当前生效的移动速度上限$detail，" +
                "请重试或重新连接后再开始控制。",
            recoverable = speed.recoverable
        )
    }
}

data class ConfirmFlowState(
    val mode: ConfirmPageMode = ConfirmPageMode.FIRST_CONFIRM,
    val failure: ConfirmGateFailure? = null,
    val speedSync: SpeedSyncState = SpeedSyncState.Unavailable,
    val connected: Boolean = false,
    val validated: Boolean = false,
    val confirmedInCurrentConnection: Boolean = false,
    val inSession: Boolean = false,
    val sessionEnded: Boolean = false,
    val retrying: Boolean = false
) {
    val canStartControl: Boolean
        get() = connected && validated && failure == null

    val effectiveMaxSpeedMps: Double
        get() = when (val speed = speedSync) {
            is SpeedSyncState.Synced -> speed.effectiveMaxSpeedMps
            else -> CONFIRM_DEFAULT_SPEED_MPS
        }
}

sealed interface ConfirmFlowEvent {
    data object ConnectionBoundary : ConfirmFlowEvent
    data class ValidationCompleted(
        val connected: Boolean,
        val failure: ConfirmGateFailure?,
        val speedSync: SpeedSyncState
    ) : ConfirmFlowEvent
    data object RetryStarted : ConfirmFlowEvent
    data object StartControl : ConfirmFlowEvent
    data object OpenCurrentDevice : ConfirmFlowEvent
    /**
     * 结束控制并进入 T-23。
     * 停止已确认时推理进程已被终止、电机已失能，可跳过对随后可能过期的
     * [robotBodyState] 的失能快照校验；其他路径仍要求确认 DISABLED。
     */
    data class SessionEnded(
        val robotBodyState: RobotBodyState,
        val stopConfirmed: Boolean = false
    ) : ConfirmFlowEvent
    /** 在首次安全须知弹窗中取消（仅失能态允许）：关闭会话态并回到 T-03。 */
    data object CancelSafety : ConfirmFlowEvent
    data object Disconnect : ConfirmFlowEvent
}

/** 过渡期结束控制门禁（完整停止/吊绳/失能流程仍由后续票实现）。 */
enum class EndControlDecision {
    ALLOW,
    BLOCK_DISCONNECTED,
    BLOCK_NOT_IN_SESSION,
    BLOCK_VALIDATION_ERROR,
    BLOCK_ROBOT_UNKNOWN,
    BLOCK_ROBOT_NOT_DISABLED
}

object EndControlSessionPolicy {

    fun decide(
        state: ConfirmFlowState,
        robotBodyState: RobotBodyState,
        stopConfirmed: Boolean = false
    ): EndControlDecision = when {
        state.failure != null || state.mode == ConfirmPageMode.VALIDATION_ERROR ->
            EndControlDecision.BLOCK_VALIDATION_ERROR
        !state.connected -> EndControlDecision.BLOCK_DISCONNECTED
        !state.inSession -> EndControlDecision.BLOCK_NOT_IN_SESSION
        stopConfirmed -> EndControlDecision.ALLOW
        robotBodyState == RobotBodyState.UNKNOWN || robotBodyState == RobotBodyState.STALE ->
            EndControlDecision.BLOCK_ROBOT_UNKNOWN
        robotBodyState != RobotBodyState.DISABLED ->
            EndControlDecision.BLOCK_ROBOT_NOT_DISABLED
        else -> EndControlDecision.ALLOW
    }

    fun message(decision: EndControlDecision, body: RobotBodyStatusUi): String = when (decision) {
        EndControlDecision.ALLOW -> ""
        EndControlDecision.BLOCK_DISCONNECTED ->
            "当前未连接机器人，无法结束控制会话。"
        EndControlDecision.BLOCK_NOT_IN_SESSION ->
            "当前没有进行中的控制会话，无需结束控制。"
        EndControlDecision.BLOCK_VALIDATION_ERROR ->
            "当前设备校验异常，无法进入“控制已结束”；请先排查设备状态或断开连接。"
        EndControlDecision.BLOCK_ROBOT_UNKNOWN ->
            "机器人当前状态为「${body.label}」，尚未确认失能，暂不能进入“控制已结束”；" +
                "请等待状态同步并确认机器人已失能后再试。"
        EndControlDecision.BLOCK_ROBOT_NOT_DISABLED ->
            "机器人当前处于「${body.label}」态，尚未确认失能，暂不能进入“控制已结束”；" +
                "请先使机器人失能并确认后再试。"
    }
}

/** 连接校验完成后是否需要跳转到确认页（重连时不打断控制路由/不丢失会话态）。 */
object ConfirmSessionFlowPolicy {

    fun shouldRouteToConfirmAfterValidation(
        route: AppRoute,
        failure: ConfirmGateFailure?,
        state: ConfirmFlowState
    ): Boolean {
        if (route == AppRoute.CONFIRM) return false
        if (failure != null) return true
        if (route == AppRoute.CONTROL && state.inSession) return false
        if (state.sessionEnded) return false
        return route in setOf(AppRoute.HOME, AppRoute.DISCOVER, AppRoute.CONTROL)
    }
}

/**
 * 确认页纯状态机。
 *
 * 进入会话只由已通过校验的连接触发；校验失败禁止开始控制。永久不兼容失败
 * 的 [ConfirmGateFailure.recoverable] 为 false，界面不显示重试。结束控制保持
 * 连接并进入 T-23；断开连接/新一轮连接边界重置状态。
 */
object ConfirmFlowReducer {
    fun reduce(state: ConfirmFlowState, event: ConfirmFlowEvent): ConfirmFlowState = when (event) {
        is ConfirmFlowEvent.ConnectionBoundary,
        is ConfirmFlowEvent.Disconnect -> ConfirmFlowState()
        is ConfirmFlowEvent.ValidationCompleted -> {
            val failure = event.failure
            val success = failure == null && event.connected
            if (success) {
                val keepInSession = state.inSession
                val keepSessionEnded = !keepInSession && state.sessionEnded
                state.copy(
                    mode = when {
                        keepInSession -> ConfirmPageMode.CURRENT_DEVICE
                        keepSessionEnded -> ConfirmPageMode.SESSION_ENDED
                        else -> ConfirmPageMode.FIRST_CONFIRM
                    },
                    failure = null,
                    speedSync = event.speedSync,
                    connected = true,
                    validated = true,
                    confirmedInCurrentConnection = state.confirmedInCurrentConnection ||
                        keepInSession || keepSessionEnded,
                    inSession = keepInSession,
                    sessionEnded = keepSessionEnded,
                    retrying = false
                )
            } else {
                state.copy(
                    mode = if (failure != null) {
                        ConfirmPageMode.VALIDATION_ERROR
                    } else {
                        ConfirmPageMode.FIRST_CONFIRM
                    },
                    failure = failure,
                    speedSync = event.speedSync,
                    connected = event.connected,
                    validated = false,
                    confirmedInCurrentConnection = false,
                    inSession = false,
                    sessionEnded = false,
                    retrying = false
                )
            }
        }
        is ConfirmFlowEvent.RetryStarted -> if (
            state.mode == ConfirmPageMode.VALIDATION_ERROR &&
            state.failure?.recoverable == true
        ) {
            state.copy(retrying = true)
        } else {
            state
        }
        is ConfirmFlowEvent.StartControl -> if (!state.canStartControl) {
            state
        } else {
            state.copy(
                mode = ConfirmPageMode.CURRENT_DEVICE,
                confirmedInCurrentConnection = true,
                inSession = true,
                sessionEnded = false
            )
        }
        is ConfirmFlowEvent.OpenCurrentDevice -> when {
            state.failure != null -> state.copy(mode = ConfirmPageMode.VALIDATION_ERROR)
            state.sessionEnded -> state.copy(mode = ConfirmPageMode.SESSION_ENDED)
            state.inSession -> state.copy(mode = ConfirmPageMode.CURRENT_DEVICE)
            else -> state.copy(mode = ConfirmPageMode.FIRST_CONFIRM)
        }
        is ConfirmFlowEvent.SessionEnded ->
            if (EndControlSessionPolicy.decide(
                    state,
                    event.robotBodyState,
                    event.stopConfirmed
                ) != EndControlDecision.ALLOW
            ) {
                state
            } else {
                state.copy(
                    mode = ConfirmPageMode.SESSION_ENDED,
                    inSession = false,
                    sessionEnded = true
                )
            }
        is ConfirmFlowEvent.CancelSafety -> if (
            state.mode == ConfirmPageMode.CURRENT_DEVICE &&
            state.inSession &&
            state.canStartControl
        ) {
            state.copy(
                mode = ConfirmPageMode.FIRST_CONFIRM,
                inSession = false,
                sessionEnded = false
            )
        } else {
            state
        }
    }
}

data class ConfirmUiModel(
    val mode: ConfirmPageMode,
    val title: String,
    val subtitle: String,
    val primaryLabel: String,
    val primaryEnabled: Boolean,
    val showError: Boolean,
    val errorTitle: String?,
    val errorDescription: String?,
    val showRetry: Boolean,
    val retryEnabled: Boolean,
    val retrying: Boolean,
    val showStop: Boolean,
    val showDisconnect: Boolean,
    val backToControl: Boolean,
    val currentStateLabel: String,
    val speedLabel: String,
    val speedNote: String?
)

object ConfirmUiModelFactory {

    /** 无 Locale 依赖的一位小数格式化（速度值仅 0.4–1.2 m/s）。 */
    private fun formatTenths(value: Double): String {
        val tenths = (value * 10.0).roundToInt()
        return "${tenths / 10}.${tenths % 10}"
    }

    fun derive(state: ConfirmFlowState, body: RobotBodyStatusUi): ConfirmUiModel {
        val speedLabel = when (val speed = state.speedSync) {
            is SpeedSyncState.Synced ->
                "${formatTenths(speed.effectiveMaxSpeedMps)} m/s"
            is SpeedSyncState.Failed ->
                "${formatTenths(CONFIRM_DEFAULT_SPEED_MPS)} m/s（默认）"
            SpeedSyncState.Unavailable ->
                "${formatTenths(CONFIRM_DEFAULT_SPEED_MPS)} m/s（默认，未同步）"
        }
        val speedNote = if (state.mode == ConfirmPageMode.VALIDATION_ERROR) {
            null
        } else {
            when (val speed = state.speedSync) {
                SpeedSyncState.Unavailable ->
                    "速度同步暂未接入机器人协议：当前仅显示默认上限 0.8 m/s" +
                        "（界面值，尚未向机器人下发或回读）。"
                is SpeedSyncState.Synced ->
                    "当前速度上限 ${formatTenths(speed.effectiveMaxSpeedMps)} m/s" +
                        "（来自速度同步）。"
                is SpeedSyncState.Failed -> null
            }
        }
        val failure = state.failure
        val retrying = state.mode == ConfirmPageMode.VALIDATION_ERROR && state.retrying
        return when (state.mode) {
            ConfirmPageMode.FIRST_CONFIRM -> ConfirmUiModel(
                mode = state.mode,
                title = "确认机器人",
                subtitle = "核对目标设备后即可开始控制",
                primaryLabel = "开始控制",
                primaryEnabled = state.canStartControl && !state.retrying,
                showError = false,
                errorTitle = null,
                errorDescription = null,
                showRetry = false,
                retryEnabled = false,
                retrying = false,
                showStop = false,
                showDisconnect = true,
                backToControl = false,
                currentStateLabel = "${body.label} · 未开始控制",
                speedLabel = speedLabel,
                speedNote = speedNote
            )
            ConfirmPageMode.VALIDATION_ERROR -> ConfirmUiModel(
                mode = state.mode,
                title = "设备校验异常",
                subtitle = "请排查设备状态后重试，或断开连接",
                primaryLabel = "无法开始控制",
                primaryEnabled = false,
                showError = true,
                errorTitle = failure?.title ?: "协议版本不兼容",
                errorDescription = failure?.description
                    ?: "当前设备协议版本不兼容或缺少必要能力，暂不支持开始控制。",
                showRetry = failure?.recoverable == true,
                retryEnabled = failure?.recoverable == true && !retrying,
                retrying = retrying,
                showStop = false,
                showDisconnect = true,
                backToControl = false,
                currentStateLabel = "不可控制",
                speedLabel = speedLabel,
                speedNote = speedNote
            )
            ConfirmPageMode.CURRENT_DEVICE -> ConfirmUiModel(
                mode = state.mode,
                title = "当前设备",
                subtitle = "控制会话进行中",
                primaryLabel = "返回控制",
                primaryEnabled = state.connected && failure == null,
                showError = false,
                errorTitle = null,
                errorDescription = null,
                showRetry = false,
                retryEnabled = false,
                retrying = false,
                showStop = true,
                showDisconnect = true,
                backToControl = true,
                currentStateLabel = body.label,
                speedLabel = speedLabel,
                speedNote = speedNote
            )
            ConfirmPageMode.SESSION_ENDED -> {
                val disabled = body.state == RobotBodyState.DISABLED
                ConfirmUiModel(
                    mode = state.mode,
                    title = "控制已结束",
                    subtitle = if (disabled) {
                        "机器人已失能，连接仍保持"
                    } else {
                        "控制已结束，连接仍保持（机器人状态：${body.label}）"
                    },
                    primaryLabel = "重新开始控制",
                    primaryEnabled = state.canStartControl && !state.retrying,
                    showError = false,
                    errorTitle = null,
                    errorDescription = null,
                    showRetry = false,
                    retryEnabled = false,
                    retrying = false,
                    showStop = false,
                    showDisconnect = true,
                    backToControl = false,
                    currentStateLabel = if (disabled) "已失能" else body.label,
                    speedLabel = speedLabel,
                    speedNote = speedNote
                )
            }
        }
    }
}

enum class ConfirmDisconnectDecision { ALLOW_CONFIRM, BLOCK_NOT_DISABLED, BLOCK_UNKNOWN }

object ConfirmDisconnectPolicy {

    /**
     * 断开前状态检查：永久校验异常必须允许断开；其余进入控制页/确认页后只在
     * 机器人明确上报失能时允许正常断开，状态未知或非失能都拦截并说明原因。
     */
    fun decide(
        state: ConfirmFlowState,
        bodyState: RobotBodyState
    ): ConfirmDisconnectDecision = when {
        state.mode == ConfirmPageMode.VALIDATION_ERROR -> ConfirmDisconnectDecision.ALLOW_CONFIRM
        bodyState == RobotBodyState.DISABLED -> ConfirmDisconnectDecision.ALLOW_CONFIRM
        bodyState == RobotBodyState.UNKNOWN || bodyState == RobotBodyState.STALE ->
            ConfirmDisconnectDecision.BLOCK_UNKNOWN
        else -> ConfirmDisconnectDecision.BLOCK_NOT_DISABLED
    }

    fun title(decision: ConfirmDisconnectDecision): String = when (decision) {
        ConfirmDisconnectDecision.ALLOW_CONFIRM -> "断开连接"
        ConfirmDisconnectDecision.BLOCK_NOT_DISABLED -> "请先使机器人失能"
        ConfirmDisconnectDecision.BLOCK_UNKNOWN -> "暂时无法断开连接"
    }

    fun message(
        state: ConfirmFlowState,
        decision: ConfirmDisconnectDecision,
        body: RobotBodyStatusUi
    ): String = when (decision) {
        ConfirmDisconnectDecision.ALLOW_CONFIRM -> when {
            body.state == RobotBodyState.DISABLED ->
                "机器人当前已处于失能态。断开连接后将释放本终端控制权，其他终端可重新连接该机器人。"
            state.mode == ConfirmPageMode.VALIDATION_ERROR ->
                "当前设备校验未通过，无法开始控制。断开连接将释放本终端会话，其他终端可重新连接该机器人。"
            else ->
                "断开连接后将释放本终端会话，其他终端可重新连接该机器人。"
        }
        ConfirmDisconnectDecision.BLOCK_NOT_DISABLED ->
            "机器人当前处于「${body.label}」态。请先返回控制页切换到「失能」，待机器人确认后再断开连接。"
        ConfirmDisconnectDecision.BLOCK_UNKNOWN ->
            "机器人当前状态为「${body.label}」，尚未确认失能。请先重新同步状态或等待状态恢复后再断开连接。"
    }
}

/** 设备真实信息摘要：只从 about / identity / 绑定等真实来源推导，缺失不伪造。 */
data class DeviceInfoInput(
    val fullAbout: FullAbout? = null,
    val publicAbout: PublicAbout? = null,
    val identity: DeviceIdentity? = null,
    val binding: RobotBindingStore.Binding? = null,
    val host: String = "",
    val port: Int = 9000,
    val connectionMode: String = "",
    val connected: Boolean = false,
    val appVersion: String = "",
    val body: RobotBodyStatusUi = RobotBodyStatusUi(
        RobotBodyState.UNKNOWN,
        "状态未知",
        "尚未收到机器人本体状态"
    ),
    val batterySocPercent: Float? = null
)

data class DeviceSummary(
    val name: String,
    val model: String,
    val identifier: String,
    val serial: String,
    val softwareSn: String,
    val machineId: String,
    val firmwareVersion: String?,
    val protocolVersion: Int?,
    val features: List<String>,
    val serverVersion: String?,
    val hardwareReady: Boolean?,
    val hardwareModules: List<Pair<String, Boolean>>,
    val hardwareProduct: List<Pair<String, String>>,
    val spkiFingerprint: String?,
    val linkLabel: String,
    val bindingPresent: Boolean,
    val host: String,
    val port: Int,
    val appVersion: String,
    val currentStateLabel: String,
    val batteryLabel: String?
)

object DeviceSummaryFactory {
    const val UNREPORTED = "未上报"

    fun from(input: DeviceInfoInput): DeviceSummary {
        val fullIdentity = input.fullAbout?.identity
        val model = firstNonBlank(
            fullIdentity?.model,
            input.identity?.model,
            input.publicAbout?.model,
            input.binding?.model
        ) ?: UNREPORTED
        val name = firstNonBlank(
            fullIdentity?.hostname,
            input.identity?.hostname,
            input.binding?.hostname
        ) ?: UNREPORTED
        val serial = firstNonBlank(
            fullIdentity?.serial,
            input.identity?.serial,
            input.binding?.serial
        ).orEmpty()
        val softwareSn = firstNonBlank(
            fullIdentity?.softwareSn,
            input.binding?.softwareSn
        ).orEmpty()
        val machineId = firstNonBlank(
            fullIdentity?.machineId,
            input.identity?.machineId,
            input.binding?.machineId
        ).orEmpty()
        val identifier = firstNonBlank(softwareSn, serial, machineId) ?: UNREPORTED
        val firmware = firstNonBlank(
            input.fullAbout?.firmwareVersion,
            input.binding?.firmwareVersion
        )
        val protocol = input.fullAbout?.protocolVersion
            ?: input.identity?.protocolVersion
            ?: input.publicAbout?.protocolVersion
        val features = (input.fullAbout?.features
            ?: input.publicAbout?.features
            ?: input.identity?.features.orEmpty())
            .filter { it.isNotBlank() }
            .distinct()
        val serverVersion = firstNonBlank(
            input.fullAbout?.serverVersion,
            input.publicAbout?.serverVersion
        )
        val hardware = input.fullAbout?.hardware
        val hardwareReady = if (input.fullAbout != null) hardware?.ready else null
        val modules = hardware?.status?.entries
            ?.map { it.key to it.value }
            .orEmpty()
        val product = input.fullAbout?.product?.entries
            ?.map { entry ->
                entry.key to ((entry.value as? JsonPrimitive)?.contentOrNull ?: entry.value.toString())
            }
            .orEmpty()
        val spki = firstNonBlank(
            input.fullAbout?.keys?.spkiSha256,
            input.identity?.spkiSha256
        )
        val link = firstNonBlank(input.connectionMode)
            ?: if (input.connected) "网络连接" else "未连接"
        val host = firstNonBlank(input.binding?.host, input.host).orEmpty()
        val port = input.binding?.port?.takeIf { it > 0 } ?: input.port
        val battery = input.batterySocPercent
            ?.takeIf { input.connected && it >= 0f }
            ?.let { "${it.roundToInt()}%" }
        return DeviceSummary(
            name = name,
            model = model,
            identifier = identifier,
            serial = serial,
            softwareSn = softwareSn,
            machineId = machineId,
            firmwareVersion = firmware,
            protocolVersion = protocol,
            features = features,
            serverVersion = serverVersion,
            hardwareReady = hardwareReady,
            hardwareModules = modules,
            hardwareProduct = product,
            spkiFingerprint = spki,
            linkLabel = link,
            bindingPresent = input.binding != null,
            host = host,
            port = port,
            appVersion = input.appVersion.ifBlank { UNREPORTED },
            currentStateLabel = input.body.label,
            batteryLabel = battery
        )
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()
}

data class DeviceDetailRow(
    val label: String,
    val value: String,
    val unavailable: Boolean = false
)

data class DeviceDetailModel(
    val title: String,
    val rows: List<DeviceDetailRow>
)

/** 设备详情模态的展示行：核心字段缺失显示“未上报”，可选字段无数据时不展示。 */
object DeviceDetailModelFactory {

    fun from(summary: DeviceSummary): DeviceDetailModel {
        val unreported = DeviceSummaryFactory.UNREPORTED
        val rows = buildList {
            add(row("设备名称", summary.name, summary.name == unreported))
            add(row("型号", summary.model, summary.model == unreported))
            add(row("设备标识", summary.identifier, summary.identifier == unreported))
            add(row("固件版本", summary.firmwareVersion ?: unreported, summary.firmwareVersion == null))
            add(row("连接方式", summary.linkLabel))
            add(row("当前状态", summary.currentStateLabel))
            add(row(
                "协议版本",
                summary.protocolVersion?.let { "v$it" } ?: unreported,
                summary.protocolVersion == null
            ))
            add(row(
                "能力",
                summary.features.joinToString(", ").ifBlank { unreported },
                summary.features.isEmpty()
            ))
            add(row(
                "配对状态",
                if (summary.bindingPresent) "已绑定本机" else "未找到本机绑定",
                !summary.bindingPresent
            ))
            add(row(
                "机器人地址",
                if (summary.host.isBlank()) unreported else "${summary.host}:${summary.port}",
                summary.host.isBlank()
            ))
            add(row("App 版本", summary.appVersion))
            if (summary.serial.isNotBlank() && summary.serial != summary.identifier) {
                add(row("序列号", summary.serial))
            }
            if (summary.softwareSn.isNotBlank() && summary.softwareSn != summary.identifier) {
                add(row("软件序列号", summary.softwareSn))
            }
            if (summary.machineId.isNotBlank() && summary.machineId != summary.identifier) {
                add(row("机器 ID", summary.machineId))
            }
            summary.hardwareReady?.let { ready ->
                add(row("硬件状态", if (ready) "就绪" else "未就绪", unavailable = !ready))
            }
            if (summary.hardwareModules.isNotEmpty()) {
                add(row(
                    "硬件模块",
                    summary.hardwareModules.joinToString("  ") {
                        "${it.first}: ${if (it.second) "正常" else "不可用"}"
                    }
                ))
            }
            if (summary.hardwareProduct.isNotEmpty()) {
                add(row(
                    "硬件配置",
                    summary.hardwareProduct.joinToString(" · ") { "${it.first}=${it.second}" }
                ))
            }
            summary.serverVersion?.let { add(row("服务版本", it)) }
            summary.spkiFingerprint?.let { fingerprint ->
                add(row(
                    "设备公钥指纹",
                    if (fingerprint.length > 16) "${fingerprint.take(16)}…" else fingerprint
                ))
            }
            summary.batteryLabel?.let { add(row("当前电量", it)) }
        }
        val title = if (summary.name == unreported) "机器人 · 设备详情" else "${summary.name} · 设备详情"
        return DeviceDetailModel(title = title, rows = rows)
    }

    private fun row(label: String, value: String, unavailable: Boolean = false) =
        DeviceDetailRow(label = label, value = value, unavailable = unavailable)
}
