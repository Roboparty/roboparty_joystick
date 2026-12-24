// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import com.gamepad.controller.data.model.enums.ConnectionStatus
import roboparty.v1.Skill.SkillState

/** 终端类型：只影响键帽/焦点/操控提示等局部差异，页面树保持同一套。 */
enum class TerminalType { HANDHELD, TABLET }

/** 掌机 App 的顶层路由。 */
enum class AppRoute {
    HOME,
    SETTINGS,
    MY_DEVICES,
    GUIDE,
    SAFETY,
    DISCOVER,
    CONFIRM,
    CONTROL
}

/** 基础覆盖层：连接对话框、设备下拉菜单。 */
enum class AppOverlay {
    NONE,
    DEVICE_DROPDOWN
}

enum class SessionDirection { UP, DOWN, LEFT, RIGHT }

/** 首页可聚焦项。掌机显示焦点蓝框/A 键帽，平板直接触屏操作。 */
enum class HomeFocusKey {
    DEVICE_SWITCHER,
    PRIMARY_CTA,
    NAV_DEVICES,
    NAV_GUIDE,
    NAV_SAFETY,
    NAV_SETTINGS,
    NAV_ABOUT,
    CALLOUT_A,
    CALLOUT_B,
    TOOL_QUICKSTART,
    TOOL_DETAIL,
    TOOL_CENTER,
    TOOL_FAQ
}

enum class HomeCtaAction { OPEN_DISCOVER, OPEN_CONFIRM, OPEN_CONTROL, NONE }
enum class HomeCtaIcon { LINK, WARNING, SHIELD, CONTROL }

enum class HomeCalloutId { CONNECT, CONTROL, FIRMWARE, SPEED, ADDRESS }
enum class HomeCalloutAction { OPEN_GUIDE_CONNECT, OPEN_GUIDE_CONTROL, OPEN_SETTINGS, OPEN_ABOUT }

enum class HomeToolId { QUICKSTART, DETAIL, CENTER, FAQ }

enum class HomeFeatureId { DEVICES, GUIDE, SAFETY, SETTINGS, ABOUT }

enum class DeviceDropdownKind { CURRENT, HISTORY, SEARCH }

const val DROPDOWN_KEY_CURRENT = "current"
const val DROPDOWN_KEY_SEARCH = "search"
const val DROPDOWN_KEY_BINDING_PREFIX = "binding:"

fun bindingDropdownKey(bindingKey: String): String = "$DROPDOWN_KEY_BINDING_PREFIX$bindingKey"

fun bindingKeyFromDropdownKey(dropdownKey: String?): String? =
    dropdownKey?.removePrefix(DROPDOWN_KEY_BINDING_PREFIX)
        ?.takeIf { dropdownKey.startsWith(DROPDOWN_KEY_BINDING_PREFIX) && it.isNotBlank() }

data class HomeCta(
    val label: String,
    val subtitle: String,
    val icon: HomeCtaIcon,
    val action: HomeCtaAction,
    val enabled: Boolean = true
)

data class HomeCallout(
    val id: HomeCalloutId,
    val title: String,
    val value: String,
    val action: HomeCalloutAction
)

data class HomeTool(
    val id: HomeToolId,
    val label: String,
    val pressed: Boolean = false
)

data class HomeFeature(
    val id: HomeFeatureId,
    val label: String,
    val meta: String? = null,
    val trailing: String? = null
)

data class DeviceDropdownItem(
    val kind: DeviceDropdownKind,
    val name: String,
    val sub: String = "",
    val badge: String? = null,
    val key: String = when (kind) {
        DeviceDropdownKind.CURRENT -> DROPDOWN_KEY_CURRENT
        DeviceDropdownKind.HISTORY -> DROPDOWN_KEY_BINDING_PREFIX
        DeviceDropdownKind.SEARCH -> DROPDOWN_KEY_SEARCH
    }
)

/** 首页展示模型：只由真实状态派生，不塞入假设备/假遥测。 */
data class HomeUiModel(
    val terminalType: TerminalType,
    val connected: Boolean,
    val connectionStatus: ConnectionStatus,
    val deviceTitle: String,
    val statusChipLabel: String,
    val connectedChip: Boolean,
    val linkLabel: String,
    val batteryLabel: String?,
    val batteryPercent: Int? = null,
    val batteryLevel: BatteryAlertLevel? = null,
    val bodyState: RobotBodyState,
    val bodyLabel: String,
    val bodyKnown: Boolean,
    val alert: String?,
    val cta: HomeCta,
    val callouts: List<HomeCallout>,
    val tools: List<HomeTool>,
    val features: List<HomeFeature>,
    val dropdownLabel: String,
    val dropdownItems: List<DeviceDropdownItem>,
    val appVersion: String
) {
    val stageFocusKeys: List<HomeFocusKey>
        get() = buildList {
            callouts.indices.forEach { index ->
                add(if (index == 0) HomeFocusKey.CALLOUT_A else HomeFocusKey.CALLOUT_B)
            }
            add(HomeFocusKey.TOOL_QUICKSTART)
            add(HomeFocusKey.TOOL_DETAIL)
            add(HomeFocusKey.TOOL_CENTER)
            add(HomeFocusKey.TOOL_FAQ)
        }
}

data class HomeInput(
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val serverHost: String = "",
    val serverPort: Int = 9000,
    val connectionError: String? = null,
    val robotName: String? = null,
    val firmwareVersion: String? = null,
    val connectionMode: String? = null,
    val speedLimitLabel: String? = null,
    val batterySoc: Float? = null,
    val skillState: SkillState? = null,
    val leaseState: LeaseState = LeaseState.IDLE,
    val appBlocked: Boolean = false,
    val appVersion: String = "",
    val terminalType: TerminalType = TerminalType.HANDHELD,
    val hasGamepad: Boolean = terminalType != TerminalType.TABLET,
    val detailMode: Boolean = false,
    val confirmStatus: HomeConfirmStatus? = null,
    val confirmInSession: Boolean = false,
    val historyDevices: List<MyDeviceRecord> = emptyList()
)

object HomeUiModelFactory {
    const val DEFAULT_DEVICE_TITLE = "RP1.3"
    const val OFFLINE_LABEL = "未连接设备"

    fun derive(input: HomeInput): HomeUiModel {
        val connected = input.connectionStatus.isConnected
        val body = RobotBodyStateMapper.map(input.skillState)
        val leaseBanner = ControlLeaseUiPolicy.mainBanner(
            leaseState = input.leaseState,
            connected = connected,
            appBlocked = input.appBlocked
        )
        val alert = when {
            connected && leaseBanner == ControlLeaseBanner.BUSY_BY_OTHER ->
                ControlLeaseUiPolicy.BUSY_BY_OTHER_MESSAGE
            connected && leaseBanner == ControlLeaseBanner.NO_LEASE ->
                ControlLeaseUiPolicy.NO_LEASE_MESSAGE
            !connected && input.connectionStatus == ConnectionStatus.FAILED ->
                input.connectionError?.takeIf { it.isNotBlank() } ?: "连接失败"
            !connected && input.connectionStatus == ConnectionStatus.LOST -> "连接已断开"
            else -> null
        }
        val hostPort = buildString {
            append(input.serverHost.ifBlank { "机器人" })
            if (input.serverPort > 0) append(":").append(input.serverPort)
        }
        val displayName = if (!connected) {
            DEFAULT_DEVICE_TITLE
        } else {
            input.robotName?.takeIf { it.isNotBlank() }
                ?: input.serverHost.takeIf { it.isNotBlank() }
                ?: "机器人"
        }
        val connectionMode = input.connectionMode?.takeIf { it.isNotBlank() }
        val firmware = input.firmwareVersion?.takeIf { it.isNotBlank() }
        val batteryPercent = if (connected) {
            BatteryAlertPolicy.normalizedPercent(input.batterySoc)
        } else {
            null
        }
        val batteryLevel = BatteryAlertPolicy.level(batteryPercent)
        val batteryLabel = batteryPercent?.let { "$it%" }
        val linkLabel = if (connected) {
            connectionMode ?: input.serverHost.takeIf { it.isNotBlank() } ?: "网络连接"
        } else {
            OFFLINE_LABEL
        }

        val cta = when {
            input.connectionStatus == ConnectionStatus.CONNECTING -> HomeCta(
                label = "连接中…",
                subtitle = hostPort,
                icon = HomeCtaIcon.LINK,
                action = HomeCtaAction.NONE,
                enabled = false
            )
            input.connectionStatus == ConnectionStatus.RECONNECTING -> HomeCta(
                label = "重连中…",
                subtitle = hostPort,
                icon = HomeCtaIcon.LINK,
                action = HomeCtaAction.NONE,
                enabled = false
            )
            !connected -> HomeCta(
                label = "连接机器人",
                subtitle = if (input.connectionStatus == ConnectionStatus.FAILED) {
                    input.connectionError?.takeIf { it.isNotBlank() } ?: "上次连接失败，点击重试"
                } else {
                    "搜索附近的设备"
                },
                icon = HomeCtaIcon.LINK,
                action = HomeCtaAction.OPEN_DISCOVER
            )
            input.confirmStatus == HomeConfirmStatus.VALIDATION_ERROR -> HomeCta(
                label = "查看异常",
                subtitle = "设备校验未通过，无法开始控制",
                icon = HomeCtaIcon.WARNING,
                action = HomeCtaAction.OPEN_CONFIRM
            )
            input.confirmStatus == HomeConfirmStatus.NOT_CONFIRMED -> HomeCta(
                label = "确认机器人",
                subtitle = "核对设备信息后开始控制",
                icon = HomeCtaIcon.SHIELD,
                action = HomeCtaAction.OPEN_CONFIRM
            )
            else -> HomeCta(
                label = if (input.confirmStatus == HomeConfirmStatus.CONFIRMED && input.confirmInSession) {
                    "返回控制"
                } else {
                    "进入控制"
                },
                subtitle = if (input.confirmStatus == HomeConfirmStatus.CONFIRMED && input.confirmInSession) {
                    "控制会话进行中"
                } else {
                    "设备已连接"
                },
                icon = HomeCtaIcon.CONTROL,
                action = HomeCtaAction.OPEN_CONTROL
            )
        }

        val callouts = buildList {
            if (!connected) {
                add(
                    HomeCallout(
                        id = HomeCalloutId.CONNECT,
                        title = "连接方式",
                        value = "网络连接",
                        action = HomeCalloutAction.OPEN_GUIDE_CONNECT
                    )
                )
                add(
                    HomeCallout(
                        id = HomeCalloutId.CONTROL,
                        title = "操控方式",
                        value = if (input.hasGamepad) "实体手柄" else "虚拟摇杆",
                        action = HomeCalloutAction.OPEN_GUIDE_CONTROL
                    )
                )
            } else {
                // 已连接：连接方式已在左侧状态栏展示，机器人上方只保留固件版本与速度上限。
                add(
                    HomeCallout(
                        id = HomeCalloutId.FIRMWARE,
                        title = "固件版本",
                        value = firmware ?: "未上报",
                        action = HomeCalloutAction.OPEN_ABOUT
                    )
                )
                add(
                    HomeCallout(
                        id = HomeCalloutId.SPEED,
                        title = "速度上限",
                        value = input.speedLimitLabel ?: "0.8 m/s（未同步）",
                        action = HomeCalloutAction.OPEN_SETTINGS
                    )
                )
            }
        }

        val tools = listOf(
            HomeTool(id = HomeToolId.QUICKSTART, label = "快速上手"),
            HomeTool(
                id = HomeToolId.DETAIL,
                label = if (input.detailMode) "查看全身" else "查看配对灯",
                pressed = input.detailMode
            ),
            HomeTool(id = HomeToolId.CENTER, label = "视角回正"),
            HomeTool(id = HomeToolId.FAQ, label = "常见问题")
        )

        val historyRecords = input.historyDevices
            .filter { !it.current && !it.connected }
            .distinctBy { it.key }
        val features = listOf(
            HomeFeature(
                id = HomeFeatureId.DEVICES,
                label = "我的设备",
                meta = if (connected) {
                    displayName
                } else if (historyRecords.isNotEmpty()) {
                    "${historyRecords.size} 台历史设备"
                } else {
                    "暂无历史设备"
                }
            ),
            HomeFeature(id = HomeFeatureId.GUIDE, label = "使用引导"),
            HomeFeature(id = HomeFeatureId.SAFETY, label = "安全须知"),
            HomeFeature(id = HomeFeatureId.SETTINGS, label = "设置"),
            HomeFeature(
                id = HomeFeatureId.ABOUT,
                label = "关于应用",
                trailing = input.appVersion.takeIf { it.isNotBlank() }?.let { version ->
                    if (version.startsWith("v", ignoreCase = true)) version else "v$version"
                }
            )
        )

        val dropdownItems = buildList {
            if (connected) {
                add(
                    DeviceDropdownItem(
                        kind = DeviceDropdownKind.CURRENT,
                        name = displayName,
                        sub = listOfNotNull(
                            connectionMode,
                            hostPort,
                            batteryLabel?.let { "电量 $it" }
                        ).distinct().joinToString(" · "),
                        badge = "当前连接",
                        key = DROPDOWN_KEY_CURRENT
                    )
                )
            }
            historyRecords.forEach { record ->
                add(
                    DeviceDropdownItem(
                        kind = DeviceDropdownKind.HISTORY,
                        name = record.displayName,
                        sub = "型号 ${record.displayModel} · ${record.displayIdentifier}",
                        badge = if (record.trusted) "已配对" else "历史记录",
                        key = bindingDropdownKey(record.key)
                    )
                )
            }
            add(
                DeviceDropdownItem(
                    kind = DeviceDropdownKind.SEARCH,
                    name = "搜索附近机器人",
                    key = DROPDOWN_KEY_SEARCH
                )
            )
        }

        return HomeUiModel(
            terminalType = input.terminalType,
            connected = connected,
            connectionStatus = input.connectionStatus,
            deviceTitle = displayName,
            statusChipLabel = input.connectionStatus.displayName,
            connectedChip = connected,
            linkLabel = linkLabel,
            batteryLabel = batteryLabel,
            batteryPercent = batteryPercent,
            batteryLevel = batteryLevel,
            bodyState = body.state,
            bodyLabel = body.label,
            bodyKnown = input.skillState != null && body.state != RobotBodyState.UNKNOWN,
            alert = alert,
            cta = cta,
            callouts = callouts,
            tools = tools,
            features = features,
            dropdownLabel = if (connected || historyRecords.isNotEmpty()) "历史设备" else "暂无历史设备",
            dropdownItems = dropdownItems,
            appVersion = input.appVersion
        )
    }
}

/** 会话/路由纯状态。 */
data class AppSessionState(
    val route: AppRoute = AppRoute.HOME,
    val guideTopic: String? = null,
    val guideReturnTo: GuideReturnTarget = GuideReturnTarget.HOME,
    val guideFocus: String? = null,
    val settingsTab: String? = null,
    val overlay: AppOverlay = AppOverlay.NONE,
    val focus: HomeFocusKey = HomeFocusKey.PRIMARY_CTA,
    val dropdownFocus: DeviceDropdownKind = DeviceDropdownKind.SEARCH,
    val dropdownFocusKey: String = DROPDOWN_KEY_SEARCH,
    val detailMode: Boolean = false,
    /** 子页面（引导/设置/我的设备）焦点是否停在左侧导航列。 */
    val subpageNavFocused: Boolean = false,
    /** 我的设备页内容区的返回按钮是否聚焦。 */
    val backFocused: Boolean = false
)

sealed interface AppSessionEvent {
    data class MoveFocus(val direction: SessionDirection) : AppSessionEvent
    data object Confirm : AppSessionEvent
    data object Back : AppSessionEvent
    data object ToggleDeviceDropdown : AppSessionEvent
    data object CloseOverlay : AppSessionEvent
    data class OpenRoute(val route: AppRoute, val guideTopic: String? = null) : AppSessionEvent
    data class GuideTopicClick(val topic: GuideTopic) : AppSessionEvent
    data class OpenGuide(
        val topic: GuideTopic?,
        val returnTo: GuideReturnTarget = GuideReturnTarget.HOME
    ) : AppSessionEvent
    data class FeatureClick(val feature: HomeFeatureId) : AppSessionEvent
    data class CtaClick(val action: HomeCtaAction) : AppSessionEvent
    data class CalloutClick(val action: HomeCalloutAction) : AppSessionEvent
    data class ToolClick(val id: HomeToolId) : AppSessionEvent
    data class DropdownItemClick(
        val kind: DeviceDropdownKind,
        val key: String? = null
    ) : AppSessionEvent
    data class Focus(val key: HomeFocusKey) : AppSessionEvent
    data class SettingsTabChanged(val tab: String) : AppSessionEvent
    data class SetSubpageNavFocus(val focused: Boolean) : AppSessionEvent
    data object ToggleDetail : AppSessionEvent
}

/**
 * 首页/路由状态机。
 *
 * 页面、ViewModel 与后续广播命令共用这一套转换；同页按钮点击和手柄 A 确认
 * 走同一组处理函数，避免两套逻辑分叉。
 */
object AppSessionReducer {

    val NAV_FOCUS_ORDER = listOf(
        HomeFocusKey.DEVICE_SWITCHER,
        HomeFocusKey.PRIMARY_CTA,
        HomeFocusKey.NAV_DEVICES,
        HomeFocusKey.NAV_GUIDE,
        HomeFocusKey.NAV_SAFETY,
        HomeFocusKey.NAV_SETTINGS,
        HomeFocusKey.NAV_ABOUT
    )

    fun reduce(
        state: AppSessionState,
        event: AppSessionEvent,
        home: HomeUiModel? = null,
        guideTwoColumns: Boolean = true
    ): AppSessionState = when (event) {
        is AppSessionEvent.MoveFocus -> moveFocus(state, event.direction, home, guideTwoColumns)
        AppSessionEvent.Confirm -> confirm(state, home)
        AppSessionEvent.Back -> back(state)
        AppSessionEvent.ToggleDeviceDropdown -> toggleDropdown(state, home)
        AppSessionEvent.CloseOverlay -> state.copy(overlay = AppOverlay.NONE)
        is AppSessionEvent.OpenRoute -> state.copy(
            route = event.route,
            guideTopic = event.guideTopic,
            guideReturnTo = GuideReturnTarget.HOME,
            guideFocus = null,
            settingsTab = null,
            overlay = AppOverlay.NONE,
            subpageNavFocused = false,
            backFocused = false
        )
        is AppSessionEvent.GuideTopicClick -> guideTopicClick(state, event.topic)
        is AppSessionEvent.OpenGuide -> openGuide(state, event.topic, event.returnTo)
        is AppSessionEvent.FeatureClick -> featureClick(state, event.feature)
        is AppSessionEvent.CtaClick -> ctaClick(state, event.action).copy(
            focus = HomeFocusKey.PRIMARY_CTA
        )
        is AppSessionEvent.CalloutClick -> {
            val index = home?.callouts?.indexOfFirst { it.action == event.action } ?: -1
            calloutClick(state, event.action).let { next ->
                if (next.route == AppRoute.HOME && index in 0..1) {
                    next.copy(
                        focus = if (index == 0) HomeFocusKey.CALLOUT_A else HomeFocusKey.CALLOUT_B
                    )
                } else {
                    next
                }
            }
        }
        is AppSessionEvent.ToolClick -> toolClick(state, event.id).copy(
            focus = when (event.id) {
                HomeToolId.QUICKSTART -> HomeFocusKey.TOOL_QUICKSTART
                HomeToolId.DETAIL -> HomeFocusKey.TOOL_DETAIL
                HomeToolId.CENTER -> HomeFocusKey.TOOL_CENTER
                HomeToolId.FAQ -> HomeFocusKey.TOOL_FAQ
            }
        )
        is AppSessionEvent.SettingsTabChanged -> if (state.route == AppRoute.SETTINGS) {
            state.copy(settingsTab = event.tab, subpageNavFocused = false)
        } else {
            state
        }
        is AppSessionEvent.DropdownItemClick -> dropdownClick(state, event.kind)
        is AppSessionEvent.Focus -> state.copy(focus = event.key)
        is AppSessionEvent.SetSubpageNavFocus -> state.copy(
            subpageNavFocused = event.focused,
            focus = if (event.focused && state.route != AppRoute.HOME) {
                activeFeatureFocusKey(state)
            } else {
                state.focus
            },
            backFocused = if (event.focused) state.backFocused else false
        )
        AppSessionEvent.ToggleDetail -> state.copy(detailMode = !state.detailMode)
    }

    private fun activeFeatureFocusKey(state: AppSessionState): HomeFocusKey = when (state.route) {
        AppRoute.MY_DEVICES -> HomeFocusKey.NAV_DEVICES
        AppRoute.GUIDE -> HomeFocusKey.NAV_GUIDE
        AppRoute.SAFETY -> HomeFocusKey.NAV_SAFETY
        AppRoute.SETTINGS -> if (state.settingsTab == "about") {
            HomeFocusKey.NAV_ABOUT
        } else {
            HomeFocusKey.NAV_SETTINGS
        }
        else -> state.focus
    }

    private fun enterLeftNav(state: AppSessionState): AppSessionState = state.copy(
        subpageNavFocused = true,
        focus = activeFeatureFocusKey(state),
        backFocused = false
    )

    private fun moveLeftNav(
        state: AppSessionState,
        direction: SessionDirection
    ): AppSessionState = when (direction) {
        SessionDirection.UP, SessionDirection.DOWN -> {
            val index = NAV_FOCUS_ORDER.indexOf(state.focus).takeIf { it >= 0 } ?: 0
            val next = if (direction == SessionDirection.UP) {
                (index - 1).coerceAtLeast(0)
            } else {
                (index + 1).coerceAtMost(NAV_FOCUS_ORDER.lastIndex)
            }
            state.copy(focus = NAV_FOCUS_ORDER[next])
        }
        SessionDirection.RIGHT -> when (state.route) {
            AppRoute.GUIDE, AppRoute.SAFETY -> state.copy(
                subpageNavFocused = false,
                guideFocus = if (GuideCatalog.resolve(state.guideTopic) != null) {
                    GuideCatalog.backFocusKey
                } else {
                    state.guideFocus ?: GuideCatalog.focusOrder.firstOrNull()
                }
            )
            AppRoute.MY_DEVICES -> state.copy(subpageNavFocused = false, backFocused = true)
            else -> state.copy(subpageNavFocused = false)
        }
        SessionDirection.LEFT -> state
    }

    private fun moveFocus(
        state: AppSessionState,
        direction: SessionDirection,
        home: HomeUiModel?,
        guideTwoColumns: Boolean
    ): AppSessionState {
        when (state.overlay) {
            AppOverlay.DEVICE_DROPDOWN -> {
                val items = home?.dropdownItems.orEmpty().ifEmpty { listOf(SEARCH_DROPDOWN_ITEM) }
                if (items.size <= 1) return state
                val currentKey = state.dropdownFocusKey
                    .takeIf { key -> items.any { it.key == key } }
                    ?: items.firstOrNull { it.kind == state.dropdownFocus }?.key
                    ?: items.first().key
                val index = items.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
                val next = when (direction) {
                    SessionDirection.UP -> (index - 1).coerceAtLeast(0)
                    SessionDirection.DOWN -> (index + 1).coerceAtMost(items.lastIndex)
                    else -> index
                }
                val item = items[next]
                return state.copy(dropdownFocus = item.kind, dropdownFocusKey = item.key)
            }
            AppOverlay.NONE -> Unit
        }
        if (state.route != AppRoute.HOME && state.subpageNavFocused) {
            return moveLeftNav(state, direction)
        }
        if (state.route == AppRoute.GUIDE || state.route == AppRoute.SAFETY) {
            return moveGuideFocus(state, direction, guideTwoColumns)
        }
        if (state.route == AppRoute.MY_DEVICES) {
            return when (direction) {
                SessionDirection.UP, SessionDirection.LEFT -> {
                    if (state.backFocused) enterLeftNav(state) else state.copy(backFocused = true)
                }
                SessionDirection.DOWN, SessionDirection.RIGHT -> state.copy(backFocused = false)
            }
        }
        if (state.route != AppRoute.HOME) return state

        val stageKeys = home?.stageFocusKeys ?: DEFAULT_STAGE_FOCUS
        val calloutKeys = stageKeys.filter { it == HomeFocusKey.CALLOUT_A || it == HomeFocusKey.CALLOUT_B }
        val inNav = state.focus in NAV_FOCUS_ORDER
        val inStage = state.focus in stageKeys
        val inTools = state.focus in TOOL_FOCUS_ORDER
        val inCallouts = state.focus in calloutKeys
        return when (direction) {
            SessionDirection.UP, SessionDirection.DOWN -> {
                when {
                    inNav -> {
                        val index = NAV_FOCUS_ORDER.indexOf(state.focus).coerceAtLeast(0)
                        val next = if (direction == SessionDirection.UP) {
                            (index - 1).coerceAtLeast(0)
                        } else {
                            (index + 1).coerceAtMost(NAV_FOCUS_ORDER.lastIndex)
                        }
                        state.copy(focus = NAV_FOCUS_ORDER[next])
                    }
                    inTools && direction == SessionDirection.UP && calloutKeys.isNotEmpty() -> {
                        val toolIndex = TOOL_FOCUS_ORDER.indexOf(state.focus).coerceAtLeast(0)
                        val callout = if (toolIndex < 2) calloutKeys.first() else calloutKeys.last()
                        state.copy(focus = callout)
                    }
                    inCallouts && direction == SessionDirection.DOWN -> {
                        val tool = if (state.focus == HomeFocusKey.CALLOUT_B) HomeFocusKey.TOOL_FAQ
                        else HomeFocusKey.TOOL_QUICKSTART
                        state.copy(focus = tool)
                    }
                    inTools || inCallouts -> {
                        val index = stageKeys.indexOf(state.focus).coerceAtLeast(0)
                        val next = if (direction == SessionDirection.UP) {
                            (index - 1).coerceAtLeast(0)
                        } else {
                            (index + 1).coerceAtMost(stageKeys.lastIndex)
                        }
                        state.copy(focus = stageKeys[next])
                    }
                    else -> state.copy(focus = stageKeys.firstOrNull() ?: HomeFocusKey.PRIMARY_CTA)
                }
            }
            SessionDirection.RIGHT -> {
                when {
                    inNav || !inStage -> state.copy(focus = stageKeys.firstOrNull() ?: HomeFocusKey.PRIMARY_CTA)
                    inTools -> {
                        val index = TOOL_FOCUS_ORDER.indexOf(state.focus).coerceAtLeast(0)
                        val next = (index + 1).coerceAtMost(TOOL_FOCUS_ORDER.lastIndex)
                        state.copy(focus = TOOL_FOCUS_ORDER[next])
                    }
                    inCallouts && calloutKeys.size > 1 -> {
                        val index = calloutKeys.indexOf(state.focus).coerceAtLeast(0)
                        state.copy(focus = calloutKeys[(index + 1).coerceAtMost(calloutKeys.lastIndex)])
                    }
                    else -> state
                }
            }
            SessionDirection.LEFT -> {
                when {
                    inTools -> {
                        val index = TOOL_FOCUS_ORDER.indexOf(state.focus).coerceAtLeast(0)
                        if (index == 0) {
                            state.copy(focus = HomeFocusKey.PRIMARY_CTA)
                        } else {
                            state.copy(focus = TOOL_FOCUS_ORDER[index - 1])
                        }
                    }
                    inCallouts && calloutKeys.size > 1 -> {
                        val index = calloutKeys.indexOf(state.focus).coerceAtLeast(0)
                        if (index == 0) {
                            state.copy(focus = HomeFocusKey.PRIMARY_CTA)
                        } else {
                            state.copy(focus = calloutKeys[index - 1])
                        }
                    }
                    inStage -> state.copy(focus = HomeFocusKey.PRIMARY_CTA)
                    else -> state
                }
            }
        }
    }

    private fun confirm(state: AppSessionState, home: HomeUiModel?): AppSessionState {
        return when (state.overlay) {
            AppOverlay.DEVICE_DROPDOWN -> {
                val items = home?.dropdownItems.orEmpty().ifEmpty { listOf(SEARCH_DROPDOWN_ITEM) }
                val selected = items.firstOrNull { it.key == state.dropdownFocusKey }
                    ?: items.firstOrNull { it.kind == state.dropdownFocus }
                    ?: items.first()
                dropdownClick(state, selected.kind)
            }
            AppOverlay.NONE -> {
                if (state.route != AppRoute.HOME && state.subpageNavFocused) {
                    activateNavFocus(state, home)
                } else if (state.route == AppRoute.GUIDE || state.route == AppRoute.SAFETY) {
                    confirmGuide(state)
                } else if (state.route == AppRoute.MY_DEVICES) {
                    if (state.backFocused) back(state) else state
                } else if (state.route != AppRoute.HOME) {
                    state
                } else {
                    activateHomeFocus(state, home)
                }
            }
        }
    }

    private fun activateHomeFocus(state: AppSessionState, home: HomeUiModel?): AppSessionState =
        when (state.focus) {
            HomeFocusKey.DEVICE_SWITCHER -> toggleDropdown(state, home)
            HomeFocusKey.PRIMARY_CTA -> ctaClick(
                state,
                home?.cta?.action ?: HomeCtaAction.OPEN_DISCOVER
            )
            HomeFocusKey.NAV_DEVICES -> featureClick(state, HomeFeatureId.DEVICES)
            HomeFocusKey.NAV_GUIDE -> featureClick(state, HomeFeatureId.GUIDE)
            HomeFocusKey.NAV_SAFETY -> featureClick(state, HomeFeatureId.SAFETY)
            HomeFocusKey.NAV_SETTINGS -> featureClick(state, HomeFeatureId.SETTINGS)
            HomeFocusKey.NAV_ABOUT -> featureClick(state, HomeFeatureId.ABOUT)
            HomeFocusKey.CALLOUT_A -> home?.callouts?.getOrNull(0)?.action
                ?.let { calloutClick(state, it) } ?: state
            HomeFocusKey.CALLOUT_B -> home?.callouts?.getOrNull(1)?.action
                ?.let { calloutClick(state, it) } ?: state
            HomeFocusKey.TOOL_QUICKSTART -> toolClick(state, HomeToolId.QUICKSTART)
            HomeFocusKey.TOOL_DETAIL -> toolClick(state, HomeToolId.DETAIL)
            HomeFocusKey.TOOL_CENTER -> toolClick(state, HomeToolId.CENTER)
            HomeFocusKey.TOOL_FAQ -> toolClick(state, HomeToolId.FAQ)
        }

    private fun activateNavFocus(state: AppSessionState, home: HomeUiModel?): AppSessionState =
        when (state.focus) {
            HomeFocusKey.DEVICE_SWITCHER -> state.copy(subpageNavFocused = false, overlay = AppOverlay.NONE)
            HomeFocusKey.PRIMARY_CTA -> ctaClick(
                state.copy(subpageNavFocused = false),
                home?.cta?.action ?: HomeCtaAction.OPEN_DISCOVER
            )
            HomeFocusKey.NAV_DEVICES -> featureClick(state, HomeFeatureId.DEVICES)
            HomeFocusKey.NAV_GUIDE -> featureClick(state, HomeFeatureId.GUIDE)
            HomeFocusKey.NAV_SAFETY -> featureClick(state, HomeFeatureId.SAFETY)
            HomeFocusKey.NAV_SETTINGS -> featureClick(state, HomeFeatureId.SETTINGS)
            HomeFocusKey.NAV_ABOUT -> featureClick(state, HomeFeatureId.ABOUT)
            else -> state
        }

    private fun back(state: AppSessionState): AppSessionState = when {
        state.overlay != AppOverlay.NONE -> state.copy(overlay = AppOverlay.NONE)
        state.route == AppRoute.GUIDE -> backFromGuide(state)
        state.route == AppRoute.SAFETY -> homeState()
        state.route != AppRoute.HOME -> homeState()
        state.detailMode -> state.copy(detailMode = false)
        else -> state
    }

    private fun homeState(): AppSessionState = AppSessionState(
        route = AppRoute.HOME,
        subpageNavFocused = false,
        backFocused = false
    )

    private fun backFromGuide(state: AppSessionState): AppSessionState {
        val topic = GuideCatalog.resolve(state.guideTopic)
        if (topic == null) return homeState()
        return when (state.guideReturnTo) {
            GuideReturnTarget.SETTINGS -> state.copy(
                route = AppRoute.SETTINGS,
                guideTopic = null,
                guideReturnTo = GuideReturnTarget.HOME,
                guideFocus = null,
                settingsTab = "about",
                overlay = AppOverlay.NONE,
                subpageNavFocused = false,
                backFocused = false
            )
            GuideReturnTarget.HOME_SHORTCUT -> homeState()
            GuideReturnTarget.HOME -> state.copy(
                guideTopic = null,
                guideReturnTo = GuideReturnTarget.HOME,
                guideFocus = GuideCatalog.focusOrder.firstOrNull(),
                overlay = AppOverlay.NONE,
                subpageNavFocused = false,
                backFocused = false
            )
        }
    }

    private fun openGuide(
        state: AppSessionState,
        topic: GuideTopic?,
        returnTo: GuideReturnTarget
    ): AppSessionState = state.copy(
        route = AppRoute.GUIDE,
        guideTopic = topic?.storageKey,
        guideReturnTo = returnTo,
        guideFocus = if (topic == null) {
            GuideCatalog.focusOrder.firstOrNull()
        } else {
            null
        },
        settingsTab = null,
        overlay = AppOverlay.NONE,
        subpageNavFocused = false,
        backFocused = false
    )

    private fun guideTopicClick(state: AppSessionState, topic: GuideTopic): AppSessionState {
        if (state.route != AppRoute.GUIDE) return state
        return state.copy(
            guideTopic = topic.storageKey,
            guideReturnTo = GuideReturnTarget.HOME,
            guideFocus = null,
            settingsTab = null,
            overlay = AppOverlay.NONE,
            subpageNavFocused = false,
            backFocused = false
        )
    }

    private fun moveGuideFocus(
        state: AppSessionState,
        direction: SessionDirection,
        guideTwoColumns: Boolean
    ): AppSessionState {
        val topic = GuideCatalog.resolve(state.guideTopic)
        val back = GuideCatalog.backFocusKey
        // 阅读页：默认不聚焦返回按钮；向上/左进入返回按钮，再向左进入左侧导航；下/右回到阅读内容。
        if (state.route == AppRoute.SAFETY || topic != null) {
            val current = state.guideFocus
            return when (direction) {
                SessionDirection.UP, SessionDirection.LEFT -> when (current) {
                    back -> enterLeftNav(state)
                    else -> state.copy(guideFocus = back)
                }
                SessionDirection.DOWN, SessionDirection.RIGHT -> when (current) {
                    back -> state.copy(guideFocus = null)
                    else -> state
                }
            }
        }
        // 目录页：返回按钮在上方；其余按列导航（平板两列，掌机一列）。
        val current = state.guideFocus
        if (current == null || current == back) {
            return when (direction) {
                SessionDirection.UP -> state.copy(guideFocus = back)
                SessionDirection.DOWN -> state.copy(
                    guideFocus = GuideCatalog.focusColumns(guideTwoColumns).first().firstOrNull()?.storageKey
                )
                SessionDirection.LEFT -> if (current == back) enterLeftNav(state) else state
                SessionDirection.RIGHT -> state.copy(
                    guideFocus = GuideCatalog.focusColumns(guideTwoColumns).first().firstOrNull()?.storageKey
                )
            }
        }
        val columns = GuideCatalog.focusColumns(guideTwoColumns)
        val colIndex = columns.indexOfFirst { column -> column.any { it.storageKey == current } }
        if (colIndex < 0) return state.copy(guideFocus = back)
        val column = columns[colIndex]
        val index = column.indexOfFirst { it.storageKey == current }.coerceAtLeast(0)
        return when (direction) {
            SessionDirection.UP -> if (index == 0) {
                state.copy(guideFocus = back)
            } else {
                state.copy(guideFocus = column[index - 1].storageKey)
            }
            SessionDirection.DOWN -> if (index < column.lastIndex) {
                state.copy(guideFocus = column[index + 1].storageKey)
            } else {
                state
            }
            SessionDirection.LEFT -> if (colIndex > 0) {
                val target = columns[colIndex - 1]
                state.copy(guideFocus = target[index.coerceAtMost(target.lastIndex)].storageKey)
            } else {
                enterLeftNav(state)
            }
            SessionDirection.RIGHT -> if (colIndex < columns.lastIndex) {
                val target = columns[colIndex + 1]
                state.copy(guideFocus = target[index.coerceAtMost(target.lastIndex)].storageKey)
            } else {
                state
            }
        }
    }

    private fun confirmGuide(state: AppSessionState): AppSessionState {
        val focus = state.guideFocus
        if (state.route == AppRoute.SAFETY) {
            return if (focus == GuideCatalog.backFocusKey) back(state) else state
        }
        val topic = GuideCatalog.resolve(state.guideTopic)
        if (topic != null) {
            return if (focus == GuideCatalog.backFocusKey) back(state) else state
        }
        if (focus == null) return state
        if (focus == GuideCatalog.backFocusKey) return back(state)
        val selected = GuideCatalog.resolve(focus) ?: return state
        return state.copy(
            guideTopic = selected.storageKey,
            guideReturnTo = GuideReturnTarget.HOME,
            guideFocus = null,
            subpageNavFocused = false,
            backFocused = false
        )
    }

    private fun toggleDropdown(state: AppSessionState, home: HomeUiModel?): AppSessionState {
        if (state.overlay == AppOverlay.DEVICE_DROPDOWN) {
            return state.copy(overlay = AppOverlay.NONE)
        }
        val items = home?.dropdownItems.orEmpty()
        val initial = items.firstOrNull() ?: SEARCH_DROPDOWN_ITEM
        return state.copy(
            overlay = AppOverlay.DEVICE_DROPDOWN,
            dropdownFocus = initial.kind,
            dropdownFocusKey = initial.key
        )
    }

    private fun dropdownClick(
        state: AppSessionState,
        kind: DeviceDropdownKind
    ): AppSessionState = when (kind) {
        DeviceDropdownKind.CURRENT -> state.copy(route = AppRoute.CONTROL, overlay = AppOverlay.NONE)
        DeviceDropdownKind.SEARCH -> state.copy(route = AppRoute.DISCOVER, overlay = AppOverlay.NONE)
        // 历史设备连接由 ViewModel 用真实绑定/连接门禁处理；纯 reducer 只关闭菜单。
        DeviceDropdownKind.HISTORY -> state.copy(overlay = AppOverlay.NONE)
    }

    private val SEARCH_DROPDOWN_ITEM = DeviceDropdownItem(
        kind = DeviceDropdownKind.SEARCH,
        name = "搜索附近机器人",
        key = DROPDOWN_KEY_SEARCH
    )

    private fun featureFocusKey(feature: HomeFeatureId): HomeFocusKey = when (feature) {
        HomeFeatureId.DEVICES -> HomeFocusKey.NAV_DEVICES
        HomeFeatureId.GUIDE -> HomeFocusKey.NAV_GUIDE
        HomeFeatureId.SAFETY -> HomeFocusKey.NAV_SAFETY
        HomeFeatureId.SETTINGS -> HomeFocusKey.NAV_SETTINGS
        HomeFeatureId.ABOUT -> HomeFocusKey.NAV_ABOUT
    }

    private fun featureClick(state: AppSessionState, feature: HomeFeatureId): AppSessionState {
        val route = when (feature) {
            HomeFeatureId.DEVICES -> AppRoute.MY_DEVICES
            HomeFeatureId.GUIDE -> AppRoute.GUIDE
            HomeFeatureId.SAFETY -> AppRoute.SAFETY
            HomeFeatureId.SETTINGS -> AppRoute.SETTINGS
            HomeFeatureId.ABOUT -> AppRoute.SETTINGS
        }
        val next = when (feature) {
            HomeFeatureId.GUIDE -> openGuide(state, null, GuideReturnTarget.HOME)
            HomeFeatureId.SAFETY -> openGuide(state, GuideTopic.SAFETY, GuideReturnTarget.HOME_SHORTCUT)
                .copy(route = AppRoute.SAFETY, guideTopic = GuideTopic.SAFETY.storageKey)
            HomeFeatureId.SETTINGS -> state.copy(
                route = route,
                guideTopic = null,
                guideReturnTo = GuideReturnTarget.HOME,
                guideFocus = null,
                settingsTab = null,
                overlay = AppOverlay.NONE
            )
            HomeFeatureId.ABOUT -> state.copy(
                route = AppRoute.SETTINGS,
                guideTopic = null,
                guideReturnTo = GuideReturnTarget.HOME,
                guideFocus = null,
                settingsTab = "about",
                overlay = AppOverlay.NONE
            )
            else -> state.copy(
                route = route,
                guideTopic = null,
                guideReturnTo = GuideReturnTarget.HOME,
                guideFocus = null,
                settingsTab = null,
                overlay = AppOverlay.NONE
            )
        }
        return next.copy(
            focus = featureFocusKey(feature),
            overlay = AppOverlay.NONE,
            subpageNavFocused = false,
            backFocused = false
        )
    }

    private fun ctaClick(state: AppSessionState, action: HomeCtaAction): AppSessionState = when (action) {
        HomeCtaAction.OPEN_DISCOVER -> state.copy(route = AppRoute.DISCOVER, overlay = AppOverlay.NONE)
        HomeCtaAction.OPEN_CONFIRM -> state.copy(route = AppRoute.CONFIRM, overlay = AppOverlay.NONE)
        HomeCtaAction.OPEN_CONTROL -> state.copy(route = AppRoute.CONTROL, overlay = AppOverlay.NONE)
        HomeCtaAction.NONE -> state
    }

    private fun calloutClick(state: AppSessionState, action: HomeCalloutAction): AppSessionState = when (action) {
        HomeCalloutAction.OPEN_GUIDE_CONNECT ->
            openGuide(state, GuideTopic.CONNECT, GuideReturnTarget.HOME_SHORTCUT)
        HomeCalloutAction.OPEN_GUIDE_CONTROL ->
            openGuide(state, GuideTopic.HANDHELD, GuideReturnTarget.HOME_SHORTCUT)
        HomeCalloutAction.OPEN_SETTINGS -> state.copy(
            route = AppRoute.SETTINGS,
            guideTopic = null,
            guideReturnTo = GuideReturnTarget.HOME,
            guideFocus = null,
            settingsTab = "motion",
            overlay = AppOverlay.NONE,
            focus = HomeFocusKey.NAV_SETTINGS,
            subpageNavFocused = false,
            backFocused = false
        )
        HomeCalloutAction.OPEN_ABOUT -> state.copy(
            route = AppRoute.SETTINGS,
            guideTopic = null,
            guideReturnTo = GuideReturnTarget.HOME,
            guideFocus = null,
            settingsTab = "about",
            overlay = AppOverlay.NONE,
            focus = HomeFocusKey.NAV_ABOUT,
            subpageNavFocused = false,
            backFocused = false
        )
    }

    private fun toolClick(state: AppSessionState, id: HomeToolId): AppSessionState = when (id) {
        HomeToolId.QUICKSTART ->
            openGuide(state, GuideTopic.QUICKSTART, GuideReturnTarget.HOME_SHORTCUT)
        HomeToolId.DETAIL -> state.copy(detailMode = !state.detailMode)
        HomeToolId.CENTER -> state.copy(detailMode = false, subpageNavFocused = false)
        HomeToolId.FAQ ->
            openGuide(state, GuideTopic.FAQ, GuideReturnTarget.HOME_SHORTCUT)
    }

    private val TOOL_FOCUS_ORDER = listOf(
        HomeFocusKey.TOOL_QUICKSTART,
        HomeFocusKey.TOOL_DETAIL,
        HomeFocusKey.TOOL_CENTER,
        HomeFocusKey.TOOL_FAQ
    )

    private val DEFAULT_STAGE_FOCUS = TOOL_FOCUS_ORDER
}
