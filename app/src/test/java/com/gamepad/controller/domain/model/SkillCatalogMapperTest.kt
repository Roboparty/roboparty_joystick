// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import roboparty.v1.Skill.SkillCatalog
import roboparty.v1.Skill.SkillEntry

class SkillCatalogMapperTest {

    private fun catalog(vararg entries: Pair<String, String>): SkillCatalog {
        val builder = SkillCatalog.newBuilder()
        entries.forEach { (id, kind) ->
            builder.addEntries(SkillEntry.newBuilder().setId(id).setKind(kind).build())
        }
        return builder.build()
    }

    @Test
    fun mapsKnownMotionEntriesToLocalChineseNamesCategoriesAndDescriptions() {
        val items = SkillCatalogMapper.map(catalog(
            "wave/motion/wave" to "motion",
            "dance0/motion/dance0" to "motion",
            "dance1/motion/dance1" to "motion",
            "reach/motion/reach" to "motion",
            "getup/motion/getup" to "motion"
        ))
        assertEquals(listOf("挥手", "舞蹈一", "舞蹈二", "伸手", "起身"), items.map { it.name })
        assertEquals(
            listOf(
                SkillCategory.ACTION, SkillCategory.TALENT, SkillCategory.TALENT,
                SkillCategory.ACTION, SkillCategory.ACTION
            ),
            items.map { it.category }
        )
        assertEquals("挥手打招呼", items[0].description)
        assertEquals("", items[1].description)
        assertEquals("", items[2].description)
        assertEquals("向前伸手", items[3].description)
        assertEquals("起身站起", items[4].description)
        assertTrue(items.all { !it.requireSlideConfirm })
    }

    @Test
    fun unknownMotionFallsBackToRawIdAndActionCategory() {
        val items = SkillCatalogMapper.map(catalog(
            "brand_new/motion/brand_new" to "motion",
            "wave/motion/wave" to "motion"
        ))
        assertEquals(2, items.size)
        assertEquals("brand_new/motion/brand_new", items[0].name)
        assertEquals(SkillCategory.ACTION, items[0].category)
        assertEquals("", items[0].description)
        assertFalse(items[0].requireSlideConfirm)
        assertEquals("挥手", items[1].name)
    }

    @Test
    fun nonMotionEntriesAreNotExposedInSkillLibrary() {
        val items = SkillCatalogMapper.map(catalog(
            "default/latent/x" to "latent",
            "default/live" to "live",
            "default/interrupt" to "interrupt",
            "default/return" to "return",
            "wave/motion/wave" to "motion"
        ))
        assertEquals(listOf("wave/motion/wave"), items.map { it.id })
        assertTrue(items.none { it.name == "握手" || it.name == "鞠躬" || it.name == "点头" })
    }

    @Test
    fun categoriesCanBeEmptyAndCatalogNullIsSafe() {
        assertTrue(SkillCatalogMapper.map(null).isEmpty())
        val items = SkillCatalogMapper.map(catalog("wave/motion/wave" to "motion"))
        assertTrue(SkillCatalogMapper.itemsFor(items, SkillCategory.EXPRESSION).isEmpty())
        assertTrue(SkillCatalogMapper.itemsFor(items, SkillCategory.TALENT).isEmpty())
        assertEquals(1, SkillCatalogMapper.itemsFor(items, SkillCategory.ACTION).size)
    }

    @Test
    fun skillDirectFeatureGatesTheLibrary() {
        assertTrue(SkillCatalogMapper.supportsSkillDirect(setOf("pair-pin-v2", "skill-direct-v1")))
        assertFalse(SkillCatalogMapper.supportsSkillDirect(setOf("pair-pin-v2")))
        assertFalse(SkillCatalogMapper.supportsSkillDirect(emptySet()))
    }
}
