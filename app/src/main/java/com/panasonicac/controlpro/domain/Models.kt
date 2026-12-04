package com.panasonicac.controlpro.domain

import kotlin.math.abs

enum class AcMode(val label: String) { COOL("Cool"), HEAT("Heat"), DRY("Dry"), FAN("Fan"), AUTO("Auto") }
enum class FanSpeed(val label: String) { AUTO("Auto"), QUIET("Quiet"), LOW("Low"), MEDIUM("Medium"), HIGH("High") }
enum class BoostMode(val label: String) { NONE("Normal"), ECO("Eco"), POWERFUL("Powerful") }

enum class ConnectionStatus(val label: String) {
    CONNECTED("Connected"), CONNECTING("Connecting…"), OFFLINE("Offline"),
    AUTH_REQUIRED("Sign-in needed"), NOT_CONFIGURED("Not set up"),
    ERROR("Service error"), DEMO("Demo mode")
}

/** Temperature range. 16-30 °C is typical for Panasonic splits; adjust if your remote shows otherwise. */
object AcLimits {
    /** 16-30 °C is what the official app sends (community docs). */
    const val MIN_TEMP = 16f; const val MAX_TEMP = 30f
    /** CS-NU18BKY5WX is cooling-only. Flip to true only for heat-pump models. */
    const val HEAT_SUPPORTED = false
}
fun availableModes() = AcMode.values().filter { it != AcMode.HEAT || AcLimits.HEAT_SUPPORTED }

/** MirAIe status/command field names (community-documented). */
object Field {
    const val PS = "ps"; const val ACTMP = "actmp"; const val RMTMP = "rmtmp"; const val ACMD = "acmd"; const val ACFS = "acfs"
    const val ACVS = "acvs"; const val ACHS = "achs"; const val ACDC = "acdc"; const val ACEM = "acem"; const val ACPM = "acpm"
    const val ACEC = "acec"; const val ACNG = "acng"; const val ACTM = "actm"
    /** Beep sound state. Status field verified (meghadeep-com/hass-panasonic-miraie); the command format is NOT verified, so it is read-only. */
    const val BZR = "bzr"
    /** Converti8 capacity 0 / 40..110 %. Field name from miraie-ac-mac (single source); value type unverified, so gated on being reported. */
    const val CNV = "cnv"
    val KNOWN = setOf(PS, ACTMP, RMTMP, ACMD, ACFS, ACVS, ACHS, ACDC, ACEM, ACPM, ACEC, ACNG, BZR, CNV)
}

data class AcDevice(val id: String, val name: String, val homeId: String, val topicBase: String)

data class AcState(
    val power: Boolean = false,
    val targetTemp: Float = 24f,
    val roomTemp: Float? = null,
    val mode: AcMode = AcMode.COOL,
    val fan: FanSpeed = FanSpeed.AUTO,
    val boost: BoostMode = BoostMode.NONE,
    /** Vertical / horizontal louvre: 0 = swing, 1..5 = fixed position. Null = AC never reported it. */
    val vSwing: Int? = null,
    val hSwing: Int? = null,
    val display: Boolean? = null,
    val clean: Boolean? = null,
    val nanoe: Boolean? = null,
    val buzzer: Boolean? = null,
    val converti: Int? = null,
    /** Field names this AC has actually reported. Optional controls are enabled only if reported. */
    val reported: Set<String> = emptySet(),
    /** Epoch millis of the last status we actually received. 0 = never. */
    val updatedAt: Long = 0L
) {
    fun supports(field: String) = field in reported
}

sealed interface AcCommand {
    data class Power(val on: Boolean) : AcCommand
    data class Temperature(val celsius: Float) : AcCommand
    data class Mode(val mode: AcMode) : AcCommand
    data class Fan(val speed: FanSpeed) : AcCommand
    data class Boost(val boost: BoostMode) : AcCommand
    /** 0 = swing, 1..5 = fixed. Vertical (up-down) louvre. */
    data class VSwing(val pos: Int) : AcCommand
    /** 0 = swing, 1..5 = fixed. Horizontal (left-right) louvre. Separate command from VSwing. */
    data class HSwing(val pos: Int) : AcCommand
    data class Display(val on: Boolean) : AcCommand
    data class Clean(val on: Boolean) : AcCommand
    data class Nanoe(val on: Boolean) : AcCommand
    /** One-shot AC timers, seconds from now. -1 = cancel that timer. */
    data class Converti(val percent: Int) : AcCommand
    data class CloudTimer(val offInSec: Int, val onInSec: Int) : AcCommand

    fun encode(): String = when (this) {
        is Power -> "power:${if (on) 1 else 0}"
        is Temperature -> "temp:$celsius"
        is Mode -> "mode:${mode.name}"
        is Fan -> "fan:${speed.name}"
        is Boost -> "boost:${boost.name}"
        is VSwing -> "vswing:$pos"
        is HSwing -> "hswing:$pos"
        is Display -> "display:${if (on) 1 else 0}"
        is Clean -> "clean:${if (on) 1 else 0}"
        is Nanoe -> "nanoe:${if (on) 1 else 0}"
        is CloudTimer -> "timer:$offInSec,$onInSec"
        is Converti -> "converti:$percent"
    }

    fun describe(): String = when (this) {
        is Power -> if (on) "Turn on" else "Turn off"
        is Temperature -> "Set ${celsius.toInt()}°C"
        is Mode -> "${mode.label} mode"
        is Fan -> "Fan ${speed.label}"
        is Boost -> if (boost == BoostMode.NONE) "Normal power" else boost.label
        is VSwing -> "Vertical " + if (pos == 0) "swing" else "position $pos"
        is HSwing -> "Horizontal " + if (pos == 0) "swing" else "position $pos"
        is Display -> "Display " + if (on) "on" else "off"
        is Clean -> "Clean " + if (on) "on" else "off"
        is Nanoe -> "nanoe " + if (on) "on" else "off"
        is CloudTimer -> "AC timer"
        is Converti -> "Converti8 $percent%"
    }

    /** Field that must have been reported by the AC for this command to be offered; null = always available. */
    fun requiredField(): String? = when (this) {
        is VSwing -> Field.ACVS; is HSwing -> Field.ACHS; is Display -> Field.ACDC
        is Clean -> Field.ACEC; is Nanoe -> Field.ACNG; is Converti -> Field.CNV; else -> null
    }

    companion object {
        fun decode(s: String): AcCommand? {
            val parts = s.split(":", limit = 2)
            if (parts.size < 2) return null
            val v = parts[1]
            return runCatching {
                when (parts[0]) {
                    "power" -> Power(v == "1")
                    "temp" -> Temperature(v.toFloat())
                    "mode" -> Mode(AcMode.valueOf(v))
                    "fan" -> Fan(FanSpeed.valueOf(v))
                    "boost" -> Boost(BoostMode.valueOf(v))
                    "vswing" -> VSwing(v.toInt().coerceIn(0, 5))
                    "hswing" -> HSwing(v.toInt().coerceIn(0, 5))
                    "display" -> Display(v == "1")
                    "clean" -> Clean(v == "1")
                    "nanoe" -> Nanoe(v == "1")
                    "converti" -> Converti(v.toInt())
                    "timer" -> v.split(",").let { CloudTimer(it[0].toInt(), it[1].toInt()) }
                    else -> null
                }
            }.getOrNull()
        }
        fun encodeAll(l: List<AcCommand>) = l.joinToString("|") { it.encode() }
        fun decodeAll(s: String) = s.split("|").filter { it.isNotBlank() }.mapNotNull { decode(it) }
    }
}

fun AcCommand.isReflectedIn(s: AcState): Boolean = when (this) {
    is AcCommand.Power -> s.power == on
    is AcCommand.Temperature -> abs(s.targetTemp - celsius) < 0.25f
    is AcCommand.Mode -> s.mode == mode
    is AcCommand.Fan -> s.fan == speed
    is AcCommand.Boost -> s.boost == boost
    is AcCommand.VSwing -> s.vSwing == pos
    is AcCommand.HSwing -> s.hSwing == pos
    is AcCommand.Display -> s.display == on
    is AcCommand.Clean -> s.clean == on
    is AcCommand.Nanoe -> s.nanoe == on
    is AcCommand.Converti -> s.converti == percent
    is AcCommand.CloudTimer -> true
}

/** False when the AC status gives no way to verify the command (timers: status field names unknown). */
fun AcCommand.isVerifiable(): Boolean = this !is AcCommand.CloudTimer

/** Honest result type: we never report "done" unless the AC (or cloud) said so. */
sealed interface CommandResult {
    val message: String
    val ok: Boolean get() = this !is Failed
    /** Status coming back from the AC cloud shows the change. Real success. */
    data class Confirmed(override val message: String = "Confirmed by the AC") : CommandResult
    /** Broker accepted the command but no status confirmed it yet. */
    data class Unconfirmed(override val message: String = "Sent, but not confirmed yet") : CommandResult
    /** Demo mode only. Nothing was sent to any real AC. */
    data class Simulated(override val message: String = "Demo only – no real AC was contacted") : CommandResult
    data class Failed(override val message: String) : CommandResult
}

data class Preset(
    val id: String, val name: String, val description: String,
    val commands: List<AcCommand>, val builtIn: Boolean = true,
    /** Built-in preset whose values the user has customised. */
    val overridden: Boolean = false
)

/** A profile/preset as editable settings. Commands are produced in a safe order: power, mode, power level, temp, fan, louvres, display. */
data class ProfileSpec(
    val temp: Float, val mode: AcMode, val fan: FanSpeed, val boost: BoostMode,
    val vSwing: Int? = null, val hSwing: Int? = null, val display: Boolean? = null
) {
    fun toCommands(): List<AcCommand> = buildList {
        add(AcCommand.Power(true)); add(AcCommand.Mode(mode)); add(AcCommand.Boost(boost))
        add(AcCommand.Temperature(temp)); add(AcCommand.Fan(fan))
        vSwing?.let { add(AcCommand.VSwing(it)) }; hSwing?.let { add(AcCommand.HSwing(it)) }; display?.let { add(AcCommand.Display(it)) }
    }
    companion object {
        fun fromCommands(l: List<AcCommand>) = ProfileSpec(
            l.filterIsInstance<AcCommand.Temperature>().firstOrNull()?.celsius ?: 24f,
            l.filterIsInstance<AcCommand.Mode>().firstOrNull()?.mode ?: AcMode.COOL,
            l.filterIsInstance<AcCommand.Fan>().firstOrNull()?.speed ?: FanSpeed.AUTO,
            l.filterIsInstance<AcCommand.Boost>().firstOrNull()?.boost ?: BoostMode.NONE,
            l.filterIsInstance<AcCommand.VSwing>().firstOrNull()?.pos,
            l.filterIsInstance<AcCommand.HSwing>().firstOrNull()?.pos,
            l.filterIsInstance<AcCommand.Display>().firstOrNull()?.on
        )
    }
}

object BuiltInPresets {
    private fun p(id: String, name: String, desc: String, t: Float, m: AcMode, f: FanSpeed, b: BoostMode) =
        Preset(id, name, desc, listOf(
            AcCommand.Power(true), AcCommand.Mode(m), AcCommand.Boost(b),
            AcCommand.Temperature(t), AcCommand.Fan(f)
        ))
    val all = listOf(
        p("default", "Default", "24°C, cool", 24f, AcMode.COOL, FanSpeed.AUTO, BoostMode.NONE),
        p("sleep", "Sleep", "26°C, quiet fan", 26f, AcMode.COOL, FanSpeed.QUIET, BoostMode.NONE),
        p("eco", "Eco", "26°C, economy", 26f, AcMode.COOL, FanSpeed.AUTO, BoostMode.ECO),
        p("turbo", "Turbo", "16°C, powerful", 16f, AcMode.COOL, FanSpeed.HIGH, BoostMode.POWERFUL),
        p("comfort", "Comfort", "24°C, auto fan", 24f, AcMode.COOL, FanSpeed.AUTO, BoostMode.NONE),
        p("dry", "Dry", "25°C, dehumidify", 25f, AcMode.DRY, FanSpeed.AUTO, BoostMode.NONE),
        p("away", "Away", "28°C, low + eco", 28f, AcMode.COOL, FanSpeed.LOW, BoostMode.ECO)
    )
}

object Days {
    const val ALL = 127; const val WEEKDAYS = 31; const val WEEKENDS = 96
    private val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    fun label(mask: Int): String = when (mask) {
        ALL -> "Every day"; WEEKDAYS -> "Weekdays"; WEEKENDS -> "Weekends"; 0 -> "Never"
        else -> names.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(" ")
    }
    fun names() = names
}
