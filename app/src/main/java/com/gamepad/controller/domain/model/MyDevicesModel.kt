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
    val lastUsedAt: Long = 0L,
    val trusted: Boolean = true,
    val current: Boolean = false,
    val connected: Boolean = false,
    val disconnectedInSession: Boolean = false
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
            current && disconnectedInSession -> "连接已中断"
            lastUsedAt > 0L -> "最近使用"
            trusted -> "历史已配对"
            else -> "历史记录"
        }

    val isRecent: Boolean
        get() = !(current && connected) && lastUsedAt > 0L

    val metaLine: String
        get() = "型号 $displayModel · 标识 $displayIdentifier · 固件 $displayFirmware"

    val addressLine: String
        get() = if (host.isBlank()) DeviceSummaryFactory.UNREPORTED else "$host:$port"
}

/** 我的设备页一次渲染状态：当前设备与历史设备严格分离，不伪造未绑定设备。 */
data class MyDevicesState(
    val connected: Boolean = false,
    val disconnectedInSession: Boolean = false,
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
    DISCONNECT_BLOCK_NOT_DISABLED,
    DISCONNECT_EXIT_CONFIRM
}

enum class MyDevicesDialogAction {
    DISMISS,
    CONFIRM_SWITCH,
    CONFIRM_DISCONNECT,
    OPEN_CONTROL,
    PROMPT_EXIT_CONTROL,
    CONFIRM_EXIT_CONTROL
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
        connected: Boolean = false,
        disconnectedInSession: Boolean = false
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
            lastUsedAt = binding.lastUsedAt,
            trusted = binding.tlsSpkiSha256.isNotBlank(),
            current = current,
            connected = connected,
            disconnectedInSession = disconnectedInSession && !connected
        )
    }

    fun currentRecord(
        summary: DeviceSummary,
        binding: RobotBindingStore.Binding?,
        connected: Boolean,
        disconnectedInSession: Boolean = false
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
            lastUsedAt = binding?.lastUsedAt ?: 0L,
            trusted = binding?.let { it.tlsSpkiSha256.isNotBlank() } ?: summary.bindingPresent,
            current = connected || disconnectedInSession,
            connected = connected,
            disconnectedInSession = disconnectedInSession && !connected
        )
    }

    fun buildState(
        connected: Boolean,
        currentSummary: DeviceSummary?,
        currentBinding: RobotBindingStore.Binding?,
        bindings: List<RobotBindingStore.Binding>,
        disconnectedInSession: Boolean = false
    ): MyDevicesState {
        val showCurrent = connected || disconnectedInSession
        val bindingRecords = bindings.map { binding ->
            val isCurrentBinding = currentBinding != null &&
                RobotBindingStore.bindingKey(binding) == RobotBindingStore.bindingKey(currentBinding)
            recordFromBinding(
                binding = binding,
                current = showCurrent && isCurrentBinding,
                connected = connected && isCurrentBinding,
                disconnectedInSession = disconnectedInSession && isCurrentBinding
            )
        }
        val current = if (showCurrent) {
            when {
                currentSummary != null -> currentRecord(
                    summary = currentSummary,
                    binding = currentBinding,
                    connected = connected,
                    disconnectedInSession = disconnectedInSession
                )
                currentBinding != null -> recordFromBinding(
                    binding = currentBinding,
                    current = true,
                    connected = connected,
                    disconnectedInSession = disconnectedInSession
                )
                else -> null
            }
        } else {
            null
        }
        val history = bindingRecords
            .filterNot { record -> current != null && isSameDevice(record, current) }
            .sortedWith(
                compareByDescending<MyDeviceRecord> { it.lastUsedAt > 0L }
                    .thenByDescending { it.lastUsedAt }
                    .thenByDescending { it.boundAt }
            )
        val subtitle = when {
            connected && current != null -> "当前已连接 ${current.displayName}"
            disconnectedInSession && current != null -> "当前连接已中断 ${current.displayName}"
            else -> "查看设备信息与历史连接记录"
        }
        val activeKey = currentBinding?.let { RobotBindingStore.bindingKey(it) }
            ?.takeIf { key -> bindingRecords.any { it.key == key } }
        return MyDevicesState(
            connected = connected,
            disconnectedInSession = disconnectedInSession && !connected,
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
        confirmedInCurrentConnection: Boolean,
        disconnectedInSession: Boolean = false
    ): MyDevicesPrimaryActionUi {
        if (disconnectedInSession) {
            return MyDevicesPrimaryActionUi("返回控制", MyDevicesPrimaryAction.RETURN_CONTROL)
        }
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
        // 会话中断时传输已离线（connected=false），但仍必须按 HTML 先进入中断处置弹窗。
        snapshot.disconnectedInSession -> DeviceSwitchDecision.BLOCK_DISCONNECTED
        !snapshot.connected -> DeviceSwitchDecision.CONNECT
        snapshot.stateUnknown || snapshot.requestPending ||
            snapshot.stopPending || snapshot.stopUnconfirmed -> DeviceSwitchDecision.BLOCK_UNSAFE
        snapshot.bodyState != RobotBodyState.DISABLED -> DeviceSwitchDecision.BLOCK_NOT_DISABLED
        else -> DeviceSwitchDecision.CONFIRM_SWITCH
    }

    fun disconnectDecision(snapshot: DeviceSafetySnapshot): DeviceDisconnectDecision = when {
        // 先判断会话中断：此时 connected=false 不代表可以静默当作“无需断开”。
        snapshot.disconnectedInSession -> DeviceDisconnectDecision.BLOCK_DISCONNECTED
        !snapshot.connected -> DeviceDisconnectDecision.NONE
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
        DeviceSwitchDecision.BLOCK_DISCONNECTED -> disconnectInterruptedDialog(
            kind = MyDevicesDialogKind.SWITCH_BLOCK_DISCONNECTED,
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
        DeviceDisconnectDecision.BLOCK_DISCONNECTED -> disconnectInterruptedDialog(
            kind = MyDevicesDialogKind.DISCONNECT_BLOCK_DISCONNECTED,
            targetKey = null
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

    private fun disconnectInterruptedDialog(
        kind: MyDevicesDialogKind,
        targetKey: String?
    ): MyDevicesDialogState = MyDevicesDialogState(
        kind = kind,
        title = "机器人连接已中断",
        message = "通信已中断，无法确认机器人当前状态，停止请求无法送达。\n" +
            "请立即使用现场独立硬件急停或吊绳确保安全。\n" +
            "退出本地控制页仅关闭当前界面，不代表机器人已停止、已失能或已释放控制权。",
        primaryLabel = "退出控制页",
        primaryDanger = true,
        primaryAction = MyDevicesDialogAction.PROMPT_EXIT_CONTROL,
        secondaryLabel = "留在当前页",
        secondaryAction = MyDevicesDialogAction.DISMISS,
        targetKey = targetKey
    )

    /** 退出本地控制页前的二次确认（与 HTML confirmExitAfterDisconnect 一致）。 */
    fun exitControlConfirmDialog(): MyDevicesDialogState = MyDevicesDialogState(
        kind = MyDevicesDialogKind.DISCONNECT_EXIT_CONFIRM,
        title = "确认退出控制页",
        message = "通信中断后机器人状态未知。\n" +
            "退出本地控制页仅返回设备列表，不代表机器人已停止、已失能或已释放控制权。" +
            "请务必先确认现场物理安全后再继续。",
        primaryLabel = "已确认现场安全，返回列表",
        primaryDanger = true,
        primaryAction = MyDevicesDialogAction.CONFIRM_EXIT_CONTROL,
        secondaryLabel = "取消",
        secondaryAction = MyDevicesDialogAction.DISMISS
    )

    /** 当前设备卡信息行：接入真实速度状态文案；未同步时不显示伪装的 0.8 m/s。 */
    fun currentCardMeta(record: MyDeviceRecord, speedLabel: String?): String =
        if (speedLabel.isNullOrBlank()) {
            record.metaLine
        } else {
            "${record.metaLine} · 最大速度 $speedLabel"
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
