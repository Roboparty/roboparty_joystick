// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.presentation

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gamepad.controller.data.config.ConnectionConfig
import com.gamepad.controller.data.model.BatteryData
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.ImuData
import com.gamepad.controller.data.model.MotorStatusResponse
import com.gamepad.controller.data.model.enums.ConnectionStatus
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.ControlPacket
import com.gamepad.controller.data.service.GamepadInputManager
import com.gamepad.controller.data.service.OtaManager
import com.gamepad.controller.data.service.ReliableActionSender
import com.gamepad.controller.data.service.StickLatencyProbe
import com.gamepad.controller.data.service.WssControlChannel
import com.gamepad.controller.data.settings.SettingsStore
import com.gamepad.controller.domain.model.ActionRequestState
import com.gamepad.controller.domain.model.ControlSnapshot
import com.gamepad.controller.domain.model.FieldGroup
import com.gamepad.controller.domain.model.InputMerger
import com.gamepad.controller.domain.model.InputSourceId
import com.gamepad.controller.domain.model.EstopStatus
import com.gamepad.controller.domain.model.PostureMode
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.StickMath
import com.gamepad.controller.domain.model.TelemetryState
import com.gamepad.controller.domain.model.UiIntent
import com.gamepad.controller.domain.model.UiState
import com.gamepad.controller.domain.service.ControlChannel
import com.gamepad.controller.domain.service.GamepadInputService
import com.gamepad.controller.presentation.state.StickState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

/**
 * 机器人控制 ViewModel
 *
 * MVI 架构核心：
 * - UiState 唯一可信源（StateFlow）
 * - 输入 → 按键状态跟踪 → 节流 → WSS/JSON 发送
 * - Fail-safe：后台 → 急停
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class RobotControlViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val controlChannel: ControlChannel,
    private val gamepadInputService: GamepadInputService,
    private val config: ConnectionConfig,
    private val settingsStore: SettingsStore
) : ViewModel() {

    companion object {
        private const val TAG = "RobotControlVM"
        private const val RECONNECT_BASE_MS = 1_000L
        private const val RECONNECT_MAX_MS = 30_000L
        private const val RECONNECT_MAX_SHIFT = 5  // 1s<<5 = 32s，已超上限，仅防溢出
        private const val STABLE_CONNECTION_MS = 10_000L
    }

    // ==================== UI 状态 ====================

    private val _uiState = MutableStateFlow(
        UiState(
            serverHost = config.control.host,
            serverPort = config.control.port,
            screenOffTimeoutMs = settingsStore.screenOffTimeoutMs
        )
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** 摇杆实时位置：UI 在绘制阶段直读，更新不触发重组 */
    val sticks = StickState()

    private val _telemetry = MutableStateFlow(TelemetryState())
    val telemetry: StateFlow<TelemetryState> = _telemetry.asStateFlow()

    // ==================== 内部状态 ====================

    /** 主线程写、控制线程读的输入快照，整体替换，不做逐字段共享 */
    private val controlSnapshot = AtomicReference(ControlSnapshot())

    /** 每个输入源一份快照；合并结果发布到 [controlSnapshot]。 */
    private val inputMerger = InputMerger()

    /** 虚拟摇杆各组当前是否在拖动，只用来在日志里打一次进出。 */
    private val virtualStickActive = mutableMapOf<FieldGroup, Boolean>()

    init {
        gamepadInputService.setDeviceChangeListener { deviceId ->
            dropSource(InputSourceId.Device(deviceId))
        }
    }

    private var seqCounter = 0L
    private var controlSendJob: Job? = null

    /**
     * 控制线程：组包、JSON 编码、WSS 发送全部离开主线程。
     * 主线程卡顿不再拖慢机器人控制，反之亦然。
     */
    private val controlDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "robot-control").apply { priority = Thread.NORM_PRIORITY + 1 }
    }.asCoroutineDispatcher()

    private val controlScope = CoroutineScope(SupervisorJob() + controlDispatcher)

    private val reconnecting = AtomicBoolean(false)
    private var reconnectJob: Job? = null
    private var connectJob: Job? = null
    private var reconnectAttempt = 0
    private var connectedSinceElapsed = 0L

    // ==================== 技能动作 ====================

    private val actionSender = ReliableActionSender(controlChannel)

    // ==================== OTA 更新 ====================

    val otaManager = OtaManager(
        context = appContext,
        config = config
    )

    /** OTA 状态 */
    val otaState = otaManager.otaState

    /**
     * 检查 OTA 更新
     */
    fun checkOtaUpdate() {
        viewModelScope.launch {
            otaManager.checkForUpdate()
        }
    }

    /**
     * 下载 OTA APK
     */
    fun downloadOtaApk() {
        viewModelScope.launch {
            otaManager.downloadApk()
        }
    }

    /**
     * 安装 OTA APK
     */
    fun installOtaApk() {
        otaManager.installApk()
    }

    /**
     * 当前正在执行的动作ID
     */
    val currentActionId: StateFlow<String?> = actionSender.currentAction

    /**
     * 获取指定动作的状态流
     */
    fun getActionState(actionId: String): StateFlow<ActionRequestState> {
        return actionSender.getActionState(actionId)
    }

    /**
     * 是否有动作正在执行
     */
    fun isActionExecuting(): Boolean {
        return actionSender.isActionExecuting()
    }

    /**
     * 执行技能动作
     */
    fun executeSkillAction(actionId: String) {
        viewModelScope.launch {
            try {
                val success = actionSender.sendAction(actionId)
                Log.i(TAG, "Skill action $actionId result: $success")
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Action rejected: ${e.message}")
            } catch (e: Exception) {
                Log.e(TAG, "Skill action failed: ${e.message}")
            }
        }
    }

    /**
     * 处理技能动作确认（ACK1）
     */
    fun handleSkillActionAckReceived(requestId: String) {
        actionSender.handleAckReceived(requestId)
    }

    /**
     * 处理技能动作执行完成（ACK2）
     */
    fun handleSkillActionAckCompleted(requestId: String, status: String, executionTime: Long) {
        actionSender.handleAckCompleted(requestId, status, executionTime)
    }

    /**
     * 处理电池数据
     */
    fun handleBatteryData(batteryData: BatteryData) {
        _telemetry.update { it.copy(batteryData = batteryData) }
        Log.d(TAG, "Battery data: voltage=${batteryData.voltage}V, soc=${batteryData.soc}%, temp=${batteryData.temp}°C")
    }

    /**
     * 处理 IMU 数据
     */
    fun handleImuData(imuData: ImuData) {
        _telemetry.update { it.copy(imuData = imuData) }
        Log.d(TAG, "IMU data: pitch=${imuData.euler.pitch}°, roll=${imuData.euler.roll}°, yaw=${imuData.euler.yaw}°")
    }

    /**
     * 处理电机数据
     */
    fun handleMotorData(motorResponse: MotorStatusResponse) {
        val motors = motorResponse.toMotorStatusList()
        _telemetry.update {
            it.copy(motors = motors, motorCount = motorResponse.motorCount)
        }
        Log.d(TAG, "Motor data: ${motorResponse.motorCount} motors")
    }

    // ==================== 初始化 ====================

    init {
        setupInputListener()
        setupControlLoop()
        observeConnectionStatus()
        observePendingPairing()
        observeActiveDevice()
        observeTokenValidity()
        setupChannelCallbacks()
    }

    /**
     * 设置通道回调
     */
    private fun setupChannelCallbacks() {
        // 电池数据回调
        val batteryCallback: (BatteryData) -> Unit = { batteryData ->
            handleBatteryData(batteryData)
        }

        // IMU 数据回调
        val imuCallback: (ImuData) -> Unit = { imuData ->
            handleImuData(imuData)
        }

        // 电机数据回调
        val motorCallback: (MotorStatusResponse) -> Unit = { motorResponse ->
            handleMotorData(motorResponse)
        }

        // 技能动作确认回调
        val ackReceivedCallback: (String) -> Unit = { requestId ->
            handleSkillActionAckReceived(requestId)
        }

        val ackCompletedCallback: (String, String, Long) -> Unit = { requestId, status, executionTime ->
            handleSkillActionAckCompleted(requestId, status, executionTime)
        }

        // 设置 WSS 通道回调
        (controlChannel as? WssControlChannel)?.let { wss ->
            wss.onBatteryDataReceived = batteryCallback
            wss.onImuDataReceived = imuCallback
            wss.onMotorDataReceived = motorCallback
            wss.onSkillActionAckReceived = ackReceivedCallback
            wss.onSkillActionAckCompleted = ackCompletedCallback
            // 会话建立后任何非用户主动的断开都由这里兜底重连。
            wss.onSessionLost = { reconnectRobot() }
        }
    }

    private fun setupInputListener() {
        // 使用回调方式保证同步性，避免与 Flow 订阅重复处理
        (gamepadInputService as? GamepadInputManager)?.setInputCallback { input ->
            handleRawInput(input)
        }
    }

    private fun setupControlLoop() {
        val intervalMs = 1000L / config.controlParams.sendFrequencyHz
        controlSendJob = controlScope.launch {
            while (isActive) {
                val start = SystemClock.uptimeMillis()
                sendControlPacket()
                val spent = SystemClock.uptimeMillis() - start
                delay((intervalMs - spent).coerceAtLeast(0L))
            }
        }
    }

    private fun observeConnectionStatus() {
        viewModelScope.launch {
            controlChannel.connectionStatus.collect { status ->
                if (status == ConnectionStatus.CONNECTED) {
                    connectedSinceElapsed = SystemClock.elapsedRealtime()
                } else if (status == ConnectionStatus.DISCONNECTED || status == ConnectionStatus.FAILED) {
                    // 只在连接稳定过之后才清零退避，避免“连上就被踢”把间隔钉在 1s。
                    if (connectedSinceElapsed > 0
                        && SystemClock.elapsedRealtime() - connectedSinceElapsed >= STABLE_CONNECTION_MS) {
                        reconnectAttempt = 0
                    }
                    connectedSinceElapsed = 0L
                }
                _uiState.value = _uiState.value.copy(
                    connectionStatus = status,
                    connectionError = if (status == com.gamepad.controller.data.model.enums.ConnectionStatus.CONNECTED) {
                        null
                    } else {
                        _uiState.value.connectionError
                    }
                )
            }
        }
    }

    private fun observePendingPairing() {
        viewModelScope.launch {
            controlChannel.pendingPairing.collect { identity ->
                _uiState.value = _uiState.value.copy(pendingPairing = identity)
            }
        }
    }

    private fun observeActiveDevice() {
        viewModelScope.launch {
            gamepadInputService.activeDevice.collect { device ->
                _uiState.value = _uiState.value.copy(
                    activeDeviceId = device?.deviceId ?: -1,
                    deviceName = device?.name ?: ""
                )
            }
        }
    }

    private fun observeTokenValidity() {
        viewModelScope.launch {
            controlChannel.isTokenValid.collect { isValid ->
                _uiState.value = _uiState.value.copy(isTokenValid = isValid)
                if (!isValid && controlChannel.isConnected.value) {
                    Log.w(TAG, "Token expired or invalid, attempting reconnection")
                    // 续期没赶上：在服务端 1008 关闭前主动重连
                    reconnectRobot()
                }
            }
        }
    }

    /**
     * 重新连接机器人
     */
    private fun reconnectRobot() {
        if (!reconnecting.compareAndSet(false, true)) return
        reconnectJob = viewModelScope.launch {
            try {
                while (isActive) {
                    Log.i(TAG, "Reconnecting (attempt ${reconnectAttempt + 1})")
                    controlChannel.disconnect()
                    val waitMs = (RECONNECT_BASE_MS shl minOf(reconnectAttempt, RECONNECT_MAX_SHIFT))
                        .coerceAtMost(RECONNECT_MAX_MS)
                    reconnectAttempt++
                    delay(waitMs)
                    // Child of this job: cancelling the reconnect also cancels
                    // an attempt that is still dialling.
                    connectRobotInternal(this@launch).join()
                    if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
                        return@launch
                    }
                }
            } finally {
                reconnectJob = null
                reconnecting.set(false)
            }
        }
    }

    // ==================== Intent 分发 ====================

    fun sendIntent(intent: UiIntent) {
        when (intent) {
            is UiIntent.ConnectRobot -> connectRobot()
            is UiIntent.DisconnectRobot -> disconnectRobot()
            is UiIntent.DeviceChanged -> handleDeviceChanged(intent)
            is UiIntent.Estop -> triggerEstop()
            is UiIntent.EstopRelease -> releaseEstop()
            is UiIntent.PostureChanged -> handlePostureChanged(intent)
            is UiIntent.ServerConfigChanged -> handleServerConfigChanged(intent)
            is UiIntent.ScreenTimeoutChanged -> handleScreenTimeoutChanged(intent)
        }
    }

    // ==================== Intent 处理 ====================

    private fun handleRawInput(input: RawInput) {
        val id = InputSourceId.Device(input.deviceId)
        sticks.markInputSource(id)
        if (input.isAxisEvent) {
            inputMerger.writeAxes(id, input.axes)
            publish()
            StickLatencyProbe.onStateApplied()
        } else if (input.isButtonEvent) {
            val button = input.button!!
            Log.d(TAG, "input[device] button=$button dev=${input.deviceId}")
            if (input.isActionDown) inputMerger.press(id, button) else inputMerger.release(id, button)
            _uiState.value = _uiState.value.copy(
                pressedButtons = publish().buttons,
                lastKeyCode = input.keyCode,
                lastKeySource = input.keySource,
                lastKeyAction = input.keyAction,
                lastKeyButton = button
            )
        }
    }

    /** 合并各输入源，重新发布给控制线程。 */
    private fun publish(): ControlSnapshot {
        val snapshot = inputMerger.current()
        controlSnapshot.set(snapshot)
        sticks.applyAxes(snapshot.axes)
        return snapshot
    }

    /** 某个输入源被移除：只丢它自己的贡献。 */
    private fun dropSource(id: InputSourceId) {
        inputMerger.drop(id)
        _uiState.value = _uiState.value.copy(pressedButtons = publish().buttons)
    }

    private fun handleDeviceChanged(intent: UiIntent.DeviceChanged) {
        if (!intent.isConnected && intent.deviceId == _uiState.value.activeDeviceId) {
            Log.w(TAG, "Active input device disconnected!")
        }
    }

    private fun handlePostureChanged(intent: UiIntent.PostureChanged) {
        _uiState.value = _uiState.value.copy(posture = intent.posture)
        Log.i(TAG, "Posture changed: ${intent.posture.label}")
    }

    private fun handleServerConfigChanged(intent: UiIntent.ServerConfigChanged) {
        _uiState.value = _uiState.value.copy(
            serverHost = intent.host,
            serverPort = intent.port
        )
        Log.i(TAG, "Server config changed: ${intent.host}:${intent.port}")
    }

    private fun handleScreenTimeoutChanged(intent: UiIntent.ScreenTimeoutChanged) {
        settingsStore.screenOffTimeoutMs = intent.timeoutMs
        _uiState.value = _uiState.value.copy(screenOffTimeoutMs = intent.timeoutMs)
        Log.i(TAG, "Screen timeout changed: ${intent.timeoutMs}ms")
    }

    /**
     * 触屏摇杆拖拽 — 更新 UI + 控制通道
     */
    fun onJoystickTouchMove(x: Float, y: Float) = writeVirtualStick(FieldGroup.LEFT_STICK, x, y)

    fun onJoystickTouchRelease() = writeVirtualStick(FieldGroup.LEFT_STICK, 0f, 0f)

    fun onRightJoystickTouchMove(x: Float, y: Float) = writeVirtualStick(FieldGroup.RIGHT_STICK, x, y)

    fun onRightJoystickTouchRelease() = writeVirtualStick(FieldGroup.RIGHT_STICK, 0f, 0f)

    private fun writeVirtualStick(group: FieldGroup, x: Float, y: Float) {
        val id = InputSourceId.Virtual
        sticks.markInputSource(id)
        // 逐轴 clamp 会压扁斜向比例；限幅交给 shape() 的单位圆。
        val (nx, ny) = StickMath.shape(x, y, DeviceProfile.DEFAULT_DEADZONE)
        val active = nx != 0f || ny != 0f
        if (virtualStickActive[group] != active) {
            virtualStickActive[group] = active
            Log.d(TAG, "input[virtual] stick=$group active=$active")
        }
        inputMerger.writeStick(id, group, nx, ny)
        publish()
    }

    // ==================== 连接管理 ====================

    fun connectRobot() {
        if (reconnecting.get()) return
        connectJob = connectRobotInternal()
    }

    private fun connectRobotInternal(
        parent: CoroutineScope = viewModelScope
    ): Job = parent.launch {
        val host = _uiState.value.serverHost
        val port = _uiState.value.serverPort
        _uiState.value = _uiState.value.copy(
            connectionStatus = ConnectionStatus.CONNECTING,
            connectionError = null
        )
        try {
            controlChannel.connect(host, port)
            // The user may have disconnected while the socket was dialling;
            // connect() flips the status before this coroutine resumes.
            ensureActive()
            Log.i(TAG, "Connected to robot at $host:$port")
        } catch (e: CancellationException) {
            controlChannel.disconnect()
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Connect failed: ${e.message}")
            _uiState.value = _uiState.value.copy(
                connectionStatus = ConnectionStatus.FAILED,
                connectionError = e.message
            )
        }
    }

    fun confirmPairing() {
        if (controlChannel.confirmPairing()) {
            _uiState.value = _uiState.value.copy(pendingPairing = null)
            connectRobot()
        }
    }

    fun rejectPairing() {
        controlChannel.rejectPairing()
        _uiState.value = _uiState.value.copy(pendingPairing = null)
    }

    fun disconnectRobot() {
        reconnectJob?.cancel()
        reconnectJob = null
        connectJob?.cancel()
        connectJob = null
        viewModelScope.launch {
            controlChannel.disconnect()
        }
    }

    // ==================== 指令发送 ====================

    /**
     * 构建 ControlPacket 并发送（由通道编码为 protobuf ControlFrame）
     */
    private fun sendControlPacket() {
        val state = _uiState.value
        if (state.connectionStatus != ConnectionStatus.CONNECTED) return
        if (state.isEstopping) return

        // 控制线程只读快照，不与主线程逐字段共享
        val snapshot = controlSnapshot.get()
        val pressed = snapshot.buttons
        val axes = snapshot.axes

        // 截断为小数点后3位，减少数据传输量
        fun Float.truncate3(): Float = (Math.round(this * 1000) / 1000f)

        val packet = ControlPacket(
            timestamp = System.currentTimeMillis(),
            sequence = ++seqCounter,
            leftStickX = axes.lx.truncate3(),
            leftStickY = axes.ly.truncate3(),
            // 左摇杆 X/Y 都取负，修正 RX/RY 方向。
            rightStickX = (-axes.lx).truncate3(),
            rightStickY = (-axes.ly).truncate3(),
            btnA = GamepadButton.A in pressed,
            btnB = GamepadButton.B in pressed,
            btnX = GamepadButton.X in pressed,
            btnY = GamepadButton.Y in pressed,
            btnLb = GamepadButton.LB in pressed,
            btnRb = GamepadButton.RB in pressed,
            // 扳机只发线性轴值：按键在 App 侧折算进 lt/rt。
            btnLt = false,
            btnRt = false,
            lt = axes.lt.truncate3(),
            rt = axes.rt.truncate3(),
            dpadUp = GamepadButton.DPAD_UP in pressed,
            dpadDown = GamepadButton.DPAD_DOWN in pressed,
            dpadLeft = GamepadButton.DPAD_LEFT in pressed,
            dpadRight = GamepadButton.DPAD_RIGHT in pressed
        )

        Log.d(TAG, "Sending control packet, seq=${packet.sequence}")
        controlChannel.sendControl(packet)
    }

    // ==================== 急停 ====================

    private fun triggerEstop() {
        _uiState.value = _uiState.value.copy(
            isEstopping = true,
            estopStatus = EstopStatus.SENDING
        )
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(estopStatus = EstopStatus.WAITING)
                val confirmed = controlChannel.sendEstop()
                if (confirmed) {
                    _uiState.value = _uiState.value.copy(estopStatus = EstopStatus.CONFIRMED)
                    Log.i(TAG, "!!! ESTOP CONFIRMED by server !!!")
                } else {
                    _uiState.value = _uiState.value.copy(estopStatus = EstopStatus.FAILED)
                    Log.w(TAG, "!!! ESTOP sent but no server confirmation !!!")
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(estopStatus = EstopStatus.FAILED)
                Log.e(TAG, "!!! ESTOP FAILED: ${e.message} !!!")
            }
        }
        Log.w(TAG, "!!! ESTOP TRIGGERED !!!")
    }

    private fun releaseEstop() {
        viewModelScope.launch {
            if (controlChannel.clearEstop()) {
                _uiState.value = _uiState.value.copy(
                    isEstopping = false,
                    estopStatus = EstopStatus.IDLE,
                    connectionError = null
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    connectionError = "解除急停失败，请重新连接"
                )
            }
        }
    }

    // ==================== 生命周期 ====================

    fun onPause() {
        // 不再自动触发急停
    }

    fun onResume() {
        gamepadInputService.startListening()
    }

    override fun onCleared() {
        super.onCleared()
        controlSendJob?.cancel()
        controlScope.cancel()
        controlDispatcher.close()
        controlChannel.disconnect()
        // 解除单例持有的 ViewModel 引用，防止内存泄漏
        (gamepadInputService as? GamepadInputManager)?.setInputCallback(null)
        gamepadInputService.setDeviceChangeListener(null)
        gamepadInputService.stopListening()
    }
}
