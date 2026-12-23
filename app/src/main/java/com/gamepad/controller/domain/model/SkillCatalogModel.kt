// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.domain.model

import roboparty.v1.Skill.SkillCatalog

/** 技能库的三个固定标签页；本轮表情页为空占位。 */
enum class SkillCategory(val label: String) {
    EXPRESSION("表情"),
    ACTION("动作"),
    TALENT("才艺")
}

/** 技能库卡片展示模型，由机器人真实条目 + App 本地中文映射得出。 */
data class SkillItem(
    val id: String,
    val name: String,
    val description: String,
    val category: SkillCategory,
    val requireSlideConfirm: Boolean = false
)

/**
 * 把 rp_server 推送的 SkillCatalog 映射为本地展示模型。
 *
 * 映射按完整条目 id 维护；未映射的 motion 条目以原始名兜底并归入“动作”。
 * 不展示非 motion 条目，也不保留旧的硬编码动作注册表。
 */
object SkillCatalogMapper {
    const val SKILL_DIRECT_FEATURE = "skill-direct-v1"

    private data class LocalMapping(
        val name: String,
        val category: SkillCategory,
        val description: String,
        val requireSlideConfirm: Boolean = false
    )

    private val known = mapOf(
        "wave/motion/wave" to LocalMapping("挥手", SkillCategory.ACTION, "挥手打招呼"),
        "dance0/motion/dance0" to LocalMapping("舞蹈一", SkillCategory.TALENT, ""),
        "dance1/motion/dance1" to LocalMapping("舞蹈二", SkillCategory.TALENT, ""),
        "reach/motion/reach" to LocalMapping("伸手", SkillCategory.ACTION, "向前伸手"),
        "getup/motion/getup" to LocalMapping("起身", SkillCategory.ACTION, "起身站起")
    )

    fun supportsSkillDirect(features: Set<String>): Boolean =
        SKILL_DIRECT_FEATURE in features

    fun map(catalog: SkillCatalog?): List<SkillItem> {
        val entries = catalog?.entriesList ?: return emptyList()
        return entries
            .filter { it.kind == "motion" && it.id.isNotBlank() }
            .map { entry ->
                val local = known[entry.id]
                if (local != null) {
                    SkillItem(
                        id = entry.id,
                        name = local.name,
                        description = local.description,
                        category = local.category,
                        requireSlideConfirm = local.requireSlideConfirm
                    )
                } else {
                    SkillItem(
                        id = entry.id,
                        name = entry.id,
                        description = "",
                        category = SkillCategory.ACTION,
                        requireSlideConfirm = false
                    )
                }
            }
    }

    fun itemsFor(items: List<SkillItem>, category: SkillCategory): List<SkillItem> =
        items.filter { it.category == category }

    /** 按完整条目 id 取中文展示名；未映射条目以原始名兜底。 */
    fun displayName(id: String): String = known[id]?.name ?: id
}
