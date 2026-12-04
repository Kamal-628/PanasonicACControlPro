package com.panasonicac.controlpro.data.miraie

import com.panasonicac.controlpro.domain.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import kotlin.random.Random

/**
 * Community-reverse-engineered MirAIe protocol (NOT an official Panasonic API).
 *
 * Sources used (all third-party, public):
 *  - kholia/Panasonic-Smart-AC-Research (REST URLs, MQTT control topic + payload examples, from decompiled MirAIe app)
 *  - milothomas/ha-miraie-ac and py-miraie-ac (client id, status URL, field names ps/acmd/actmp/rmtmp/acfs/acem/acpm)
 *  - thepradipvc/ha-panasonic-miraie (MQTT broker host/port; says newer versions use OAuth2 login)
 *
 * What is NOT verified here: exact enum strings for acfs, the status/connectionStatus topic suffixes,
 * MQTT username/password convention, and whether password login still works in 2026.
 * Use Settings > Diagnostics to see what the cloud actually answers.
 */
object MirAIeProtocol {
    const val AUTH_BASE = "https://auth.miraie.in/simplifi/v1"
    const val APP_BASE = "https://app.miraie.in/simplifi/v1"
    const val CLIENT_ID = "PBcMcfG19njNCL8AOgvRzIC8AjQa"
    const val MQTT_HOST = "mqtt.miraie.in"
    const val MQTT_PORT = 8883

    fun scope(rnd: Random = Random.Default) = "an" + (100_000_000 + rnd.nextInt(900_000_000))

    /** Phone numbers need the country code (+91…); anything with '@' is sent as e-mail. */
    fun loginBody(identifier: String, password: String, scope: String): JSONObject {
        val o = JSONObject().put("clientId", CLIENT_ID).put("password", password).put("scope", scope)
        if (identifier.contains("@")) o.put("email", identifier) else o.put("mobile", identifier)
        return o
    }

    fun controlTopic(d: AcDevice) = d.topicBase + "/control"
    fun statusTopic(d: AcDevice) = d.topicBase + "/status"
    fun connectionTopic(d: AcDevice) = d.topicBase + "/connectionStatus"

    private fun msg(field: String?): JSONObject {
        val o = JSONObject()
        field?.let { f -> MirAIeSpec.KI[f]?.let { o.put("ki", it) } }
        return o.put("cnt", "an").put("sid", "0")
    }
    private fun onOff(b: Boolean) = if (b) "on" else "off"

    /**
     * One MQTT control message per verified field. Sources: kholia (ps/acmd/actmp), py-miraie-ac (acem/acpm),
     * miraie-ac-mac (acvs/achs/acdc/acec/acng/actm and the ki values). Louvre values: 0 = swing, 1..5 = position.
     */
    fun payloads(cmd: AcCommand): List<JSONObject> = when (cmd) {
        is AcCommand.Power -> listOf(msg(Field.PS).put(Field.PS, onOff(cmd.on)))
        is AcCommand.Temperature -> listOf(msg(Field.ACTMP).put(Field.ACTMP, String.format(Locale.US, "%.1f", cmd.celsius.coerceIn(AcLimits.MIN_TEMP, AcLimits.MAX_TEMP))))
        is AcCommand.Mode -> listOf(msg(Field.ACMD).put(Field.ACMD, cmd.mode.name.lowercase()))
        is AcCommand.Fan -> listOf(msg(Field.ACFS).put(Field.ACFS, cmd.speed.name.lowercase()))
        is AcCommand.VSwing -> listOf(msg(Field.ACVS).put(Field.ACVS, cmd.pos.coerceIn(0, 5)))
        is AcCommand.HSwing -> listOf(msg(Field.ACHS).put(Field.ACHS, cmd.pos.coerceIn(0, 5)))
        is AcCommand.Display -> listOf(msg(Field.ACDC).put(Field.ACDC, onOff(cmd.on)))
        is AcCommand.Clean -> listOf(msg(Field.ACEC).put(Field.ACEC, onOff(cmd.on)))
        is AcCommand.Converti -> listOf(msg(Field.CNV).put(Field.CNV, cmd.percent.coerceIn(0, 110)))
        is AcCommand.Nanoe -> listOf(msg(Field.ACNG).put(Field.ACNG, onOff(cmd.on)))
        // Eco and Powerful are mutually exclusive: switch the other one off first, then set the wanted one.
        is AcCommand.Boost -> when (cmd.boost) {
            BoostMode.ECO -> listOf(msg(Field.ACPM).put(Field.ACPM, "off"), msg(Field.ACEM).put(Field.ACEM, "on"))
            BoostMode.POWERFUL -> listOf(msg(Field.ACEM).put(Field.ACEM, "off"), msg(Field.ACPM).put(Field.ACPM, "on"))
            BoostMode.NONE -> listOf(msg(Field.ACEM).put(Field.ACEM, "off"), msg(Field.ACPM).put(Field.ACPM, "off"))
        }
        // Timers carry no "ki": [switch-off, switch-on] seconds from now, -1 cancels.
        is AcCommand.CloudTimer -> listOf(msg(null).put(Field.ACTM, JSONArray().put(cmd.offInSec).put(cmd.onInSec)))
    }

    /** Merge a status JSON (from MQTT or REST) into [prev]. Unknown/implausible fields are ignored. */
    fun applyStatus(prev: AcState, j: JSONObject, nowMs: Long): AcState {
        var s = prev
        val seen = j.keys().asSequence().filter { it in Field.KNOWN }.toSet()
        if (seen.isNotEmpty()) s = s.copy(reported = s.reported + seen)
        if (j.has(Field.PS)) j.optString(Field.PS).let { s = s.copy(power = it.equals("on", true) || it == "1") }
        j.optString(Field.ACTMP).toFloatOrNull()?.takeIf { it in 5f..40f }?.let { s = s.copy(targetTemp = it) }
        if (j.has(Field.RMTMP)) s = s.copy(roomTemp = MirAIeSpec.parseRoomTemp(j.optString(Field.RMTMP)))
        AcMode.values().firstOrNull { it.name.equals(j.optString(Field.ACMD), true) }?.let { s = s.copy(mode = it) }
        FanSpeed.values().firstOrNull { it.name.equals(j.optString(Field.ACFS), true) }?.let { s = s.copy(fan = it) }
        if (j.has(Field.ACVS)) j.optString(Field.ACVS).toIntOrNull()?.takeIf { it in 0..5 }?.let { s = s.copy(vSwing = it) }
        if (j.has(Field.ACHS)) j.optString(Field.ACHS).toIntOrNull()?.takeIf { it in 0..5 }?.let { s = s.copy(hSwing = it) }
        if (j.has(Field.ACDC)) s = s.copy(display = j.optString(Field.ACDC).equals("on", true))
        if (j.has(Field.ACEC)) s = s.copy(clean = j.optString(Field.ACEC).equals("on", true))
        if (j.has(Field.CNV)) j.optString(Field.CNV).toIntOrNull()?.takeIf { it in 0..110 }?.let { s = s.copy(converti = it) }
        if (j.has(Field.BZR)) s = s.copy(buzzer = j.optString(Field.BZR).equals("on", true))
        if (j.has(Field.ACNG)) s = s.copy(nanoe = j.optString(Field.ACNG).equals("on", true))
        if (j.has(Field.ACEM) || j.has(Field.ACPM)) {
            s = s.copy(boost = when {
                j.optString(Field.ACPM).equals("on", true) -> BoostMode.POWERFUL
                j.optString(Field.ACEM).equals("on", true) -> BoostMode.ECO
                else -> BoostMode.NONE
            })
        }
        return s.copy(updatedAt = nowMs)
    }

    /** Tolerant walk of the "homes" JSON: every object with a deviceId is a device. */
    fun parseDevices(body: String, userId: String): List<AcDevice> {
        val out = LinkedHashMap<String, AcDevice>()
        fun walk(n: Any?, homeId: String?) {
            when (n) {
                is JSONObject -> {
                    val h = n.optString("homeId").ifBlank { null } ?: homeId
                    val id = n.optString("deviceId")
                    if (id.isNotBlank() && h != null && id !in out) {
                        val name = listOf("deviceName", "friendlyName", "name").map { n.optString(it) }
                            .firstOrNull { it.isNotBlank() } ?: "AC $id"
                        val topic = when (val t = n.opt("topic")) {
                            is JSONArray -> t.optString(0)
                            is String -> t
                            else -> ""
                        }.ifBlank { "$userId/$h/$id" }
                        out[id] = AcDevice(id, name, h, topic)
                    }
                    n.keys().forEach { walk(n.opt(it), h) }
                }
                is JSONArray -> for (i in 0 until n.length()) walk(n.opt(i), homeId)
            }
        }
        walk(JSONTokener(body).nextValue(), null)
        return out.values.toList()
    }
}
