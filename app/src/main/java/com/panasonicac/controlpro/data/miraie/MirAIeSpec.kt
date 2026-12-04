package com.panasonicac.controlpro.data.miraie

import com.panasonicac.controlpro.domain.Field
import kotlin.math.roundToInt

/** Pure (no Android / JSON) pieces of the community-documented MirAIe protocol, so they are unit-testable. */
object MirAIeSpec {
    /**
     * "ki" value the official app sends per field (source: ashrutarora/miraie-ac-mac README, "what the official
     * iPhone app sends"). Single-source: treat as community knowledge, not Panasonic documentation.
     */
    val KI = mapOf(
        Field.ACMD to 0, Field.PS to 1, Field.ACTMP to 2, Field.ACPM to 3, Field.ACFS to 4, Field.ACVS to 5,
        Field.ACHS to 6, Field.ACDC to 8, Field.ACEM to 10, Field.ACEC to 1, Field.ACNG to 60, Field.CNV to 191
    )

    /**
     * Room temperature arrives either plain ("23.12") or, on newer firmware, packed as "<fraction byte>.<whole degrees>"
     * ("62.22" = 22 + 62/256 = 22.24 °C). A leading number above 50 cannot be a plain room temperature, so we treat it as
     * packed. Packed values whose fraction byte is <= 50 look like plain temperatures and cannot be told apart
     * without the firmware version; they will read a few degrees too high. Documented limitation.
     */
    fun parseRoomTemp(raw: String): Float? {
        val t = raw.trim()
        val parts = t.split(".")
        val lead = parts[0].toIntOrNull() ?: return null
        val v: Float = if (parts.size == 2 && lead > 50) {
            val whole = parts[1].toIntOrNull() ?: return null
            whole + lead / 256f
        } else t.toFloatOrNull() ?: return null
        val r = (v * 100).roundToInt() / 100f
        return if (r in 0f..60f) r else null
    }
}
