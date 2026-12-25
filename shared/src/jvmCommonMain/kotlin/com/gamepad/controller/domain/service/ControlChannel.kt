// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.service

import com.gamepad.controller.data.model.DeviceIdentity
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.domain.model.LeaseState
import com.gamepad.controller.domain.model.TakeoverOutcome
import com.gamepad.controller.domain.model.TakeoverRequest
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillCommandResult
import roboparty.v1.Skill.SkillEvent
import roboparty.v1.Skill.SkillState
import roboparty.v1.Status.Notice
import roboparty.v1.Status.RobotStatus

/** Server stop receipt stage mapped from StopAck (including immediate received ack). */
enum class StopReceiptStage { RECEIVED, STOPPED, FAILED, CLEARED }

data class StopReceipt(
    val requestId: String,
    val stage: StopReceiptStage,
    val status: String,
    val confirmed: Boolean = false,
    val softwareStopped: Boolean = false,
    val motorState: String = "unknown",
    val estopState: String = "unknown",
    val reason: String = "",
    val receivedAtMs: Long = 0L,
    val confirmedAtMs: Long = 0L
)

/**
 * 控制通道接口 — WSS 实现（rp_server /ws）
 *
 * 职责：
 * - App 配对密钥挑战-响应认证（ECDSA-P256）
 * - 控制租约（lease.acquire/heartbeat）
 * - 高频发送摇杆/按键数据（50Hz，protobuf 二进制帧）
 * - 心跳保活与断线重连
 */
interface ControlChannel {

    /**
     * 通道连接状态
     */
    val isConnected: StateFlow<Boolean>

    /**
     * 详细连接状态（用于 UI 展示）
     */
    val connectionStatus: StateFlow<ConnectionStatus>

    /**
     * 本次连接在固定 TLS pin 下读取并校验通过的机器人身份（/identity）。
     * 断线/重置后为 null；仅身份校验通过后才会有值。
     */
    val identity: StateFlow<DeviceIdentity?>

    /**
     * 连接协商到的协议版本（/identity、auth_result 与 ConnResponse 一致时取服务端值）。
     * 用于确认页协议门禁和异常原因展示；断线后为 null。
     */
    val negotiatedProtocolVersion: StateFlow<Int?>

    /**
     * 认证 Token（挑战-响应通过后获取）
     */
    val token: StateFlow<String?>

    /**
     * Token 是否有效（未过期）
     */
    val isTokenValid: StateFlow<Boolean>

    /**
     * 是否持有控制租约（租约在第一帧控制指令时才申请）
     */
    val hasLease: Boolean

    /**
     * 租约现状（持有 / 被别的控制端占用 / 已失去）
     */
    val leaseState: StateFlow<LeaseState>

    /**
     * 机器人当前状态（路由 / 手柄 / 推理），服务端每次变化整份重推；断线后为 null
     */
    val status: StateFlow<RobotStatus?>

    /**
     * 已收到的通知，最新在前，最多 50 条
     */
    val notices: StateFlow<List<Notice>>

    /**
     * 当前连接协商到的服务端能力（来自 ConnResponse.features / auth_result）。
     * 断线后清空；技能库按 `skill-direct-v1` 判断是否可用。
     */
    val features: StateFlow<Set<String>>

    /**
     * 机器人当前的真实技能目录；仅含服务端筛选后的 motion 条目。断线后为 null
     */
    val skillCatalog: StateFlow<SkillCatalog?>

    /**
     * 机器人当前裁剪后的技能状态快照（当前/选中动作、真实进度等）。
     * 服务端 5 Hz 持续推送，断线后为 null
     */
    val skillState: StateFlow<SkillState?>

    /**
     * 机器人 /robot_events 过滤后的技能异步结果事件（辅助错误/终态提示）。
     * 不保存历史，仅实时分发；状态仍以 [skillState] 快照为准。
     */
    val skillEvents: SharedFlow<SkillEvent>

    /**
     * 发送技能执行请求并等待同步 SkillCommandResult；断线/超时返回 null。
     */
    suspend fun executeSkill(skillId: String): SkillCommandResult?

    /**
     * 发送技能中止/返回请求并等待同步 SkillCommandResult；断线/超时返回 null。
     */
    suspend fun abortSkill(): SkillCommandResult?

    /** 别的已配对掌机请求接管时，上一台（当前控制者）收到的确认请求。 */
    val takeoverRequest: StateFlow<TakeoverRequest?>

    /** 当前设备作为请求方的占用/等待/确认/拒绝/超时状态。 */
    val takeoverOutcome: StateFlow<TakeoverOutcome?>

    /**
     * 检查 Token 是否有效
     *
     * @return true 如果 token 存在且未过期
     */
    fun checkTokenValidity(): Boolean

    /** 首次连接发现的新机器人身份，等待用户确认绑定。 */
    val pendingPairing: StateFlow<DeviceIdentity?>

    /** 确认绑定当前待确认的机器人。 */
    fun confirmPairing(): Boolean

    /** 取消本次绑定。 */
    fun rejectPairing()

    /** 当前控制者确认/拒绝下一台设备的接管请求。 */
    fun respondTakeover(requestId: String, accept: Boolean): Boolean

    /** 释放控制权：保持连接和遥测，停止发送控制帧并抑制自动重新申请，直到再次请求。 */
    fun releaseControl()

    /** 重新获取控制权（清除释放/拒绝后的本地抑制并申请租约）。 */
    fun requestControl()

    /**
     * 连接到机器人 /ws
     *
     * 1. 读取 /identity 并校验 SN/设备密钥绑定
     * 2. auth_request → challenge → challenge_response（ECDSA-P256）
     * 3. auth_result 保存 JWT
     * 4. 租约推迟到第一帧控制指令时才申请（lease.acquire）
     *
     * @param host 机器人 IP 地址
     * @param port rp_server 端口（默认 9000）
     */
    suspend fun connect(host: String, port: Int)

    /**
     * 用已钉住的 pin 探测某地址是不是同一台机器人。
     *
     * 只读一次 /identity（短超时）并校验 TLS 证书 pin，不建立控制连接、不改连接
     * 状态；协议版本、SN、设备密钥由 [connect] 再校验。未配对时没有 pin，返回 false。
     */
    suspend fun probe(host: String, port: Int): Boolean

    /**
     * 断开 WebSocket 连接
     */
    fun disconnect()

    /**
     * 发送控制指令（50Hz）
     *
     * 将 ControlPacket 编码为 protobuf `ControlFrame`；鉴权用会话 token，帧里不带 token。
     */
    fun sendControl(packet: ControlPacket)

    /**
     * 所有停止请求回执（已收到/已停止/失败/已清除）。停止阶段由上层纯模型归约；
     * 回执带 request_id，用于忽略延迟的旧回包。
     */
    val stopReceipts: SharedFlow<StopReceipt>

    /** 发送软件停止请求（不阻塞）；回执从 [stopReceipts] 推送。 */
    fun requestStop(requestId: String): Boolean

    /** 请求立即重发机器人状态快照（真实重新同步，不清除未知/保护标志）。 */
    fun requestStateResync(requestId: String): Boolean

    /**
     * 发送软件停止并锁存，等待服务器 StopAck 确认。
     *
     * @return 是否收到服务器确认
     */
    suspend fun sendEstop(): Boolean

    /**
     * 清除服务器端锁存的软件停止，并重新申请控制权。
     *
     * @return 是否清除并重新获得控制权
     */
    suspend fun clearEstop(): Boolean = false

    /**
     * 请求机器人启动推理（PolicyCommand ACTION_START）。
     *
     * 只发命令，不等结果：启动成败通过 [status] 的 inference 推回来。
     *
     * @param name 策略名；空串由调用方兜底
     */
    fun sendPolicyStart(name: String)

    /**
     * 释放资源
     */
    fun destroy()
}
