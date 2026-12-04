package com.panasonicac.controlpro

import com.panasonicac.controlpro.data.miraie.MirAIeProtocol
import com.panasonicac.controlpro.data.miraie.MirAIeSpec
import com.panasonicac.controlpro.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicTest {
    private val utc = ZoneId.of("UTC")

    @Test fun commandEncodeRoundTrip() {
        val l = listOf(AcCommand.Power(true), AcCommand.Temperature(24f), AcCommand.Mode(AcMode.DRY),
            AcCommand.Fan(FanSpeed.QUIET), AcCommand.Boost(BoostMode.ECO))
        assertEquals(l, AcCommand.decodeAll(AcCommand.encodeAll(l)))
        assertNull(AcCommand.decode("garbage"))
    }

    @Test fun sleepPlanShape() {
        val p = SleepPlanner.plan(SleepConfig(480, 25f, 2))
        assertEquals(listOf(0, 160, 320, 480), p.map { it.offsetMin })
        assertTrue(p.last().commands.single() == AcCommand.Power(false))
        assertEquals(AcCommand.Temperature(27f), p[2].commands.single())
    }

    @Test fun sleepPlanClampsTemp() {
        val p = SleepPlanner.plan(SleepConfig(60, 29f, 3))
        assertTrue(p.flatMap { it.commands }.filterIsInstance<AcCommand.Temperature>().all { it.celsius <= AcLimits.MAX_TEMP })
    }

    @Test fun nextOccurrenceSkipsToAllowedDay() {
        // Wednesday 2026-12-02 23:00 UTC, schedule 07:00 on Mon only -> Monday 2026-12-07
        val after = ZonedDateTime.of(2026, 12, 2, 23, 0, 0, 0, utc)
        val n = ScheduleTime.next(after, 7, 0, 1)!!
        assertEquals(7, n.dayOfMonth); assertEquals(7, n.hour)
    }

    @Test fun nextOccurrenceTodayIfLater() {
        val after = ZonedDateTime.of(2026, 12, 1, 6, 0, 0, 0, utc)
        assertEquals(1, ScheduleTime.next(after, 7, 0, Days.ALL)!!.dayOfMonth)
        assertEquals(2, ScheduleTime.next(after.withHour(8), 7, 0, Days.ALL)!!.dayOfMonth)
        assertNull(ScheduleTime.next(after, 7, 0, 0))
    }

    @Test fun automationTempOnAndCooldown() {
        val rule = Rule(1, RuleType.TEMP_ON, 30, 25)
        val hot = AcState(power = false, roomTemp = 31f, updatedAt = 1)
        assertEquals(1, AutomationEngine.evaluate(hot, listOf(rule), 10_000_000, null, emptyMap()).size)
        assertTrue(AutomationEngine.evaluate(hot, listOf(rule), 10_000_000, null, mapOf(1L to 9_999_000L)).isEmpty())
        assertTrue(AutomationEngine.evaluate(hot.copy(roomTemp = null), listOf(rule), 10_000_000, null, emptyMap()).isEmpty())
    }

    @Test fun automationRuntimeReminderNeedsRunTime() {
        val rule = Rule(2, RuleType.RUNTIME_REMINDER, 4, 0)
        val on = AcState(power = true, updatedAt = 1)
        val now = 100L * 3_600_000
        assertEquals(1, AutomationEngine.evaluate(on, listOf(rule), now, now - 5 * 3_600_000, emptyMap()).size)
        assertTrue(AutomationEngine.evaluate(on, listOf(rule), now, now - 3 * 3_600_000, emptyMap()).isEmpty())
    }

    @Test fun energyClipsSpansToBuckets() {
        val h = 3_600_000L
        val hours = EnergyEstimator.hoursPerBucket(listOf(Span(30 * 60_000L, 150 * 60_000L)), listOf(0L to h, h to 2 * h, 2 * h to 3 * h), 10 * h)
        assertEquals(listOf(0.5, 1.0, 0.5), hours)
        assertEquals(1.2, EnergyEstimator.kwh(1.0, 1200), 1e-9)
    }

    @Test fun protocolPayloads() {
        val p = MirAIeProtocol.payloads(AcCommand.Temperature(24f)).single()
        assertEquals("24.0", p.getString("actmp")); assertEquals("an", p.getString("cnt"))
        assertEquals("on", MirAIeProtocol.payloads(AcCommand.Power(true)).single().getString("ps"))
        val eco = MirAIeProtocol.payloads(AcCommand.Boost(BoostMode.ECO))
        assertEquals("off", eco[0].getString("acpm")); assertEquals("on", eco[1].getString("acem"))
    }

    @Test fun louvresAreSeparateCommandsWithOwnFields() {
        val v = MirAIeProtocol.payloads(AcCommand.VSwing(0)).single()
        val h = MirAIeProtocol.payloads(AcCommand.HSwing(3)).single()
        assertEquals(0, v.getInt("acvs")); assertFalse(v.has("achs")); assertEquals(5, v.getInt("ki"))
        assertEquals(3, h.getInt("achs")); assertFalse(h.has("acvs")); assertEquals(6, h.getInt("ki"))
    }

    @Test fun displayCleanNanoeAndTimerPayloads() {
        assertEquals("off", MirAIeProtocol.payloads(AcCommand.Display(false)).single().getString("acdc"))
        assertEquals("on", MirAIeProtocol.payloads(AcCommand.Clean(true)).single().getString("acec"))
        assertEquals("on", MirAIeProtocol.payloads(AcCommand.Nanoe(true)).single().getString("acng"))
        val t = MirAIeProtocol.payloads(AcCommand.CloudTimer(3600, -1)).single()
        assertEquals(3600, t.getJSONArray("actm").getInt(0)); assertEquals(-1, t.getJSONArray("actm").getInt(1)); assertFalse(t.has("ki"))
    }

    @Test fun statusTracksReportedFieldsAndLouvres() {
        val j = JSONObject("""{"ps":"off","acvs":"2","achs":"0","acdc":"on","rmtmp":"62.22"}""")
        val s = MirAIeProtocol.applyStatus(AcState(), j, 1L)
        assertEquals(2, s.vSwing); assertEquals(0, s.hSwing); assertEquals(true, s.display)
        assertTrue(s.supports("acvs")); assertFalse(s.supports("acng")); assertEquals(22.24f, s.roomTemp!!, 0.01f)
    }

    @Test fun roomTempPlainAndPacked() {
        assertEquals(23.12f, MirAIeSpec.parseRoomTemp("23.12")!!, 0.001f)
        assertEquals(22.24f, MirAIeSpec.parseRoomTemp("62.22")!!, 0.01f)
        assertNull(MirAIeSpec.parseRoomTemp("abc")); assertNull(MirAIeSpec.parseRoomTemp("999"))
    }

    @Test fun profileCommandOrderAndRoundTrip() {
        val spec = ProfileSpec(25f, AcMode.COOL, FanSpeed.LOW, BoostMode.ECO, vSwing = 0, hSwing = null, display = false)
        val c = spec.toCommands()
        assertEquals(listOf("power", "mode", "boost", "temp", "fan", "vswing", "display"), c.map { it.encode().substringBefore(":") })
        assertEquals(spec, ProfileSpec.fromCommands(AcCommand.decodeAll(AcCommand.encodeAll(c))))
    }

    @Test fun optionalCommandsNeedReportedField() {
        assertEquals("achs", AcCommand.HSwing(1).requiredField()); assertNull(AcCommand.Power(true).requiredField())
        assertFalse(AcCommand.CloudTimer(1, 1).isVerifiable())
    }

    @Test fun heatHiddenForCoolingOnly() {
        assertFalse(availableModes().contains(AcMode.HEAT)); assertTrue(availableModes().contains(AcMode.AUTO))
    }

    @Test fun protocolStatusParsingIgnoresJunk() {
        val j = JSONObject("""{"ps":"on","actmp":"23.0","rmtmp":"999","acmd":"cool","acfs":"quiet","acpm":"on"}""")
        val s = MirAIeProtocol.applyStatus(AcState(), j, 42L)
        assertTrue(s.power); assertEquals(23f, s.targetTemp); assertNull(s.roomTemp)
        assertEquals(FanSpeed.QUIET, s.fan); assertEquals(BoostMode.POWERFUL, s.boost); assertEquals(42L, s.updatedAt)
    }

    @Test fun deviceParsingFindsNestedDevices() {
        val body = """[{"homeId":"H1","spaces":[{"devices":[{"deviceId":"D1","deviceName":"Bedroom"}]}]}]"""
        val d = MirAIeProtocol.parseDevices(body, "U1").single()
        assertEquals("Bedroom", d.name); assertEquals("U1/H1/D1", d.topicBase)
    }

    @Test fun reflectedCheck() {
        assertTrue(AcCommand.Power(true).isReflectedIn(AcState(power = true)))
        assertFalse(AcCommand.Temperature(20f).isReflectedIn(AcState(targetTemp = 24f)))
    }

    @Test fun temperatureIsClampedToDeviceRange() {
        assertEquals("30.0", MirAIeProtocol.payloads(AcCommand.Temperature(45f)).single().getString("actmp"))
        assertEquals("16.0", MirAIeProtocol.payloads(AcCommand.Temperature(5f)).single().getString("actmp"))
    }

    @Test fun fanSpeedMapping() {
        FanSpeed.values().forEach { f ->
            assertEquals(f.name.lowercase(), MirAIeProtocol.payloads(AcCommand.Fan(f)).single().getString("acfs"))
        }
    }

    @Test fun modeMappingAndAutoSupported() {
        assertEquals("dry", MirAIeProtocol.payloads(AcCommand.Mode(AcMode.DRY)).single().getString("acmd"))
        assertEquals("auto", MirAIeProtocol.payloads(AcCommand.Mode(AcMode.AUTO)).single().getString("acmd"))
    }

    @Test fun convertiGatedAndClamped() {
        assertEquals("cnv", AcCommand.Converti(50).requiredField())
        assertEquals(110, MirAIeProtocol.payloads(AcCommand.Converti(500)).single().getInt("cnv"))
        val s = MirAIeProtocol.applyStatus(AcState(), JSONObject("""{"cnv":"60","bzr":"on"}"""), 1L)
        assertEquals(60, s.converti); assertEquals(true, s.buzzer)
    }

    @Test fun louvreValuesAreIntegersNotStrings() {
        assertTrue(MirAIeProtocol.payloads(AcCommand.VSwing(2)).single().get("acvs") is Int)
    }
}
