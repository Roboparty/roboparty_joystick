// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.RobotBindingStore
import com.gamepad.controller.data.model.AboutIdentity
import com.gamepad.controller.data.model.FullAbout
import com.gamepad.controller.data.model.enums.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyDevicesModelTest {

    private fun binding(
        serial: String,
        host: String = "192.168.60.1",
        port: Int = 9000,
        hostname: String = "",
        model: String = "",
        firmware: String = "",
        boundAt: Long = 0L,
        lastUsedAt: Long = 0L,
        tlsPin: String = "tls-$serial"
    ) = RobotBindingStore.Binding(
        serial = serial,
        softwareSn = "SW-$serial",
        machineId = "M-$serial",
        spkiSha256 = "dev-$serial",
        tlsSpkiSha256 = tlsPin,
        host = host,
        port = port,
        boundAt = boundAt,
        lastUsedAt = lastUsedAt,
        hostname = hostname,
        model = model,
        firmwareVersion = firmware
    )

    private fun currentSummary(): DeviceSummary = DeviceSummaryFactory.from(
        DeviceInfoInput(
            fullAbout = FullAbout(
                identity = AboutIdentity(
                    serial = "SN-1",
                    softwareSn = "SW-SN-1",
                    machineId = "M-SN-1",
                    model = "D-Robotics RDK X5 V1.0",
                    hostname = "rdk-x5"
                ),
                firmwareVersion = null
            ),
            binding = binding("SN-1", hostname = "rdk-x5", model = "D-Robotics RDK X5 V1.0"),
            host = "192.168.50.1",
            port = 9000,
            connectionMode = "WiFi 热点直连",
            connected = true,
            body = RobotBodyStateMapper.map(
                roboparty.v1.Skill.SkillState.newBuilder().setState("disabled").build()
            )
        )
    )

    @Test
    fun `buildState keeps current device out of history and empty states stay real`() {
        val bindings = listOf(
            binding("SN-1", host = "192.168.50.1", hostname = "rdk-x5", model = "RDK X5", boundAt = 20),
            binding("SN-2", host = "192.168.60.2", hostname = "rp-lab-2", model = "RP1.3", firmware = "1.2.3", boundAt = 10)
        )
        val connected = MyDevicesPolicy.buildState(
            connected = true,
            currentSummary = currentSummary(),
            currentBinding = bindings[0],
            bindings = bindings
        )
        assertNotNull(connected.current)
        assertEquals("rdk-x5", connected.current?.displayName)
        assertEquals("SN-1", connected.current?.key)
        assertTrue(connected.current?.connected == true)
        assertEquals(listOf("SN-2"), connected.history.map { it.key })
        assertEquals("rp-lab-2", connected.history.single().displayName)
        assertEquals("型号 RP1.3 · 标识 SW-SN-2 · 固件 1.2.3", connected.history.single().metaLine)
        assertEquals("当前已连接 rdk-x5", connected.subtitle)

        val disconnected = MyDevicesPolicy.buildState(
            connected = false,
            currentSummary = currentSummary(),
            currentBinding = bindings[0],
            bindings = bindings
        )
        assertNull(disconnected.current)
        assertEquals(listOf("SN-1", "SN-2"), disconnected.history.map { it.key })
        assertTrue(disconnected.history.none { it.current || it.connected })
        assertEquals("SN-1", disconnected.activeKey)
        assertEquals("查看设备信息与历史连接记录", disconnected.subtitle)

        val empty = MyDevicesPolicy.buildState(false, null, null, emptyList())
        assertNull(empty.current)
        assertTrue(empty.history.isEmpty())
        assertTrue(empty.bindings.isEmpty())
    }

    @Test
    fun `history tags distinguish recent used, history paired and untrusted record truthfully`() {
        val bindings = listOf(
            binding("SN-1", host = "192.168.50.1", boundAt = 10, lastUsedAt = 500),
            binding("SN-2", host = "192.168.60.2", boundAt = 20, lastUsedAt = 0),
            binding("SN-3", host = "192.168.60.3", boundAt = 15, lastUsedAt = 0, tlsPin = "")
        )
        val state = MyDevicesPolicy.buildState(
            connected = false,
            currentSummary = null,
            currentBinding = bindings[0],
            bindings = bindings
        )
        assertEquals(listOf("SN-1", "SN-2", "SN-3"), state.history.map { it.key })
        assertEquals("最近使用", state.history[0].tag)
        assertTrue(state.history[0].isRecent)
        assertEquals("历史已配对", state.history[1].tag)
        assertFalse(state.history[1].isRecent)
        assertTrue(state.history[1].trusted)
        assertEquals("历史记录", state.history[2].tag)
        assertFalse(state.history[2].trusted)
    }

    @Test
    fun `disconnected in session keeps current device visible with interrupted tag`() {
        val bindings = listOf(
            binding("SN-1", host = "192.168.50.1", hostname = "rdk-x5", boundAt = 20, lastUsedAt = 100),
            binding("SN-2", host = "192.168.60.2", boundAt = 10)
        )
        val state = MyDevicesPolicy.buildState(
            connected = false,
            currentSummary = currentSummary(),
            currentBinding = bindings[0],
            bindings = bindings,
            disconnectedInSession = true
        )
        assertTrue(state.disconnectedInSession)
        assertNotNull(state.current)
        assertEquals("SN-1", state.current?.key)
        assertEquals("连接已中断", state.current?.tag)
        assertFalse(state.current?.connected == true)
        assertTrue(state.current?.disconnectedInSession == true)
        assertEquals(listOf("SN-2"), state.history.map { it.key })
        assertEquals("当前连接已中断 rdk-x5", state.subtitle)
        assertEquals(
            MyDevicesPrimaryActionUi("返回控制", MyDevicesPrimaryAction.RETURN_CONTROL),
            MyDevicesPolicy.currentPrimary(
                connected = false,
                validationError = false,
                inSession = true,
                confirmedInCurrentConnection = true,
                disconnectedInSession = true
            )
        )
    }

    @Test
    fun `current card meta reports speed only as shared unsynced UI label`() {
        val record = MyDevicesPolicy.currentRecord(
            summary = currentSummary(),
            binding = binding("SN-1", host = "192.168.50.1", hostname = "rdk-x5", model = "RDK X5"),
            connected = true
        )
        val meta = MyDevicesPolicy.currentCardMeta(record, "未同步")
        assertTrue(meta.contains("最大速度 未同步"))
        assertFalse(meta.contains("0.8 m/s"))
        assertEquals(record.metaLine, MyDevicesPolicy.currentCardMeta(record, null))
    }

    @Test
    fun `missing metadata is unreported and never invented`() {
        val record = MyDevicesPolicy.recordFromBinding(binding("SN-9", host = "", port = 9000))
        assertEquals("SW-SN-9", record.identifier)
        assertEquals(DeviceSummaryFactory.UNREPORTED, record.displayModel)
        assertEquals(DeviceSummaryFactory.UNREPORTED, record.displayFirmware)
        assertEquals(DeviceSummaryFactory.UNREPORTED, record.addressLine)
        val detail = MyDevicesPolicy.detailModel(record, appVersion = "1.3.0")
        val rows = detail.rows.associate { it.label to it.value }
        assertEquals(DeviceSummaryFactory.UNREPORTED, rows["设备名称"])
        assertEquals(DeviceSummaryFactory.UNREPORTED, rows["型号"])
        assertEquals("SW-SN-9", rows["设备标识"])
        assertEquals(DeviceSummaryFactory.UNREPORTED, rows["固件版本"])
        assertEquals("未连接", rows["连接方式"])
        assertEquals("已绑定本机", rows["配对状态"])
    }

    @Test
    fun `cached real about metadata is shown in history detail`() {
        val record = MyDevicesPolicy.recordFromBinding(
            binding("SN-2", host = "192.168.60.2", hostname = "rp-lab-2", model = "RP1.3", firmware = "1.2.3")
        )
        val detail = MyDevicesPolicy.detailModel(record, appVersion = "1.3.0")
        val rows = detail.rows.associate { it.label to it.value }
        assertEquals("rp-lab-2", rows["设备名称"])
        assertEquals("RP1.3", rows["型号"])
        assertEquals("1.2.3", rows["固件版本"])
        assertEquals("未连接", rows["连接方式"])
    }

    @Test
    fun `current primary action follows validation session and confirmation rules`() {
        assertEquals(
            MyDevicesPrimaryActionUi("查看异常", MyDevicesPrimaryAction.OPEN_VALIDATION_ERROR),
            MyDevicesPolicy.currentPrimary(true, true, true, true)
        )
        assertEquals(
            MyDevicesPrimaryActionUi("返回控制", MyDevicesPrimaryAction.RETURN_CONTROL),
            MyDevicesPolicy.currentPrimary(true, false, true, false)
        )
        assertEquals(
            MyDevicesPrimaryActionUi("进入控制", MyDevicesPrimaryAction.ENTER_CONTROL),
            MyDevicesPolicy.currentPrimary(true, false, false, true)
        )
        assertEquals(
            MyDevicesPrimaryActionUi("确认机器人", MyDevicesPrimaryAction.OPEN_CONFIRM),
            MyDevicesPolicy.currentPrimary(true, false, false, false)
        )
    }

    @Test
    fun `switch decisions gate on connection session safety and disabled body`() {
        val disabled = DeviceSafetySnapshot(
            connected = true,
            bodyState = RobotBodyState.DISABLED,
            bodyLabel = "失能"
        )
        assertEquals(DeviceSwitchDecision.CONFIRM_SWITCH, MyDevicesPolicy.switchDecision(disabled))
        assertEquals(
            DeviceSwitchDecision.CONNECT,
            MyDevicesPolicy.switchDecision(DeviceSafetySnapshot(connected = false))
        )
        assertEquals(
            DeviceSwitchDecision.BLOCK_DISCONNECTED,
            MyDevicesPolicy.switchDecision(disabled.copy(disconnectedInSession = true))
        )
        assertEquals(
            DeviceSwitchDecision.BLOCK_DISCONNECTED,
            MyDevicesPolicy.switchDecision(
                DeviceSafetySnapshot(connected = false, disconnectedInSession = true)
            )
        )
        for (unsafe in listOf(
            disabled.copy(stateUnknown = true),
            disabled.copy(requestPending = true),
            disabled.copy(stopPending = true),
            disabled.copy(stopUnconfirmed = true)
        )) {
            assertEquals(DeviceSwitchDecision.BLOCK_UNSAFE, MyDevicesPolicy.switchDecision(unsafe))
        }
        for (state in listOf(
            RobotBodyState.ENABLED,
            RobotBodyState.RESETTING,
            RobotBodyState.INFERENCE,
            RobotBodyState.UNKNOWN,
            RobotBodyState.STALE
        )) {
            assertEquals(
                DeviceSwitchDecision.BLOCK_NOT_DISABLED,
                MyDevicesPolicy.switchDecision(disabled.copy(bodyState = state))
            )
        }
        // 连接中断优先于状态未知/关闭门禁顺序。
        assertEquals(
            DeviceSwitchDecision.BLOCK_DISCONNECTED,
            MyDevicesPolicy.switchDecision(
                disabled.copy(disconnectedInSession = true, stateUnknown = true)
            )
        )
    }

    @Test
    fun `disconnect decisions match the HTML disconnect guards`() {
        val disabled = DeviceSafetySnapshot(
            connected = true,
            bodyState = RobotBodyState.DISABLED,
            bodyLabel = "失能"
        )
        assertEquals(DeviceDisconnectDecision.CONFIRM, MyDevicesPolicy.disconnectDecision(disabled))
        assertEquals(
            DeviceDisconnectDecision.NONE,
            MyDevicesPolicy.disconnectDecision(DeviceSafetySnapshot(connected = false))
        )
        assertEquals(
            DeviceDisconnectDecision.BLOCK_UNSAFE,
            MyDevicesPolicy.disconnectDecision(disabled.copy(stopUnconfirmed = true))
        )
        assertEquals(
            DeviceDisconnectDecision.BLOCK_NOT_DISABLED,
            MyDevicesPolicy.disconnectDecision(
                disabled.copy(bodyState = RobotBodyState.INFERENCE, bodyLabel = "推理中")
            )
        )
        assertEquals(
            DeviceDisconnectDecision.BLOCK_DISCONNECTED,
            MyDevicesPolicy.disconnectDecision(disabled.copy(disconnectedInSession = true))
        )
        assertEquals(
            DeviceDisconnectDecision.BLOCK_DISCONNECTED,
            MyDevicesPolicy.disconnectDecision(
                DeviceSafetySnapshot(connected = false, disconnectedInSession = true)
            )
        )
    }

    @Test
    fun `switch and disconnect dialogs expose the real gate copy and actions`() {
        assertNull(MyDevicesPolicy.dialogForSwitch(DeviceSwitchDecision.CONNECT, "B", "A"))
        val switchConfirm = MyDevicesPolicy.dialogForSwitch(
            DeviceSwitchDecision.CONFIRM_SWITCH,
            targetName = "rp-lab-2",
            currentName = "rdk-x5",
            targetKey = "SN-2"
        )!!
        assertEquals("切换连接设备", switchConfirm.title)
        assertTrue(switchConfirm.message.contains("rp-lab-2"))
        assertTrue(switchConfirm.message.contains("rdk-x5"))
        assertEquals("断开并连接新设备", switchConfirm.primaryLabel)
        assertEquals(MyDevicesDialogAction.CONFIRM_SWITCH, switchConfirm.primaryAction)
        assertEquals("取消", switchConfirm.secondaryLabel)
        assertEquals("SN-2", switchConfirm.targetKey)

        val notDisabled = MyDevicesPolicy.dialogForSwitch(
            DeviceSwitchDecision.BLOCK_NOT_DISABLED,
            targetName = "B",
            currentName = "A",
            bodyLabel = "推理中"
        )!!
        assertEquals("无法切换设备", notDisabled.title)
        assertTrue(notDisabled.message.contains("推理中"))
        assertEquals("返回控制页", notDisabled.primaryLabel)
        assertEquals(MyDevicesDialogAction.OPEN_CONTROL, notDisabled.primaryAction)

        val disconnect = MyDevicesPolicy.dialogForDisconnect(
            DeviceDisconnectDecision.CONFIRM
        )!!
        assertEquals("断开连接", disconnect.title)
        assertEquals("确认断开", disconnect.primaryLabel)
        assertTrue(disconnect.primaryDanger)
        assertEquals(MyDevicesDialogAction.CONFIRM_DISCONNECT, disconnect.primaryAction)

        val blockedDisconnect = MyDevicesPolicy.dialogForDisconnect(
            DeviceDisconnectDecision.BLOCK_NOT_DISABLED,
            bodyLabel = "已使能"
        )!!
        assertEquals("请先使机器人失能", blockedDisconnect.title)
        assertTrue(blockedDisconnect.message.contains("已使能"))
        assertEquals("留在当前页", blockedDisconnect.secondaryLabel)
        assertEquals(MyDevicesDialogAction.OPEN_CONTROL, blockedDisconnect.primaryAction)
        val disconnectedSwitch = MyDevicesPolicy.dialogForSwitch(
            DeviceSwitchDecision.BLOCK_DISCONNECTED,
            targetName = "B",
            currentName = "A"
        )!!
        assertEquals("机器人连接已中断", disconnectedSwitch.title)
        assertEquals("留在当前页", disconnectedSwitch.secondaryLabel)
        assertEquals("退出控制页", disconnectedSwitch.primaryLabel)
        assertEquals(MyDevicesDialogAction.PROMPT_EXIT_CONTROL, disconnectedSwitch.primaryAction)
        assertTrue(disconnectedSwitch.primaryDanger)

        val disconnected = MyDevicesPolicy.dialogForDisconnect(
            DeviceDisconnectDecision.BLOCK_DISCONNECTED
        )!!
        assertEquals("机器人连接已中断", disconnected.title)
        assertTrue(disconnected.message.contains("不代表机器人已停止、已失能或已释放控制权"))
        assertEquals("留在当前页", disconnected.secondaryLabel)
        assertEquals(MyDevicesDialogAction.DISMISS, disconnected.secondaryAction)
        assertEquals("退出控制页", disconnected.primaryLabel)
        assertEquals(MyDevicesDialogAction.PROMPT_EXIT_CONTROL, disconnected.primaryAction)

        val exitConfirm = MyDevicesPolicy.exitControlConfirmDialog()
        assertEquals("确认退出控制页", exitConfirm.title)
        assertTrue(exitConfirm.message.contains("请务必先确认现场物理安全后再继续"))
        assertEquals("取消", exitConfirm.secondaryLabel)
        assertEquals("已确认现场安全，返回列表", exitConfirm.primaryLabel)
        assertEquals(MyDevicesDialogAction.CONFIRM_EXIT_CONTROL, exitConfirm.primaryAction)
        assertTrue(exitConfirm.primaryDanger)
        assertNull(MyDevicesPolicy.dialogForDisconnect(DeviceDisconnectDecision.NONE))
    }

    @Test
    fun `trust list maps real paired apps and delete rules`() {
        val apps = listOf(
            PairedApp(appKeyId = "own-key", deviceName = "MANGMI AIR X", revoked = false),
            PairedApp(appKeyId = "other-key", deviceName = "", revoked = false),
            PairedApp(appKeyId = "revoked-key", deviceName = "OldPad", revoked = true)
        )
        val state = MyDevicesPolicy.trustFromApps(
            apps = apps,
            ownAppKeyId = "own-key",
            targetKey = "SN-1",
            targetName = "rdk-x5"
        )
        assertEquals("SN-1", state.targetKey)
        assertEquals("rdk-x5", state.targetName)
        assertTrue(state.loaded)
        assertFalse(state.loading)
        assertEquals(3, state.items.size)
        assertEquals(listOf("MANGMI AIR X", "未命名设备", "OldPad"), state.items.map { it.name })
        assertTrue(state.items[0].isCurrentDevice)
        assertTrue(state.items[0].canDelete)
        assertTrue(state.items[1].canDelete)
        assertTrue(state.items[2].revoked)
        assertFalse(state.items[2].canDelete)
        assertEquals("已配对设备：有效 2 台，已吊销 1 台", state.message)

        val busy = MyDevicesPolicy.trustFromApps(
            apps = apps,
            ownAppKeyId = "own-key",
            targetKey = "SN-1",
            targetName = "rdk-x5",
            busyAppKeyId = "other-key"
        )
        assertTrue(busy.items.none { it.canDelete })
        assertEquals("other-key", busy.busyAppKeyId)

        val selfDialog = MyDevicesPolicy.trustDeleteDialog(state.items[0])
        assertEquals("删除已配对设备？", selfDialog.title)
        assertTrue(selfDialog.message.contains("当前掌机设备"))
        assertTrue(selfDialog.message.contains("own-key"))
        val otherDialog = MyDevicesPolicy.trustDeleteDialog(state.items[1])
        assertFalse(otherDialog.message.contains("当前掌机设备"))
        assertTrue(otherDialog.message.contains("other-key"))
    }

    @Test
    fun `trust target resolves to selected current or first binding`() {
        val records = listOf(
            MyDevicesPolicy.recordFromBinding(binding("SN-1")),
            MyDevicesPolicy.recordFromBinding(binding("SN-2"))
        )
        assertEquals("SN-2", MyDevicesPolicy.resolveTrustTarget(records, "SN-2", "SN-1"))
        assertEquals("SN-1", MyDevicesPolicy.resolveTrustTarget(records, "missing", "SN-1"))
        assertEquals("SN-1", MyDevicesPolicy.resolveTrustTarget(records, null, null))
        assertNull(MyDevicesPolicy.resolveTrustTarget(emptyList(), "SN-2", "SN-1"))
    }

    @Test
    fun `home dropdown lists real history and selection follows rules`() {
        val history = listOf(
            MyDevicesPolicy.recordFromBinding(
                binding("SN-2", host = "192.168.60.2", hostname = "rp-lab-2", model = "RP1.3")
            ),
            MyDevicesPolicy.recordFromBinding(binding("SN-3", host = "192.168.60.3"))
        )
        val disconnected = HomeUiModelFactory.derive(
            HomeInput(
                connectionStatus = ConnectionStatus.DISCONNECTED,
                historyDevices = history
            )
        )
        assertEquals("历史设备", disconnected.dropdownLabel)
        assertEquals("2 台历史设备", disconnected.features.first { it.id == HomeFeatureId.DEVICES }.meta)
        assertEquals(
            listOf(DeviceDropdownKind.HISTORY, DeviceDropdownKind.HISTORY, DeviceDropdownKind.SEARCH),
            disconnected.dropdownItems.map { it.kind }
        )
        assertEquals("binding:SN-2", disconnected.dropdownItems[0].key)
        assertEquals("rp-lab-2", disconnected.dropdownItems[0].name)
        assertEquals("已配对", disconnected.dropdownItems[0].badge)
        assertTrue(disconnected.dropdownItems[1].sub.contains("SW-SN-3"))
        assertTrue(disconnected.dropdownItems[1].sub.contains("未上报"))

        var state = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.ToggleDeviceDropdown,
            disconnected
        )
        assertEquals(AppOverlay.DEVICE_DROPDOWN, state.overlay)
        assertEquals(DeviceDropdownKind.HISTORY, state.dropdownFocus)
        assertEquals("binding:SN-2", state.dropdownFocusKey)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.DOWN),
            disconnected
        )
        assertEquals("binding:SN-3", state.dropdownFocusKey)
        state = AppSessionReducer.reduce(
            state,
            AppSessionEvent.MoveFocus(SessionDirection.DOWN),
            disconnected
        )
        assertEquals(DeviceDropdownKind.SEARCH, state.dropdownFocus)
        assertEquals(DROPDOWN_KEY_SEARCH, state.dropdownFocusKey)
        val search = AppSessionReducer.reduce(state, AppSessionEvent.Confirm, disconnected)
        assertEquals(AppRoute.DISCOVER, search.route)
        assertEquals(AppOverlay.NONE, search.overlay)

        val historyClick = AppSessionReducer.reduce(
            AppSessionState(overlay = AppOverlay.DEVICE_DROPDOWN, dropdownFocusKey = "binding:SN-2"),
            AppSessionEvent.Confirm,
            disconnected
        )
        assertEquals(AppOverlay.NONE, historyClick.overlay)
        assertEquals(AppRoute.HOME, historyClick.route)

        val connected = HomeUiModelFactory.derive(
            HomeInput(
                connectionStatus = ConnectionStatus.CONNECTED,
                serverHost = "192.168.50.1",
                serverPort = 9000,
                robotName = "rdk-x5",
                historyDevices = history
            )
        )
        assertEquals(
            listOf(DeviceDropdownKind.CURRENT, DeviceDropdownKind.HISTORY, DeviceDropdownKind.HISTORY, DeviceDropdownKind.SEARCH),
            connected.dropdownItems.map { it.kind }
        )
        assertEquals(DROPDOWN_KEY_CURRENT, connected.dropdownItems.first().key)
        val opened = AppSessionReducer.reduce(
            AppSessionState(),
            AppSessionEvent.ToggleDeviceDropdown,
            connected
        )
        assertEquals("current", opened.dropdownFocusKey)
        val currentControl = AppSessionReducer.reduce(opened, AppSessionEvent.Confirm, connected)
        assertEquals(AppRoute.CONTROL, currentControl.route)
    }
}
