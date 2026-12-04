package com.panasonicac.controlpro.domain

import java.time.Duration
import java.time.ZonedDateTime

// ---------- Sleep timer ----------
data class SleepConfig(val durationMin: Int, val startTemp: Float, val raiseSteps: Int)
data class SleepStep(val offsetMin: Int, val commands: List<AcCommand>)

object SleepPlanner {
    /** Start cool, raise 1°C a few times through the night, then switch off at the end. */
    fun plan(c: SleepConfig): List<SleepStep> {
        val steps = mutableListOf(
            SleepStep(0, listOf(
                AcCommand.Power(true), AcCommand.Mode(AcMode.COOL),
                AcCommand.Temperature(c.startTemp), AcCommand.Fan(FanSpeed.QUIET)
            ))
        )
        val n = c.raiseSteps.coerceIn(0, 3)
        for (i in 1..n) {
            val t = (c.startTemp + i).coerceAtMost(AcLimits.MAX_TEMP)
            steps += SleepStep(c.durationMin * i / (n + 1), listOf(AcCommand.Temperature(t)))
        }
        steps += SleepStep(c.durationMin, listOf(AcCommand.Power(false)))
        return steps
    }
}

// ---------- Schedule time maths ----------
object ScheduleTime {
    /** daysMask: bit0 = Monday ... bit6 = Sunday. Returns the first matching time strictly after [after]. */
    fun next(after: ZonedDateTime, hour: Int, minute: Int, daysMask: Int): ZonedDateTime? {
        if (daysMask and 127 == 0) return null
        for (d in 0..7) {
            val cand = after.toLocalDate().plusDays(d.toLong()).atTime(hour, minute).atZone(after.zone)
            val bit = 1 shl (cand.dayOfWeek.value - 1)
            if (cand.isAfter(after) && daysMask and bit != 0) return cand
        }
        return null
    }
    fun delayMs(now: ZonedDateTime, target: ZonedDateTime) = Duration.between(now, target).toMillis().coerceAtLeast(0)
}

// ---------- Automation rules ----------
enum class RuleType(val label: String, val help: String) {
    TEMP_ON("Turn on when room is hot", "Needs room temperature. A = room °C, B = target °C"),
    TEMP_OFF("Turn off when room is cool", "Needs room temperature. A = room °C"),
    ECO_AFTER("Switch to Eco after running", "A = hours running, B = eco target °C"),
    RUNTIME_REMINDER("Remind me when running long", "A = hours running")
}
data class Rule(val id: Long, val type: RuleType, val a: Int, val b: Int)
data class AutomationAction(val ruleId: Long, val summary: String, val commands: List<AcCommand>, val notification: String?)

object AutomationEngine {
    const val COOLDOWN_MS = 60 * 60_000L

    fun evaluate(s: AcState, rules: List<Rule>, nowMs: Long, runningSinceMs: Long?, lastFired: Map<Long, Long>): List<AutomationAction> {
        val out = mutableListOf<AutomationAction>()
        val hoursOn = runningSinceMs?.let { (nowMs - it) / 3_600_000.0 }
        for (r in rules) {
            if (nowMs - (lastFired[r.id] ?: 0L) < COOLDOWN_MS) continue
            val room = s.roomTemp
            when (r.type) {
                RuleType.TEMP_ON -> if (!s.power && room != null && room >= r.a)
                    out += AutomationAction(r.id, "Room ${room}°C ≥ ${r.a}°C → turning on at ${r.b}°C",
                        listOf(AcCommand.Power(true), AcCommand.Mode(AcMode.COOL), AcCommand.Temperature(r.b.toFloat())), null)
                RuleType.TEMP_OFF -> if (s.power && room != null && room <= r.a)
                    out += AutomationAction(r.id, "Room ${room}°C ≤ ${r.a}°C → turning off",
                        listOf(AcCommand.Power(false)), null)
                RuleType.ECO_AFTER -> if (s.power && hoursOn != null && hoursOn >= r.a && s.boost != BoostMode.ECO)
                    out += AutomationAction(r.id, "Running ${r.a}h+ → Eco at ${r.b}°C",
                        listOf(AcCommand.Boost(BoostMode.ECO), AcCommand.Temperature(r.b.toFloat())), null)
                RuleType.RUNTIME_REMINDER -> if (s.power && hoursOn != null && hoursOn >= r.a)
                    out += AutomationAction(r.id, "Running ${r.a}h+ → reminder sent", emptyList(),
                        "Your AC has been running for over ${r.a} hours.")
            }
        }
        return out
    }
}

// ---------- Energy estimates (ESTIMATES ONLY) ----------
data class Span(val startMs: Long, val endMs: Long?)

object EnergyEstimator {
    /** Hours of AC runtime inside each [start, end) bucket. Open sessions run until [nowMs]. */
    fun hoursPerBucket(spans: List<Span>, buckets: List<Pair<Long, Long>>, nowMs: Long): List<Double> =
        buckets.map { (bs, be) ->
            spans.sumOf { sp ->
                val s = maxOf(sp.startMs, bs); val e = minOf(sp.endMs ?: nowMs, be)
                if (e > s) (e - s) / 3_600_000.0 else 0.0
            }
        }
    fun kwh(hours: Double, avgWatts: Int) = hours * avgWatts / 1000.0
}
