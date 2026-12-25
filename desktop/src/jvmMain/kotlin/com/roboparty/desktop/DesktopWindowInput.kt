// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.roboparty.desktop

import androidx.compose.ui.input.key.Key
import com.gamepad.controller.data.model.DeviceProfile
import com.gamepad.controller.data.model.enums.GamepadButton
import com.gamepad.controller.data.model.packet.AxesState
import com.gamepad.controller.domain.model.RawInput
import com.gamepad.controller.domain.model.RawInputOrigin
import com.gamepad.controller.domain.model.StickMath
import com.gamepad.controller.domain.service.GamepadInputService
import com.gamepad.controller.platform.AppClock
import com.gamepad.controller.platform.AppLogger
import com.gamepad.controller.presentation.ui.TextInputFocusTracker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class DesktopKeyResult(val consumed: Boolean) {
    MAPPED_BUTTON(true),
    MAPPED_AXIS(true),
    IGNORED_UNFOCUSED(false),
    IGNORED_TEXT_FOCUS(false),
    UNMAPPED(false)
}

/**
 * 桌面窗口输入适配器：实现共享 [GamepadInputService]。
 *
 * - 键盘事件由 [handleKeyEvent] 映射为与 Android 相同的 [RawInput]；
 * - 外接手柄快照来自进程级 [DesktopGamepadHub]，只有当前聚焦窗口消费输入；
 * - 窗口失焦时发出取消事件释放全部按住的按键/摇杆，不触发按键动作；
 * - 键盘输入不改变 `hasGamepad`（平板不会因键盘而显示实体键帽）；
 *   掌机内置按键由 [builtInGamepad] 固定为 true。
 */
class DesktopWindowInput(
    val windowId: String,
    private val builtInGamepad: Boolean,
    val hub: DesktopGamepadHub,
    private val logger: AppLogger,
    private val clock: AppClock,
    private val textInputFocus: TextInputFocusTracker
) : GamepadInputService {

    private val _rawInputFlow = MutableStateFlow(RawInput())
    private val _activeDevice = MutableStateFlow(
        if (builtInGamepad) {
            DeviceProfile(deviceId = BUILTIN_DEVICE_ID, name = "Built-in Gamepad")
        } else {
            null
        }
    )
    private val _hasGamepad = MutableStateFlow(builtInGamepad)

    override val activeDevice: StateFlow<DeviceProfile?> = _activeDevice.asStateFlow()
    override val hasGamepad: StateFlow<Boolean> = _hasGamepad.asStateFlow()

    private var callback: ((RawInput) -> Unit)? = null
    private var deviceChangeListener: GamepadInputService.DeviceChangeListener? = null
    private var listening = false

    @Volatile
    private var windowFocused = false
    @Volatile
    private var lastAxes = AxesState.ZERO

    private val keyboardButtons = linkedSetOf<GamepadButton>()
    private val heldStickKeys = linkedSetOf<DesktopStickKey>()
    private val gamepadButtons = mutableMapOf<Int, Set<GamepadButton>>()
    private val gamepadAxes = mutableMapOf<Int, AxesState>()
    private val gamepadProfiles = mutableMapOf<Int, DeviceProfile>()

    private val hubListener: (List<DesktopGamepadSnapshot>) -> Unit = { snapshots ->
        syncSnapshots(snapshots, emitInputs = windowFocused && listening)
    }

    override fun rawInputFlow(): Flow<RawInput> = _rawInputFlow.asStateFlow()

    override fun connectedDevices(): List<DeviceProfile> = buildList {
        if (builtInGamepad) add(DeviceProfile(deviceId = BUILTIN_DEVICE_ID, name = "Built-in Gamepad"))
        addAll(gamepadProfiles.values.sortedBy { it.deviceId })
    }

    override fun startListening() {
        if (listening) return
        listening = true
        hub.addListener(hubListener)
    }

    override fun stopListening() {
        if (!listening) return
        listening = false
        hub.removeListener(hubListener)
        clearHeldState()
        _hasGamepad.value = builtInGamepad
        if (!builtInGamepad) _activeDevice.value = null
    }

    override fun setInputCallback(callback: ((RawInput) -> Unit)?) {
        this.callback = callback
    }

    override fun setDeviceChangeListener(listener: GamepadInputService.DeviceChangeListener?) {
        deviceChangeListener = listener
    }

    override fun releaseAll() {
        clearHeldState()
        lastAxes = AxesState.ZERO
        emit(
            RawInput(
                deviceId = 0,
                axes = AxesState.ZERO,
                eventTime = clock.nowMs(),
                origin = RawInputOrigin.KEYBOARD,
                isCancelEvent = true
            )
        )
    }

    fun setWindowFocused(focused: Boolean) {
        if (windowFocused == focused) return
        windowFocused = focused
        if (focused) {
            // 聚焦瞬间以当前手柄状态为基线，避免把按下中的旧状态当成新按键触发。
            syncSnapshots(hub.currentSnapshots(), emitInputs = false)
            logger.info("DesktopInput", "window=$windowId focus=gained")
        } else {
            logger.info("DesktopInput", "window=$windowId focus=lost release_all=1")
            releaseAll()
        }
    }

    fun isWindowFocused(): Boolean = windowFocused

    fun isTextInputFocused(): Boolean = textInputFocus.isFocused

    fun externalGamepadConnected(): Boolean = gamepadProfiles.isNotEmpty()

    /** 由 Compose 窗口预览键盘事件调用；返回结果用于决定是否消费该按键。 */
    fun handleKeyEvent(key: Key, isDown: Boolean): DesktopKeyResult {
        if (!windowFocused) return DesktopKeyResult.IGNORED_UNFOCUSED
        if (textInputFocus.isFocused) return DesktopKeyResult.IGNORED_TEXT_FOCUS

        val button = DesktopKeyboardMapper.buttonFor(key)
        if (button != null) {
            if (isDown) {
                if (keyboardButtons.add(button)) {
                    _activeDevice.value = DesktopKeyboardMapper.keyboardProfile
                    emitButton(DesktopKeyboardMapper.KEYBOARD_DEVICE_ID, button, true, RawInputOrigin.KEYBOARD)
                }
            } else {
                if (keyboardButtons.remove(button)) {
                    _activeDevice.value = DesktopKeyboardMapper.keyboardProfile
                    emitButton(DesktopKeyboardMapper.KEYBOARD_DEVICE_ID, button, false, RawInputOrigin.KEYBOARD)
                }
            }
            return DesktopKeyResult.MAPPED_BUTTON
        }

        val stickKey = DesktopKeyboardMapper.stickKeyFor(key)
        if (stickKey != null) {
            val before = keyboardAxes()
            if (isDown) heldStickKeys.add(stickKey) else heldStickKeys.remove(stickKey)
            val after = keyboardAxes()
            if (after != before) {
                _activeDevice.value = DesktopKeyboardMapper.keyboardProfile
                lastAxes = after
                emit(
                    RawInput(
                        deviceId = DesktopKeyboardMapper.KEYBOARD_DEVICE_ID,
                        axes = after,
                        eventTime = clock.nowMs(),
                        origin = RawInputOrigin.KEYBOARD
                    )
                )
            }
            return DesktopKeyResult.MAPPED_AXIS
        }
        return DesktopKeyResult.UNMAPPED
    }

    fun statusLine(): String {
        val pressed = heldButtons().sortedBy { it.ordinal }.joinToString(",") { it.name }
            .ifBlank { "none" }
        val textFocus = if (textInputFocus.isFocused) 1 else 0
        val external = gamepadProfiles.isNotEmpty()
        val axes = lastAxes
        return "window=$windowId focused=${if (windowFocused) 1 else 0} " +
            "builtin_gamepad=${if (builtInGamepad) 1 else 0} " +
            "external_gamepad=${if (external) 1 else 0} " +
            "has_gamepad=${if (_hasGamepad.value) 1 else 0} " +
            "text_focus=$textFocus " +
            "devices=${gamepadProfiles.size + if (builtInGamepad) 1 else 0} " +
            "pressed=$pressed " +
            "left_x=${fmt(axes.lx)} left_y=${fmt(axes.ly)} " +
            "right_x=${fmt(axes.rx)} right_y=${fmt(axes.ry)} " +
            "lt=${fmt(axes.lt)} rt=${fmt(axes.rt)}"
    }

    private fun heldButtons(): Set<GamepadButton> = buildSet {
        addAll(keyboardButtons)
        gamepadButtons.values.forEach { addAll(it) }
    }

    private fun keyboardAxes(): AxesState {
        val rawLx = (if (DesktopStickKey.LEFT_RIGHT in heldStickKeys) 1f else 0f) -
            (if (DesktopStickKey.LEFT_LEFT in heldStickKeys) 1f else 0f)
        val rawLy = (if (DesktopStickKey.LEFT_DOWN in heldStickKeys) 1f else 0f) -
            (if (DesktopStickKey.LEFT_UP in heldStickKeys) 1f else 0f)
        val rawRx = (if (DesktopStickKey.RIGHT_RIGHT in heldStickKeys) 1f else 0f) -
            (if (DesktopStickKey.RIGHT_LEFT in heldStickKeys) 1f else 0f)
        val rawRy = (if (DesktopStickKey.RIGHT_DOWN in heldStickKeys) 1f else 0f) -
            (if (DesktopStickKey.RIGHT_UP in heldStickKeys) 1f else 0f)
        val (lx, ly) = StickMath.shape(rawLx, rawLy, DeviceProfile.DEFAULT_DEADZONE)
        val (rx, ry) = StickMath.shape(rawRx, rawRy, DeviceProfile.DEFAULT_DEADZONE)
        return AxesState(lx = lx, ly = ly, rx = rx, ry = ry)
    }

    private fun syncSnapshots(snapshots: List<DesktopGamepadSnapshot>, emitInputs: Boolean) {
        val connected = snapshots.filter { it.connected }
        val connectedIndices = connected.map { it.index }.toSet()
        _hasGamepad.value = builtInGamepad || connectedIndices.isNotEmpty()

        val removedIndices = (gamepadProfiles.keys + gamepadButtons.keys + gamepadAxes.keys) -
            connectedIndices
        removedIndices.forEach { index ->
            val deviceId = DesktopGamepadSnapshot.deviceIdForIndex(index)
            val previousButtons = gamepadButtons.remove(index).orEmpty()
            val previousAxes = gamepadAxes.remove(index) ?: AxesState.ZERO
            if (emitInputs) {
                previousButtons.forEach { button ->
                    emitButton(deviceId, button, false, RawInputOrigin.GAMEPAD)
                }
                if (previousAxes != AxesState.ZERO) {
                    lastAxes = AxesState.ZERO
                    emit(
                        RawInput(
                            deviceId = deviceId,
                            axes = AxesState.ZERO,
                            eventTime = clock.nowMs(),
                            origin = RawInputOrigin.GAMEPAD
                        )
                    )
                }
            }
            gamepadProfiles.remove(index)
            deviceChangeListener?.onDeviceRemoved(deviceId)
        }

        connected.forEach { snapshot ->
            val profile = snapshot.toProfile()
            gamepadProfiles[snapshot.index] = profile
            val shaped = shapeFor(profile, snapshot)
            val previousButtons = gamepadButtons[snapshot.index].orEmpty()
            val previousAxes = gamepadAxes[snapshot.index] ?: AxesState.ZERO
            if (!emitInputs) {
                gamepadButtons[snapshot.index] = snapshot.buttons
                gamepadAxes[snapshot.index] = shaped
                return@forEach
            }
            val deviceId = profile.deviceId
            if (shaped != previousAxes) {
                _activeDevice.value = profile
                lastAxes = shaped
                emit(
                    RawInput(
                        deviceId = deviceId,
                        axes = shaped,
                        eventTime = clock.nowMs(),
                        origin = RawInputOrigin.GAMEPAD
                    )
                )
            }
            val released = previousButtons - snapshot.buttons
            if (released.isNotEmpty()) {
                _activeDevice.value = profile
                released.forEach { emitButton(deviceId, it, false, RawInputOrigin.GAMEPAD) }
            }
            val pressed = snapshot.buttons - previousButtons
            if (pressed.isNotEmpty()) {
                _activeDevice.value = profile
                pressed.forEach { emitButton(deviceId, it, true, RawInputOrigin.GAMEPAD) }
            }
            gamepadButtons[snapshot.index] = snapshot.buttons
            gamepadAxes[snapshot.index] = shaped
        }
    }

    private fun shapeFor(profile: DeviceProfile, snapshot: DesktopGamepadSnapshot): AxesState {
        val (lx, ly) = StickMath.shape(
            snapshot.lx,
            if (profile.invertY) -snapshot.ly else snapshot.ly,
            profile.deadzone
        )
        val (rx, ry) = StickMath.shape(
            snapshot.rx,
            if (profile.invertY) -snapshot.ry else snapshot.ry,
            profile.deadzone
        )
        return AxesState(
            lx = lx,
            ly = ly,
            rx = rx,
            ry = ry,
            lt = snapshot.lt.coerceIn(0f, 1f),
            rt = snapshot.rt.coerceIn(0f, 1f)
        )
    }

    private fun clearHeldState() {
        keyboardButtons.clear()
        heldStickKeys.clear()
        gamepadButtons.clear()
        gamepadAxes.clear()
    }

    private fun emitButton(
        deviceId: Int,
        button: GamepadButton,
        down: Boolean,
        origin: RawInputOrigin
    ) {
        emit(
            RawInput(
                deviceId = deviceId,
                button = button,
                isActionDown = down,
                eventTime = clock.nowMs(),
                origin = origin
            )
        )
    }

    private fun emit(input: RawInput) {
        callback?.invoke(input)
        _rawInputFlow.value = input
    }

    private fun fmt(value: Float): String =
        String.format(Locale.US, "%.2f", value)

    companion object {
        const val BUILTIN_DEVICE_ID = 999
    }
}
