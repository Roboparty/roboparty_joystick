// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

/** 从 GUIDE 阅读页返回时的目标页。 */
enum class GuideReturnTarget {
    HOME,
    HOME_SHORTCUT,
    SETTINGS
}

enum class GuideGroup(val title: String) {
    GET_STARTED("开始使用"),
    CONTROL("操控"),
    SAFETY_END("安全与收尾"),
    HELP("帮助")
}

/**
 * 使用引导目录条目。
 *
 * [storageKey] 同时兼容早期会话路由里的中文主题键和 Home 快捷入口文案；
 * [id] 与 HTML 原型的 `data-guide` 保持一致。
 */
enum class GuideTopic(
    val id: String,
    val storageKey: String,
    val title: String,
    val group: GuideGroup
) {
    QUICKSTART("quickstart", "快速上手", "快速上手", GuideGroup.GET_STARTED),
    CONNECT("connect", "连接方式", "连接与配对", GuideGroup.GET_STARTED),
    STARTUP("startup", "开机及起身", "开机及起身", GuideGroup.GET_STARTED),
    HANDHELD("handheld", "操控方式", "实体手柄操作", GuideGroup.CONTROL),
    JOYSTICK("joystick", "虚拟摇杆操作", "虚拟摇杆操作", GuideGroup.CONTROL),
    SAFETY("safety", "安全须知", "安全须知", GuideGroup.SAFETY_END),
    SHUTDOWN("shutdown", "结束控制与关机", "结束控制与关机", GuideGroup.SAFETY_END),
    FAQ("faq", "常见问题", "常见问题", GuideGroup.HELP)
}

data class GuideCardItem(
    val topic: GuideTopic
)

data class GuideGroupItem(
    val group: GuideGroup,
    val topics: List<GuideTopic>
)

data class GuideArticle(
    val title: String,
    val body: String
)

data class GuideDocCard(
    val title: String,
    val body: String
)

object GuideCatalog {
    const val DIRECTORY_TITLE = "使用引导"
    const val DIRECTORY_SUBTITLE = "了解机器人连接、操控与安全规范"
    const val TOPIC_SUBTITLE = "操作说明"
    const val SAFETY_SUBTITLE = "阅读机器人操作安全注意事项"
    const val BACK_TO_HOME = "返回首页"
    const val BACK_TO_DIRECTORY = "返回使用引导"
    const val BACK_TO_SETTINGS = "返回设置"

    val directoryGroups: List<GuideGroupItem> = listOf(
        GuideGroupItem(GuideGroup.GET_STARTED, listOf(GuideTopic.QUICKSTART, GuideTopic.CONNECT, GuideTopic.STARTUP)),
        GuideGroupItem(GuideGroup.CONTROL, listOf(GuideTopic.HANDHELD, GuideTopic.JOYSTICK)),
        GuideGroupItem(GuideGroup.SAFETY_END, listOf(GuideTopic.SAFETY, GuideTopic.SHUTDOWN)),
        GuideGroupItem(GuideGroup.HELP, listOf(GuideTopic.FAQ))
    )

    val directoryTopics: List<GuideTopic> = directoryGroups.flatMap { it.topics }

    /**
     * 目录列划分：平板两列时左列为「开始使用 + 安全与收尾」，右列为「操控 + 帮助」，
     * 与 GuidePage 的 chunked(2) 两列分组布局一致；掌机单列时全部主题一列。
     */
    val twoColumnTopics: List<List<GuideTopic>> = listOf(
        listOf(
            GuideTopic.QUICKSTART,
            GuideTopic.CONNECT,
            GuideTopic.STARTUP,
            GuideTopic.SAFETY,
            GuideTopic.SHUTDOWN
        ),
        listOf(
            GuideTopic.HANDHELD,
            GuideTopic.JOYSTICK,
            GuideTopic.FAQ
        )
    )

    fun focusColumns(twoColumns: Boolean): List<List<GuideTopic>> =
        if (twoColumns) twoColumnTopics else listOf(directoryTopics)

    val focusOrder: List<String> = directoryTopics.map { it.storageKey }
    val backFocusKey: String = "back"

    val safetyDocs: List<GuideDocCard> = listOf(
        GuideDocCard(
            title = "吊绳使用与关机规程",
            body = "上电开机、失能回退及结束控制断电前，请确认机器人已正确悬挂并处于可靠承重保护状态，避免机器人因失去支撑倾倒。"
        ),
        GuideDocCard(
            title = "无线通信与软件停止边界",
            body = "无线环境可能影响通信稳定性。应用内的「停止运动」及实体手柄 A+B 组合键均为软件停止请求，不等同于机器人本体独立硬件急停装置。"
        ),
        GuideDocCard(
            title = "现场物理安全防护",
            body = "操作现场须保持人员隔离区畅通，配备承重吊绳及随时可达的独立硬件急停装置。每次启动复位或运动前请务必确认周围无人及障碍物。"
        )
    )

    private val articles: Map<GuideTopic, List<GuideArticle>> = mapOf(
        GuideTopic.QUICKSTART to listOf(
            GuideArticle(
                "选择机器人",
                "从首页点「连接机器人」，搜索并连接附近机器人热点；已配对的机器人会直接进入设备确认页。"
            ),
            GuideArticle(
                "确认设备与提示",
                "核对名称、设备标识和速度上限，再点「开始控制」。首次进入时会显示三项安全须知，逐项确认后才能继续。"
            ),
            GuideArticle(
                "查看控制与状态",
                "进入控制页后，界面按机器人真实上报显示失能、使能、复位、推理等本体状态；机器人画面为状态示意，不代表真实关节姿态或实时视频。"
            )
        ),
        GuideTopic.CONNECT to listOf(
            GuideArticle(
                "选择通信方式",
                "连接机器人 AP 热点后即可与机器人通信，连接期间该网络通常无法上网。未配对设备会先进入首次配对。"
            ),
            GuideArticle(
                "完成首次配对",
                "按页面提示完成与机器人的首次配对。支持灯色配对的设备按灯光顺序确认；不支持灯色或作为备用时使用 6 位配对码。"
            ),
            GuideArticle(
                "按顺序输入颜色",
                "观察机器人胸前闪灯，依次点选四次对应的颜色。颜色可能重复；错过闪灯时点「重放」，核对后再确认配对。"
            )
        ),
        GuideTopic.STARTUP to listOf(
            GuideArticle(
                "开机与连接",
                "连接与操作从机器人已开机、可被连接的状态开始。实机上电和起身操作请查阅对应设备的正式规程。"
            ),
            GuideArticle(
                "查看控制状态",
                "控制工作台按机器人真实上报显示失能、使能、复位和推理。界面高亮当前状态，并标出下一步可选状态。"
            ),
            GuideArticle(
                "查看确认步骤",
                "进入复位或失能前需要确认现场安全。取消后保留原状态，确认后等待机器人反馈；状态未知时不会伪造已恢复。"
            )
        ),
        GuideTopic.HANDHELD to listOf(
            GuideArticle(
                "方向键、A 和 B",
                "方向键移动焦点，A 确认，B 返回或取消。控制页上方的 A、B 提示会随当前状态变化。"
            ),
            GuideArticle(
                "移动与转向",
                "在控制页中，用左摇杆移动，LT 向左转，RT 向右转；松开摇杆后输入归零。"
            ),
            GuideArticle(
                "模式与停止",
                "X 选择行走，Y 选择跟随；具体模式随设备而变。同时按 A 和 B 可发出软件停止请求，反馈结果显示在控制区。"
            )
        ),
        GuideTopic.JOYSTICK to listOf(
            GuideArticle(
                "切换到平板",
                "平板没有实体手柄，页面会隐藏手柄键帽，并在右侧显示虚拟摇杆和触控模式菜单。"
            ),
            GuideArticle(
                "拖动左摇杆",
                "向任意方向拖动以移动，松开后摇杆回中。控件变灰时，先查看顶部状态或画面中的提示。"
            ),
            GuideArticle(
                "拖动右摇杆",
                "向左或向右拖动以转向。下方菜单用于选择运动模式。"
            )
        ),
        GuideTopic.SHUTDOWN to listOf(
            GuideArticle(
                "查看停止反馈",
                "在控制中点「停止运动」，查看停止请求的反馈。收到停止确认后，页面会锁定操控，并显示后续可用操作。"
            ),
            GuideArticle(
                "结束控制会话",
                "点「结束控制」后按页面提示完成确认。会话结束后，设备连接仍然保留，可选择「断开连接」。"
            ),
            GuideArticle(
                "关机说明",
                "软件停止、结束控制和断开连接是不同操作。实机断电请遵循对应设备的正式规程。"
            )
        ),
        GuideTopic.FAQ to listOf(
            GuideArticle(
                "如何切换视角？",
                "控制页默认从机器人身后观察。可切换第一/第三视角，拖动画面可环顾，双击回正；机器人画面为状态示意，不显示实机视频。"
            ),
            GuideArticle(
                "为什么不能开始控制？",
                "连接后需通过身份、协议与能力校验，并核对设备信息；校验未通过时不能开始控制，可断开连接或重新配对后重试。"
            ),
            GuideArticle(
                "如何重新配对或确认安全须知？",
                "在本机删除该机器人的配对记录后可重新配对。首次安全须知按机器人和内容版本记录，内容更新后会重新确认。"
            )
        )
    )

    fun resolve(raw: String?): GuideTopic? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return GuideTopic.entries.firstOrNull {
            it.id.equals(value, ignoreCase = true) ||
                it.storageKey == value ||
                it.title == value
        }
    }

    fun articles(topic: GuideTopic): List<GuideArticle> = articles[topic].orEmpty()

    fun subtitle(topic: GuideTopic?): String = when (topic) {
        null -> DIRECTORY_SUBTITLE
        GuideTopic.SAFETY -> SAFETY_SUBTITLE
        else -> TOPIC_SUBTITLE
    }

    fun backLabel(target: GuideReturnTarget, directory: Boolean): String = when {
        directory || target == GuideReturnTarget.HOME_SHORTCUT -> BACK_TO_HOME
        target == GuideReturnTarget.SETTINGS -> BACK_TO_SETTINGS
        else -> BACK_TO_DIRECTORY
    }
}
