package at.stefl.kinora.core

/** A value of the standard Bluetooth heart rate characteristic (0x2A37). */
data class HeartBeat(val heartRate: Int, val contact: Boolean, val intervalsMs: List<Double>)

/** Every strap speaks this, the Polar Verity Sense too. Null when the message is broken. */
fun parseHeartRate(value: ByteArray): HeartBeat? {
    if (value.size < 2) return null
    val flags = value[0].toInt()
    var at = 1
    val rate =
        if (flags and 1 != 0) {
            if (value.size < 3) return null
            at = 3
            value.u16le(1)
        } else {
            at = 2
            value.u8(1)
        }
    if (flags and 8 != 0) at += 2
    val intervals = mutableListOf<Double>()
    if (flags and 16 != 0) {
        while (at + 1 < value.size) {
            intervals += value.u16le(at) * 1000.0 / 1024
            at += 2
        }
    }
    // Contact is only told by sensors that can feel it.
    val contact = flags and 4 == 0 || flags and 2 != 0
    return HeartBeat(rate, contact, intervals)
}

data class ScaleReading(val weightKg: Double, val final: Boolean, val bodyFat: Double? = null)

/**
 * RENPHO scales, read without their app or cloud. The three protocols and how they were found out
 * are in spec/scale.md. All masses are kilograms.
 */
object Renpho {
    /** The 16-bit IDs of the characteristics: notify on the first, write to the second. */
    const val QN_NOTIFY = 0xFFF1
    const val QN_WRITE = 0xFFF2
    const val QN2_NOTIFY = 0xFFE1
    const val QN2_INDICATE = 0xFFE2
    const val QN2_WRITE = 0xFFE3
    const val QN2_WRITE_TIME = 0xFFE4
    const val LEFU_NOTIFY = 0x2A10

    /** Company IDs in the advertisement. */
    const val COMPANY_QN = 0xFFFF
    const val COMPANY_LEFU = 0x1A10

    private const val SCALE_EPOCH = 946_656_000L

    sealed interface Message {
        data class Weight(val reading: ScaleReading) : Message

        /** The scale waits for an answer before it goes on. */
        data class Reply(val bytes: ByteArray, val time: Boolean = false) : Message
    }

    /** What a scale that only broadcasts says, or null when it is something else. */
    fun parseBroadcast(company: Int, data: ByteArray): ScaleReading? {
        if (company != COMPANY_QN || data.size < 19) return null
        if (data.u8(0) != 0xAA || data.u8(1) != 0xBB) return null
        val weight = data.u16le(17) / 100.0
        return if (weight <= 0) null else ScaleReading(weight, data.u8(15) and 1 == 1)
    }

    /** Does the advertisement come from one of these scales? */
    fun isScale(name: String?, company: Int?, data: ByteArray?, address: ByteArray?): Boolean {
        if (
            name != null &&
                listOf("QN-Scale", "Renpho", "ES-CS20", "ES-26", "ES-30", "ES-32", "R-A0", "R-MSB")
                    .any { name.startsWith(it, true) }
        )
            return true
        if (data == null || address == null) return false
        return when (company) {
            COMPANY_QN ->
                (data.size >= 11 &&
                    data.copyOfRange(5, 11).contentEquals(address.reversedArray())) ||
                    (data.size >= 19 && data.u8(0) == 0xAA && data.u8(1) == 0xBB)
            COMPANY_LEFU -> data.size >= 10 && data.copyOfRange(4, 10).contentEquals(address)
            else -> false
        }
    }

    /** One message of the QN family. [profile] lets the scale work out body fat itself. */
    fun parseQn(frame: ByteArray, profile: Profile, now: Long, year: Int): Message? {
        if (frame.size < 4 || !sumFits(frame)) return null
        val vendor = frame.u8(2)
        return when (frame.u8(0)) {
            0x10 ->
                when {
                    frame.u8(1) == 0x0B && frame.size >= 11 ->
                        Message.Weight(ScaleReading(frame.u16be(3) / 100.0, frame.u8(5) == 1))
                    frame.u8(1) in 0x0E..0x0F && frame.size >= 14 -> {
                        val status = frame.u8(4)
                        val fat = if (status == 2) frame.u16be(11) / 10.0 else 0.0
                        // 1 is steady but still measuring; 2 is the end.
                        Message.Weight(
                            ScaleReading(frame.u16be(5) / 100.0, status == 2, fat.takeIf { it > 0 })
                        )
                    }
                    else -> null
                }
            // It asks for the unit of its display: kilograms.
            0x12 -> Message.Reply(sum(0x13, 0x09, vendor, 0x01, 0x10, 0, 0, 0))
            0x14 -> {
                val t = (now / 1000 - SCALE_EPOCH).toInt()
                Message.Reply(
                    sum(
                        0x20,
                        0x08,
                        vendor,
                        t and 255,
                        t shr 8 and 255,
                        t shr 16 and 255,
                        t shr 24 and 255,
                    ),
                    time = true,
                )
            }
            // It asks who stands on it. We answer as a guest, so nothing is stored on the scale.
            0x21 ->
                if (frame.u8(1) >= 5 && vendor == 0xFF) Message.Reply(guest(profile, year))
                else null
            else -> null
        }
    }

    private fun guest(profile: Profile, year: Int): ByteArray {
        val height = profile.heightCm
        val age = profile.age(year)
        val complete = height != null && age != null && profile.sex != null
        val mm = if (complete) (height * 10).toInt() else 0
        return sum(
            0xA0,
            0x0D,
            0x02,
            0xFE,
            0xFF,
            0xEE,
            if (profile.sex == Sex.FEMALE) 1 else 0,
            if (complete) age else 0,
            mm shr 8 and 255,
            mm and 255,
            // The body fat method, or none.
            if (complete) 0x04 else 0x00,
            0x02,
        )
    }

    /** One message of the 55 AA family. */
    fun parseLefu(frame: ByteArray): ScaleReading? {
        if (frame.size < 6 || frame.u8(0) != 0x55 || frame.u8(1) != 0xAA || !sumFits(frame))
            return null
        val length = frame.u16be(3)
        if (frame.size != 6 + length) return null
        return when (frame.u8(2)) {
            0x14 ->
                if (length < 7) null
                else ScaleReading(frame.u32be(6) / 100.0, frame.u8(5) and 0x0F == 1)
            0x18 ->
                if (length < 13) null
                else
                    ScaleReading(
                        frame.u32be(8) / 100.0,
                        true,
                        (frame.u16be(16) / 10.0).takeIf { it > 0 },
                    )
            else -> null
        }
    }

    private fun sum(vararg bytes: Int): ByteArray {
        val out = ByteArray(bytes.size + 1) { i -> if (i < bytes.size) bytes[i].toByte() else 0 }
        out[bytes.size] = bytes.sum().toByte()
        return out
    }

    private fun sumFits(frame: ByteArray) =
        frame.dropLast(1).sumOf { it.toInt() and 255 } and 255 == frame.last().toInt() and 255
}

private fun ByteArray.u8(i: Int) = this[i].toInt() and 255

private fun ByteArray.u16le(i: Int) = u8(i) or (u8(i + 1) shl 8)

private fun ByteArray.u16be(i: Int) = (u8(i) shl 8) or u8(i + 1)

private fun ByteArray.u32be(i: Int) = (u16be(i).toLong() shl 16) or u16be(i + 2).toLong()
