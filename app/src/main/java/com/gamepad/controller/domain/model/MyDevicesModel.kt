// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.auth.PairedApp
import com.gamepad.controller.data.auth.RobotBindingStore

/** 我的设备/首页下拉使用的一台真实机器人记录（本机绑定 + 最近一次真实关于信息）。 */
data class MyDeviceRecord(
    val key: String,
    val name: String? = null,
    val model: String? = null,
    val identifier: String = "",
    val serial: String = "",
    val softwareSn: String = "",
    val machineId: String = "",
    val firmwareVersion: String? = null,
    val host: String = "",
    val port: Int = RobotBindingStore.DEFAULT_PORT,
    val boundAt: Long = 0L,
    val trusted: Boolean = true,
    val current: Boolean = false,
    val connected: Boolean = false
) {
    val displayName: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: identifier.takeIf { it.isNotBlank() }
            ?: host.takeIf { it.isNotBlank() }
            ?: "机器人"

    val displayModel: String
        get() = model?.takeIf { it.isNotBlank() } ?: DeviceSummaryFactory.UNREPORTED

    val displayIdentifier: String
        get() = identifier.takeIf { it.isNotBlank() } ?: DeviceSummaryFactory.UNREPORTED

    val displayFirmware: String
        get() = firmwareVersion?.takeIf { it.isNotBlank() } ?: DeviceSummaryFactory.UNREPORTED

    val tag: String
        get() = when {
            current && connected -> "已连接"
            trusted -> "已配对"
            else -> "历史记录"
        }

    val metaLine: String
        get() = "型号 $displayModel · 标识 $displayIdentifier · 固件 $displayFirmware"

    val addressLine: String
        get() = if (host.isBlank()) DeviceSummaryFactory.UNREPORTED else "$host:$port"
}

/** 我的设备页一次渲染状态：当前设备与历史设备严格分离，不伪造未绑定设备。 */
data class MyDevicesState(
    val connected: Boolean = false,
    val current: MyDeviceRecord? = null,
    val history: List<MyDeviceRecord> = emptyList(),
    val bindings: List<MyDeviceRecord> = emptyList(),
    /** 当前绑定选择（本机 active binding），用于离线时默认信任列表目标。 */
    val activeKey: String? = null,
    val subtitle: String = "查看设备信息与历史连接记录"
)

/** 当前设备卡主按钮的纯状态规则（与 HTML MY-DEVICES / T-03 家族一致）。 */
enum class MyDevicesPrimaryAction { OPEN_VALIDATION_ERROR, OPEN_CONFIRM, ENTER_CONTROL, RETURN_CONTROL }

data class MyDevicesPrimaryActionUi(
    val label: String,
    val action: MyDevicesPrimaryAction
)

/** 切换/断开前看到的安全快照；字段全部来自真实连接、停止、状态请求与本机状态。 */
data class DeviceSafetySnapshot(
    val connected: Boolean = false,
    val disconnectedInSession: Boolean = false,
    val stateUnknown: Boolean = false,
    val requestPending: Boolean = false,
    val stopPending: Boolean = false,
    val stopUnconfirmed: Boolean = false,
    val bodyState: RobotBodyState = RobotBodyState.UNKNOWN,
    val bodyLabel: String = RobotBodyStateMapper.LABEL_UNKNOWN
)

enum class DeviceSwitchDecision {
    CONNECT,
    CONFIRM_SWITCH,
    BLOCK_DISCONNECTED,
    BLOCK_UNSAFE,
    BLOCK_NOT_DISABLED
}

enum class DeviceDisconnectDecision {
    NONE,
    CONFIRM,
    BLOCK_DISCONNECTED,
    BLOCK_UNSAFE,
    BLOCK_NOT_DISABLED
}

enum class MyDevicesDialogKind {
    SWITCH_CONFIRM,
    SWITCH_BLOCK_DISCONNECTED,
    SWITCH_BLOCK_UNSAFE,
    SWITCH_BLOCK_NOT_DISABLED,
    DISCONNECT_CONFIRM,
    DISCONNECT_BLOCK_DISCONNECTED,
    DISCONNECT_BLOCK_UNSAFE,
    DISCONNECT_BLOCK_NOT_DISABLED
}

enum class MyDevicesDialogAction {
    DISMISS,
    CONFIRM_SWITCH,
    CONFIRM_DISCONNECT,
    OPEN_CONTROL
}

data class MyDevicesDialogState(
    val kind: MyDevicesDialogKind,
    val title: String,
    val message: String,
    val primaryLabel: String,
    val primaryDanger: Boolean = false,
    val primaryAction: MyDevicesDialogAction,
    val secondaryLabel: String? = null,
    val secondaryAction: MyDevicesDialogAction = MyDevicesDialogAction.DISMISS,
    val targetKey: String? = null
)

/** 机器人信任设备列表的一条真实记录（来自 /api/pairing/apps）。 */
data class TrustedDeviceItem(
    val appKeyId: String,
    val name: String,
    val revoked: Boolean = false,
    val isCurrentDevice: Boolean = false,
    val canDelete: Boolean = false
) {
    val stateLabel: String get() = if (revoked) "已吊销" else "有效"
}

data class TrustedDevicesState(
    val targetKey: String? = null,
    val targetName: String? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val items: List<TrustedDeviceItem> = emptyList(),
    val message: String? = null,
    val error: String? = null,
    val busyAppKeyId: String? = null
)

data class TrustedDeleteDialog(
    val title: String,
    val message: String,
    val primaryLabel: String = "删除/吊销",
    val secondaryLabel: String = "取消"
)

object MyDevicesPolicy {

    fun recordFromBinding(
        binding: RobotBindingStore.Binding,
        current: Boolean = false,
        connected: Boolean = false
    ): MyDeviceRecord {
        val identifier = listOf(binding.softwareSn, binding.serial, binding.machineId)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .ifBlank { "${binding.host}:${binding.port}" }
        return MyDeviceRecord(
            key = RobotBindingStore.bindingKey(binding),
            name = binding.hostname.takeIf { it.isNotBlank() },
            model = binding.model.takeIf { it.isNotBlank() },
            identifier = identifier,
            serial = binding.serial,
            softwareSn = binding.softwareSn,
            machineId = binding.machineId,
            firmwareVersion = binding.firmwareVersion.takeIf { it.isNotBlank() },
            host = binding.host,
            port = binding.port,
            boundAt = binding.boundAt,
            trusted = true,
            current = current,
            connected = connected
        )
    }

    fun currentRecord(
        summary: DeviceSummary,
        binding: RobotBindingStore.Binding?,
        connected: Boolean
    ): MyDeviceRecord {
        val unreported = DeviceSummaryFactory.UNREPORTED
        val identifier = listOf(
            summary.identifier.takeUnless { it == unreported }.orEmpty(),
            summary.softwareSn,
            summary.serial,
            summary.machineId
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val key = binding?.let { RobotBindingStore.bindingKey(it) }
            ?: summary.serial.takeIf { it.isNotBlank() }
            ?: identifier.takeIf { it.isNotBlank() }
            ?: "${summary.host}:${summary.port}"
        return MyDeviceRecord(
            key = key,
            name = summary.name.takeUnless { it == unreported },
            model = summary.model.takeUnless { it == unreported },
            identifier = identifier,
            serial = summary.serial,
            softwareSn = summary.softwareSn,
            machineId = summary.machineId,
            firmwareVersion = summary.firmwareVersion,
            host = summary.host,
            port = summary.port,
            boundAt = binding?.boundAt ?: 0L,
            trusted = summary.bindingPresent || binding != null,
            current = connected,
            connected = connected
        )
    }

    fun buildState(
        connected: Boolean,
        currentSummary: DeviceSummary?,
        currentBinding: RobotBindingStore.Binding?,
        bindings: List<RobotBindingStore.Binding>
    ): MyDevicesState {
        val bindingRecords = bindings.map { binding ->
            val isCurrentBinding = currentBinding != null &&
                RobotBindingStore.bindingKey(binding) == RobotBindingStore.bindingKey(currentBinding)
            recordFromBinding(
                binding = binding,
                current = connected && isCurrentBinding,
                connected = connected && isCurrentBinding
            )
        }
        val current = if (connected) {
            when {
                currentSummary != null -> currentRecord(currentSummary, currentBinding, true)
                currentBinding != null -> recordFromBinding(currentBinding, true, true)
                else -> null
            }
        } else {
            null
        }
        val history = bindingRecords
            .filterNot { record -> current != null && isSameDevice(record, current) }
            .sortedByDescending { it.boundAt }
        val subtitle = if (connected && current != null) {
            "当前已连接 ${current.displayName}"
        } else {
            "查看设备信息与历史连接记录"
        }
        val activeKey = currentBinding?.let { RobotBindingStore.bindingKey(it) }
            ?.takeIf { key -> bindingRecords.any { it.key == key } }
        return MyDevicesState(
            connected = connected,
            current = current,
            history = history,
            bindings = bindingRecords,
            activeKey = activeKey,
            subtitle = subtitle
        )
    }

    private fun isSameDevice(a: MyDeviceRecord, b: MyDeviceRecord): Boolean {
        if (a.key.isNotBlank() && a.key == b.key) return true
        if (a.serial.isNotBlank() && a.serial == b.serial) return true
        return a.host.isNotBlank() && a.host == b.host && a.port == b.port
    }

    fun currentPrimary(
        connected: Boolean,
        validationError: Boolean,
        inSession: Boolean,
        confirmedInCurrentConnection: Boolean
    ): MyDevicesPrimaryActionUi {
        if (!connected) {
            return MyDevicesPrimaryActionUi("连接机器人", MyDevicesPrimaryAction.OPEN_CONFIRM)
        }
        return when {
            validationError -> MyDevicesPrimaryActionUi(
                "查看异常",
                MyDevicesPrimaryAction.OPEN_VALIDATION_ERROR
            )
            inSession -> MyDevicesPrimaryActionUi(
                "返回控制",
                MyDevicesPrimaryAction.RETURN_CONTROL
            )
            confirmedInCurrentConnection -> MyDevicesPrimaryActionUi(
                "进入控制",
                MyDevicesPrimaryAction.ENTER_CONTROL
            )
            else -> MyDevicesPrimaryActionUi(
                "确认机器人",
                MyDevicesPrimaryAction.OPEN_CONFIRM
            )
        }
    }

    fun switchDecision(snapshot: DeviceSafetySnapshot): DeviceSwitchDecision = when {
        !snapshot.connected -> DeviceSwitchDecision.CONNECT
        snapshot.disconnectedInSession -> DeviceSwitchDecision.BLOCK_DISCONNECTED
        snapshot.stateUnknown || snapshot.requestPending ||
            snapshot.stopPending || snapshot.stopUnconfirmed -> DeviceSwitchDecision.BLOCK_UNSAFE
        snapshot.bodyState != RobotBodyState.DISABLED -> DeviceSwitchDecision.BLOCK_NOT_DISABLED
        else -> DeviceSwitchDecision.CONFIRM_SWITCH
    }

    fun disconnectDecision(snapshot: DeviceSafetySnapshot): DeviceDisconnectDecision = when {
        !snapshot.connected -> DeviceDisconnectDecision.NONE
        snapshot.disconnectedInSession -> DeviceDisconnectDecision.BLOCK_DISCONNECTED
        snapshot.stateUnknown || snapshot.requestPending ||
            snapshot.stopPending || snapshot.stopUnconfirmed -> DeviceDisconnectDecision.BLOCK_UNSAFE
        snapshot.bodyState != RobotBodyState.DISABLED -> DeviceDisconnectDecision.BLOCK_NOT_DISABLED
        else -> DeviceDisconnectDecision.CONFIRM
    }

    fun dialogForSwitch(
        decision: DeviceSwitchDecision,
        targetName: String,
        currentName: String,
        targetKey: String? = null,
        bodyLabel: String = RobotBodyStateMapper.LABEL_UNKNOWN
    ): MyDevicesDialogState? = when (decision) {
        DeviceSwitchDecision.CONNECT -> null
        DeviceSwitchDecision.CONFIRM_SWITCH -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.SWITCH_CONFIRM,
            title = "切换连接设备",
            message = "切换至 $targetName 前，将先断开与 $currentName 的连接并释放控制权。是否继续？",
            primaryLabel = "断开并连接新设备",
            primaryAction = MyDevicesDialogAction.CONFIRM_SWITCH,
            secondaryLabel = "取消",
            targetKey = targetKey
        )
        DeviceSwitchDecision.BLOCK_DISCONNECTED -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.SWITCH_BLOCK_DISCONNECTED,
            title = "无法切换设备",
            message = "当前连接已中断，无法确认机器人状态，请先确认现场安全或重新连接当前机器人。",
            primaryLabel = "我知道了",
            primaryDanger = true,
            primaryAction = MyDevicesDialogAction.DISMISS,
            targetKey = targetKey
        )
        DeviceSwitchDecision.BLOCK_UNSAFE -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.SWITCH_BLOCK_UNSAFE,
            title = "无法切换设备",
            message = "当前机器人状态未知或存在未完成的请求，请先同步状态或等待处理完成后再切换设备。",
            primaryLabel = "我知道了",
            primaryDanger = true,
            primaryAction = MyDevicesDialogAction.DISMISS,
            targetKey = targetKey
        )
        DeviceSwitchDecision.BLOCK_NOT_DISABLED -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.SWITCH_BLOCK_NOT_DISABLED,
            title = "无法切换设备",
            message = "当前机器人处于「$bodyLabel」态。请先返回控制页切换到「失能」，待机器人确认后再切换连接其他机器人。",
            primaryLabel = "返回控制页",
            primaryAction = MyDevicesDialogAction.OPEN_CONTROL,
            secondaryLabel = "取消",
            targetKey = targetKey
        )
    }

    fun dialogForDisconnect(
        decision: DeviceDisconnectDecision,
        bodyLabel: String = RobotBodyStateMapper.LABEL_UNKNOWN
    ): MyDevicesDialogState? = when (decision) {
        DeviceDisconnectDecision.NONE -> null
        DeviceDisconnectDecision.CONFIRM -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.DISCONNECT_CONFIRM,
            title = "断开连接",
            message = "机器人当前已处于失能态。断开连接后将释放本终端控制权，其他终端可重新连接该机器人。",
            primaryLabel = "确认断开",
            primaryDanger = true,
            primaryAction = MyDevicesDialogAction.CONFIRM_DISCONNECT,
            secondaryLabel = "取消"
        )
        DeviceDisconnectDecision.BLOCK_DISCONNECTED -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.DISCONNECT_BLOCK_DISCONNECTED,
            title = "机器人连接已中断",
            message = "通信已中断，无法安全断开或确认机器人状态；请先确认现场物理安全。",
            primaryLabel = "我知道了",
            primaryDanger = true,
            primaryAction = MyDevicesDialogAction.DISMISS
        )
        DeviceDisconnectDecision.BLOCK_UNSAFE -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.DISCONNECT_BLOCK_UNSAFE,
            title = "暂时无法断开连接",
            message = "当前机器人状态未知或存在未完成的请求，请先重新同步状态或等待处理完成。",
            primaryLabel = "我知道了",
            primaryDanger = true,
            primaryAction = MyDevicesDialogAction.DISMISS
        )
        DeviceDisconnectDecision.BLOCK_NOT_DISABLED -> MyDevicesDialogState(
            kind = MyDevicesDialogKind.DISCONNECT_BLOCK_NOT_DISABLED,
            title = "请先使机器人失能",
            message = "机器人当前处于「$bodyLabel」态。请先返回控制页切换到「失能」，待机器人确认后再断开连接。",
            primaryLabel = "返回控制页",
            primaryAction = MyDevicesDialogAction.OPEN_CONTROL,
            secondaryLabel = "留在当前页"
        )
    }

    fun detailModel(
        record: MyDeviceRecord,
        currentSummary: DeviceSummary? = null,
        appVersion: String = ""
    ): DeviceDetailModel {
        if (record.current && currentSummary != null) {
            return DeviceDetailModelFactory.from(currentSummary)
        }
        val unreported = DeviceSummaryFactory.UNREPORTED
        val summary = DeviceSummary(
            name = record.name?.takeIf { it.isNotBlank() } ?: unreported,
            model = record.model?.takeIf { it.isNotBlank() } ?: unreported,
            identifier = record.displayIdentifier,
            serial = record.serial,
            softwareSn = record.softwareSn,
            machineId = record.machineId,
            firmwareVersion = record.firmwareVersion?.takeIf { it.isNotBlank() },
            protocolVersion = null,
            features = emptyList(),
            serverVersion = null,
            hardwareReady = null,
            hardwareModules = emptyList(),
            hardwareProduct = emptyList(),
            spkiFingerprint = null,
            linkLabel = "未连接",
            bindingPresent = record.trusted,
            host = record.host,
            port = record.port,
            appVersion = appVersion.ifBlank { unreported },
            currentStateLabel = "未连接",
            batteryLabel = null
        )
        return DeviceDetailModelFactory.from(summary)
    }

    fun resolveTrustTarget(
        records: List<MyDeviceRecord>,
        selectedKey: String?,
        currentKey: String?
    ): String? {
        val keys = records.map { it.key }
        return selectedKey?.takeIf { it in keys }
            ?: currentKey?.takeIf { it in keys }
            ?: keys.firstOrNull()
    }

    fun trustFromApps(
        apps: List<PairedApp>,
        ownAppKeyId: String,
        targetKey: String?,
        targetName: String?,
        busyAppKeyId: String? = null,
        loading: Boolean = false
    ): TrustedDevicesState {
        val items = apps.map { app ->
            TrustedDeviceItem(
                appKeyId = app.appKeyId,
                name = app.deviceName.ifBlank { "未命名设备" },
                revoked = app.revoked,
                isCurrentDevice = app.appKeyId.isNotBlank() && app.appKeyId == ownAppKeyId,
                canDelete = !app.revoked && busyAppKeyId == null
            )
        }
        val active = items.count { !it.revoked }
        val revoked = items.count { it.revoked }
        return TrustedDevicesState(
            targetKey = targetKey,
            targetName = targetName,
            loading = loading,
            loaded = true,
            items = items,
            message = "已配对设备：有效 $active 台，已吊销 $revoked 台",
            error = null,
            busyAppKeyId = busyAppKeyId
        )
    }

    fun trustDeleteDialog(item: TrustedDeviceItem): TrustedDeleteDialog = TrustedDeleteDialog(
        title = "删除已配对设备？",
        message = "将吊销 ${item.name} (${item.appKeyId}) 在机器人上的信任记录；被吊销后该设备后续认证会被拒绝。" +
            if (item.isCurrentDevice) "\n注意：这是当前掌机设备，吊销后本机后续认证也会被拒绝。" else ""
    )

    fun trustStatusMessage(items: List<TrustedDeviceItem>): String =
        "已配对设备：有效 ${items.count { !it.revoked }} 台，已吊销 ${items.count { it.revoked }} 台"
}
