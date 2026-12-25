// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.domain.model.AppRoute

/** 当前界面路由快照（与界面共用同一 AppSessionState）。 */
data class UiNavigationSnapshot(
    val route: AppRoute,
    val settingsTab: String?
)

/** 命令行切页/导航后端：由正在运行的界面会话提供，操作真实 App 路由。 */
interface NavigationCommandBackend {
    fun snapshot(): UiNavigationSnapshot?
    fun navigate(route: AppRoute, settingsTab: String?): UiNavigationSnapshot?
}

object NavigationStatusFormatter {
    fun routeName(route: AppRoute): String = when (route) {
        AppRoute.HOME -> "home"
        AppRoute.SETTINGS -> "settings"
        AppRoute.MY_DEVICES -> "mydevices"
        AppRoute.GUIDE -> "guide"
        AppRoute.SAFETY -> "safety"
        AppRoute.DISCOVER -> "discover"
        AppRoute.CONFIRM -> "confirm"
        AppRoute.CONTROL -> "control"
    }

    fun format(snapshot: UiNavigationSnapshot): String =
        "route=${routeName(snapshot.route)} " +
            "settings_tab=${snapshot.settingsTab?.takeIf { it.isNotBlank() } ?: "none"}"
}

/**
 * 调试/自动化切页命令 `ui status` / `ui route <route> [--tab ...]`。
 *
 * 只调用真实界面路由 reducer/动作，不绕过业务门禁，也不在 App 内增加桌面专用切页条。
 */
class NavigationCommandHandler(
    private val backend: NavigationCommandBackend
) {
    private val navRoutes = mapOf(
        "home" to AppRoute.HOME,
        "discover" to AppRoute.DISCOVER,
        "discovery" to AppRoute.DISCOVER,
        "nearby" to AppRoute.DISCOVER,
        "settings" to AppRoute.SETTINGS,
        "mydevices" to AppRoute.MY_DEVICES,
        "my-devices" to AppRoute.MY_DEVICES,
        "devices" to AppRoute.MY_DEVICES,
        "guide" to AppRoute.GUIDE,
        "safety" to AppRoute.SAFETY,
        "confirm" to AppRoute.CONFIRM,
        "control" to AppRoute.CONTROL
    )

    private val settingsTabs = setOf("motion", "controller", "about", "developer")

    fun specs(): List<CommandSpec> = listOf(
        CommandSpec(
            listOf("ui", "status"),
            "ui status",
            "当前页面路由与设置分组（与界面同实现）",
            acceptsArgs = false
        ) { status() },
        CommandSpec(
            listOf("ui", "route"),
            "ui route <home|discover|settings|about|developer|mydevices|guide|safety|confirm|control> [--tab motion|controller|about|developer]",
            "切换当前窗口/设备页面（调试/自动化；页面仍走同一路由 reducer）"
        ) { route(it) }
    )

    private fun status(): CommandReply {
        val snapshot = backend.snapshot()
            ?: throw CommandNotReady("App 未运行；ui 状态与界面共享，先启动 App")
        return CommandReply.ok(NavigationStatusFormatter.format(snapshot))
    }

    private fun route(rest: List<String>): CommandReply {
        val args = CmdArgs.parse(rest, setOf("tab"))
        if (args.positional.size != 1) {
            throw CommandBadArgs(
                "用法: ui route <home|discover|settings|about|developer|mydevices|guide|safety|confirm|control> [--tab ...]"
            )
        }
        val requested = args.positional.single().lowercase()
        val explicitTab = args.flag("tab")?.lowercase()?.also {
            if (it !in settingsTabs) {
                throw CommandBadArgs(
                    "--tab 只能是 motion / controller / about / developer: ${args.flag("tab")}"
                )
            }
        }
        val target: Pair<AppRoute, String?> = when (requested) {
            "about" -> AppRoute.SETTINGS to (explicitTab ?: "about")
            "developer" -> AppRoute.SETTINGS to (explicitTab ?: "developer")
            else -> {
                val route = navRoutes[requested]
                    ?: throw CommandBadArgs(
                        "未知页面: $requested（home|discover|settings|about|developer|mydevices|guide|safety|confirm|control）"
                    )
                if (explicitTab != null && route != AppRoute.SETTINGS) {
                    throw CommandBadArgs("--tab 仅用于 settings/about/developer 页面")
                }
                route to explicitTab
            }
        }
        val snapshot = backend.navigate(target.first, target.second)
            ?: throw CommandNotReady("App 未运行；ui 路由与界面共享，先启动 App")
        return CommandReply.ok(NavigationStatusFormatter.format(snapshot))
    }
}
