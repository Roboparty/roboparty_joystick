// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperCommandHandlerTest {

    private class FakeBackend : DeveloperCommandBackend {
        var enabled = false
        var showDebug = false
        var changed = 0
        var currentId: String? = null
        val items = mutableListOf<VirtualRobotRow>()
        val debugs = mutableMapOf<String, VirtualRobotDebugState>()

        private fun row(id: String, name: String, paired: Boolean = false, method: String = "color") =
            VirtualRobotRow(
                id = id,
                name = name,
                model = "RP1.3",
                paired = paired,
                method = method,
                code = "123456",
                colors = listOf("red", "yellow", "blue", "green")
            )

        override fun devEnabled(): Boolean = enabled
        override fun showVirtualDebug(): Boolean = showDebug
        override fun setDevEnabled(enabled: Boolean) {
            this.enabled = enabled
        }
        override fun setShowVirtualDebug(enabled: Boolean) {
            showDebug = enabled
        }
        override fun rows(): List<VirtualRobotRow> = items
        override fun add(name: String): VirtualRobotRow {
            val id = (items.size + 1).toString()
            return row(id, name.ifBlank { "虚拟机器人 $id" }).also { items += it }
        }
        override fun rename(id: String, name: String): VirtualRobotRow? {
            val index = items.indexOfFirst { it.id == id }
            if (index < 0) return null
            val updated = items[index].copy(name = name)
            items[index] = updated
            return updated
        }
        override fun remove(id: String): Boolean = items.removeAll { it.id == id }
        override fun clear(): Int {
            val size = items.size
            items.clear()
            if (currentId != null && items.none { it.id == currentId }) currentId = null
            return size
        }
        override fun select(id: String): Boolean? {
            val item = items.firstOrNull { it.id == id } ?: return null
            currentId = id
            return item.paired
        }
        override fun refreshPrompt(id: String): VirtualRobotRow? {
            val index = items.indexOfFirst { it.id == id }
            if (index < 0) return null
            val updated = items[index].copy(colors = listOf("green", "blue", "yellow", "red"))
            items[index] = updated
            return updated
        }
        override fun currentRobot(): VirtualRobotRow? =
            currentId?.let { id -> items.firstOrNull { it.id == id } }
        override fun debug(robotId: String): VirtualRobotDebugState? =
            if (items.any { it.id == robotId }) {
                debugs[robotId] ?: VirtualRobotDebugState(robotId)
            } else {
                null
            }
        override fun onChanged() {
            changed++
        }
    }

    private fun dispatch(handler: DeveloperCommandHandler, line: String): CommandReply =
        CommandRouter("entry", handler.specs()).dispatch(line.split(" ").filter { it.isNotBlank() })

    @Test
    fun `dev on off status toggles and notifies`() {
        val backend = FakeBackend()
        val handler = DeveloperCommandHandler(backend)
        assertEquals("ok enabled=0 show_debug=0 selected=none", dispatch(handler, "dev status").resultData())
        assertTrue(dispatch(handler, "dev on").body.contains("developer_mode=1"))
        assertTrue(backend.enabled)
        assertEquals(1, backend.changed)
        assertTrue(dispatch(handler, "dev off").body.contains("developer_mode=0"))
        assertEquals(2, backend.changed)
    }

    @Test
    fun `virtual lifecycle list add rename refresh prompt select status`() {
        val backend = FakeBackend()
        val handler = DeveloperCommandHandler(backend)
        assertEquals("ok robots=0", dispatch(handler, "virtual list").resultData())
        val added = dispatch(handler, "virtual add 客厅 机器人")
        assertTrue(added.body.contains("id=1 name=客厅 机器人 model=RP1.3"))
        assertTrue(dispatch(handler, "virtual list").body.contains("id=1 name=客厅 机器人"))

        assertTrue(dispatch(handler, "virtual rename 1 书房").body.contains("name=书房"))
        assertTrue(dispatch(handler, "virtual select 1").body.contains("paired=0 host=virtual://1"))
        assertEquals(
            "ok id=1 method=color colors=red,yellow,blue,green",
            dispatch(handler, "virtual prompt").resultData()
        )
        assertEquals(
            "ok refreshed id=1 method=color colors=green,blue,yellow,red",
            dispatch(handler, "virtual refresh 1").resultData()
        )
        backend.debugs["1"] = VirtualRobotDebugState(
            robotId = "1",
            connected = true,
            lease = "HELD",
            bodyState = "inference",
            frameCount = 7,
            lastInput = "lx=0.00 ly=0.00 lt=0.00 rt=0.00 keys=-",
            lastStopReceipt = "stopped:r1"
        )
        val status = dispatch(handler, "virtual status").body
        assertTrue(status.contains("connected=1 lease=HELD body=inference frames=7"))
        assertTrue(dispatch(handler, "virtual clear").body.contains("cleared=1"))
        assertEquals("ok robots=0", dispatch(handler, "virtual list").resultData())
    }

    @Test
    fun `missing robot and prompt without selection fail clearly`() {
        val backend = FakeBackend()
        val handler = DeveloperCommandHandler(backend)
        assertEquals(CommandReply.FAILED, dispatch(handler, "virtual remove 9").code)
        assertEquals(CommandReply.FAILED, dispatch(handler, "virtual prompt").code)
        assertEquals(CommandReply.BAD_ARGS, dispatch(handler, "virtual rename 1").code)
        val defaultNamed = dispatch(handler, "virtual add")
        assertTrue(defaultNamed.body.contains("name=虚拟机器人 1"))
    }
}
