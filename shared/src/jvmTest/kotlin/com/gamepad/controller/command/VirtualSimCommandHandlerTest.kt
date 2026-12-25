// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.command

import com.gamepad.controller.data.service.VirtualControlChannel
import com.gamepad.controller.data.virtual.VirtualRobotDebugState
import com.gamepad.controller.data.virtual.VirtualRobotManager
import com.gamepad.controller.data.virtual.VirtualRobotStorage
import com.gamepad.controller.data.virtual.VirtualTargets
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualSimCommandHandlerTest {

    private class MemoryStorage : VirtualRobotStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(json: String) {
            value = json
        }
    }

    private class Harness {
        val robots = VirtualRobotManager(MemoryStorage(), { 1_000L }, Random(7)).apply { add("客厅") }
        val channel = VirtualControlChannel(robots)
        var currentId: String? = null
        val backend = object : DeveloperCommandBackend {
            private fun row(profile: com.gamepad.controller.data.virtual.VirtualRobotProfile) =
                VirtualRobotRow(
                    id = profile.id,
                    name = profile.name,
                    model = profile.model,
                    paired = false,
                    method = profile.pairingMethod,
                    code = profile.pairingCode,
                    colors = profile.pairingColors
                )

            override fun devEnabled(): Boolean = true
            override fun showVirtualDebug(): Boolean = true
            override fun setDevEnabled(enabled: Boolean) = Unit
            override fun setShowVirtualDebug(enabled: Boolean) = Unit
            override fun rows(): List<VirtualRobotRow> = robots.all().map(::row)
            override fun add(name: String): VirtualRobotRow = row(robots.add(name))
            override fun rename(id: String, name: String): VirtualRobotRow? =
                robots.rename(id, name)?.let(::row)
            override fun remove(id: String): Boolean = robots.remove(id)
            override fun clear(): Int = robots.clear().size
            override fun select(id: String): Boolean? {
                robots.get(id) ?: return null
                currentId = id
                return false
            }
            override fun refreshPrompt(id: String): VirtualRobotRow? =
                robots.refreshPrompt(id)?.let(::row)
            override fun currentRobot(): VirtualRobotRow? = currentId?.let { id ->
                robots.get(id)?.let(::row)
            }
            override fun debug(robotId: String): VirtualRobotDebugState? =
                if (robots.get(robotId) != null) robots.debug(robotId) else null
            override fun onChanged() = Unit
        }
        val sim = VirtualSimCommandHandler(backend, channel)
        val router = CommandRouter("entry", DeveloperCommandHandler(backend).specs() + sim.specs())

        fun dispatch(line: String): CommandReply = router.dispatch(Argv.split(line))
        fun connect() = runBlocking {
            channel.connect(VirtualTargets.host("1"), VirtualTargets.DEFAULT_PORT)
        }
        fun close() = channel.destroy()
    }

    @Test
    fun `help lists all virtual simulator command groups`() {
        val harness = Harness()
        try {
            val help = harness.router.help(listOf("virtual"))
            assertEquals(CommandReply.OK, help.code)
            listOf(
                "virtual telemetry status",
                "virtual telemetry battery",
                "virtual telemetry imu",
                "virtual telemetry motors",
                "virtual skill catalog",
                "virtual skill run",
                "virtual skill progress",
                "virtual state protection",
                "virtual inference start",
                "virtual link drop",
                "virtual lease lost",
                "virtual lease takeover",
                "virtual stop fail",
                "virtual reset"
            ).forEach { usage ->
                assertTrue("help should contain $usage", help.body.contains(usage))
            }
        } finally {
            harness.close()
        }
    }

    @Test
    fun `target resolution validation and clear error codes`() {
        val harness = Harness()
        try {
            val noTarget = harness.dispatch("virtual telemetry status")
            assertEquals(CommandReply.FAILED, noTarget.code)
            assertTrue(noTarget.body.contains("未选择虚拟机器人"))

            assertEquals(CommandReply.OK, harness.dispatch("virtual select 1").code)
            val missing = harness.dispatch("virtual telemetry status --id 9")
            assertEquals(CommandReply.FAILED, missing.code)
            assertTrue(missing.body.contains("virtual robot not found: 9"))

            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry battery 120").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry battery abc").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry imu --roll nope").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry motors 0").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry motors 4 --mode 9").code)
            assertEquals(
                CommandReply.BAD_ARGS,
                harness.dispatch("virtual telemetry battery 20 --unknown 1").code
            )
            assertEquals(
                CommandReply.BAD_ARGS,
                harness.dispatch("virtual state protection bogus").code
            )
            assertEquals(
                CommandReply.BAD_ARGS,
                harness.dispatch("virtual lease outcome bogus").code
            )
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual skill run").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual state body fly").code)
            assertEquals(CommandReply.BAD_ARGS, harness.dispatch("virtual telemetry status extra").code)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `telemetry skill state and reset commands work preconnect and live`() {
        val harness = Harness()
        try {
            assertEquals(CommandReply.OK, harness.dispatch("virtual select 1").code)
            // 遥测/目录/异常配置允许在连接前显式注入。
            val battery = harness.dispatch("virtual telemetry battery 15 --voltage 47.5 --temp 33")
            assertEquals(CommandReply.OK, battery.code)
            assertTrue(battery.body.contains("battery=1 soc=15.0 voltage=47.50"))
            assertTrue(battery.body.contains("temp=33.0"))
            val imu = harness.dispatch("virtual telemetry imu --yaw 30 --temp 28")
            assertEquals(CommandReply.OK, imu.code)
            assertTrue(imu.body.contains("yaw=30.0"))
            val motors = harness.dispatch("virtual telemetry motors 4 --error-code 5 --temp 41")
            assertEquals(CommandReply.OK, motors.code)
            assertTrue(motors.body.contains("motors=4 motor_count=4 motor_error=5"))
            val status = harness.dispatch("virtual telemetry status")
            assertTrue(status.body.contains("battery=1 soc=15.0"))
            assertTrue(status.body.contains("imu=1 roll=0.0 pitch=0.0 yaw=30.0"))
            assertTrue(status.body.contains("motors=4"))

            val catalog = harness.dispatch("virtual skill catalog default")
            assertEquals(CommandReply.OK, catalog.code)
            assertTrue(catalog.body.contains("catalog=5"))
            assertTrue(harness.dispatch("virtual skill status").body.contains("catalog=5"))

            // 需要连接的操作在未连接时明确 NOT_READY。
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual skill run wave/motion/wave").code)
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual state body disabled").code)
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual inference start").code)
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual link drop").code)
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual lease lost").code)
            assertEquals(CommandReply.NOT_READY, harness.dispatch("virtual lease takeover").code)

            harness.connect()
            val setStatus = harness.dispatch("virtual status")
            assertTrue(setStatus.body.contains("connected=1"))
            assertTrue(setStatus.body.contains("soc=15.0"))
            assertTrue(setStatus.body.contains("catalog=5"))

            val run = harness.dispatch("virtual skill run wave/motion/wave --progress 0.25")
            assertEquals(CommandReply.OK, run.code)
            assertTrue(run.body.contains("started skill=wave/motion/wave progress=0.25 state=playing"))
            val progress = harness.dispatch("virtual skill progress 0.5")
            assertTrue(progress.body.contains("progress=0.50 state=playing locked=1"))
            val complete = harness.dispatch("virtual skill complete")
            assertTrue(complete.body.contains("progress=1.00 state=completed locked=1"))
            val abort = harness.dispatch("virtual skill abort")
            assertTrue(abort.body.contains("returned active=none state=idle"))
            assertEquals(
                CommandReply.FAILED,
                harness.dispatch("virtual skill abort").code
            )

            val stale = harness.dispatch("virtual state stale")
            assertTrue(stale.body.contains("stale=1"))
            assertTrue(harness.dispatch("virtual state normal").body.contains("stale=0"))
            val unknown = harness.dispatch("virtual state unknown")
            assertTrue(unknown.body.contains("body=unknown"))
            assertTrue(harness.dispatch("virtual state normal").body.contains("body=inference"))
            assertTrue(harness.dispatch("virtual state protection protect_failed").body.contains("protection=protect_failed"))
            assertTrue(harness.dispatch("virtual state protect none").body.contains("protection=none"))

            val stop = harness.dispatch("virtual inference stop")
            assertTrue(stop.body.contains("body=reset inference=STOPPED"))
            assertEquals(CommandReply.FAILED, harness.dispatch("virtual inference policy amp").code)
            val start = harness.dispatch("virtual inference start --policy amp")
            assertEquals(CommandReply.OK, start.code)
            assertTrue(start.body.contains("inference=RUNNING policy=amp"))
            assertTrue(harness.dispatch("virtual inference policy soft").body.contains("inference=RUNNING policy=soft"))
            assertTrue(harness.dispatch("virtual state body disabled").body.contains("body=disabled"))
            assertTrue(harness.dispatch("virtual inference status").body.contains("inference=STOPPED"))

            val drop = harness.dispatch("virtual link drop")
            assertEquals(CommandReply.OK, drop.code)
            assertTrue(drop.body.contains("connected=0"))
            assertTrue(drop.body.contains("link=dropped"))
            val restore = harness.dispatch("virtual link restore")
            assertEquals(CommandReply.OK, restore.code)
            assertTrue(restore.body.contains("connected=1"))
            assertTrue(restore.body.contains("link=up"))

            assertTrue(harness.dispatch("virtual lease lost").body.contains("lease=LOST"))
            assertTrue(harness.dispatch("virtual lease busy").body.contains("lease=BUSY"))
            assertTrue(harness.dispatch("virtual lease held").body.contains("lease=HELD"))
            assertTrue(harness.dispatch("virtual lease release").body.contains("lease=IDLE"))
            assertTrue(harness.dispatch("virtual lease held").body.contains("lease=HELD"))
            val takeover = harness.dispatch("virtual lease takeover --from 平板 --request-id t1")
            assertTrue(takeover.body.contains("takeover_request=t1"))
            assertTrue(harness.dispatch("virtual lease status").body.contains("takeover_request=t1"))
            assertTrue(harness.dispatch("virtual lease outcome accepted --request-id t2").body.contains("takeover_status=accepted"))
            assertTrue(harness.dispatch("virtual lease clear").body.contains("takeover_request=none"))

            assertTrue(harness.dispatch("virtual stop fail").body.contains("stop_mode=fail"))
            assertTrue(harness.dispatch("virtual stop unreachable").body.contains("stop_mode=unreachable"))
            assertTrue(harness.dispatch("virtual stop normal").body.contains("stop_mode=normal"))

            val reset = harness.dispatch("virtual reset")
            assertEquals(CommandReply.OK, reset.code)
            assertTrue(reset.body.contains("reset=1"))
            assertTrue(reset.body.contains("body=inference"))
            assertTrue(reset.body.contains("protection=none"))
            val telemetry = harness.dispatch("virtual telemetry status")
            assertTrue(telemetry.body.contains("battery=0 soc=none"))
            assertTrue(telemetry.body.contains("motors=0"))
            assertFalse(telemetry.body.contains("battery=1"))
            val skill = harness.dispatch("virtual skill status")
            assertTrue(skill.body.contains("catalog=0"))
            assertFalse(skill.body.contains("active=wave"))
        } finally {
            harness.close()
        }
    }
}
