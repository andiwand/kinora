package at.stefl.kinora.core

/**
 * The gear an electronic shifting is in. The rear counts from the largest cog, which is the easiest
 * gear. The front is null with a single chainring.
 */
data class Gears(val rear: Int, val rearCount: Int, val front: Int?, val frontCount: Int?)

/** How full a coin cell is. The bike tells no percent. */
enum class CellCharge {
    LOW,
    MEDIUM,
    HIGH,
}

/** A wireless shifter with its own coin cell. What the bike doesn't tell is null. */
data class WirelessShifter(val side: Side?, val charge: CellCharge?) {
    enum class Side {
        LEFT,
        RIGHT,
    }
}

/**
 * Shimano Di2 with wireless shifters, read without their app or an account. How it was found out,
 * and what is still a guess, is in spec/shifting.md. Kinora only listens and never changes a
 * setting.
 */
object Di2 {
    /** The first part of the services and characteristics, see [uuid]. */
    const val SERVICE = 0x18EF
    const val SERVICE_SETTINGS = 0x18FF
    const val GEARS = 0x2AC1

    /** The rest spells "SHIMANO_BLE". */
    fun uuid(id: Int): String = id.toString(16).padStart(8, '0') + "-5348-494d-414e-4f5f424c4500"

    /** Null when the message says something else: there are shorter ones, too. */
    fun parse(value: ByteArray): Gears? {
        if (value.size != 17) return null
        fun at(i: Int) = value[i].toInt() and 255
        val rear = at(5)
        val rearCount = at(6)
        if (rearCount !in 1..14 || rear !in 1..rearCount) return null
        val front = at(3)
        val frontCount = at(4)
        val known = frontCount in 1..3 && front in 1..frontCount
        return Gears(rear, rearCount, front.takeIf { known }, frontCount.takeIf { known })
    }

    /** The shifters and their coin cells, the left one first. Null when the message is another. */
    fun parseShifters(value: ByteArray): List<WirelessShifter>? {
        if (value.size != 6 || value[0].toInt() != 6) return null
        val charges = value[5].toInt() and 255
        return (0..3)
            .mapNotNull { slot ->
                val what = value[1 + slot].toInt() and 255
                // The upper half is the kind of switch, and 0 is an empty slot.
                if (what shr 4 == 0) return@mapNotNull null
                val side =
                    when (what and 3) {
                        1 -> WirelessShifter.Side.LEFT
                        2 -> WirelessShifter.Side.RIGHT
                        else -> null
                    }
                val charge = CellCharge.entries.getOrNull((charges shr (2 * slot) and 3) - 1)
                WirelessShifter(side, charge)
            }
            .sortedWith(compareBy(nullsLast()) { it.side })
    }
}

/** What the shifting did in a workout. Pauses, and times without a connection, don't count. */
data class Shifting(
    /** Milliseconds in each cog, counted from the largest one. */
    val rearMs: Map<Int, Long>,
    /** The same for the chainrings. Empty when nothing is known of them. */
    val frontMs: Map<Int, Long>,
    val rearShifts: Int,
    val frontShifts: Int,
    /** Percent, the last that was heard. */
    val battery: Int?,
)

/** Null when no shifting was connected. */
fun shiftingOf(recording: Recording): Shifting? {
    val pauses = recording.pauses()
    val end = recording.durationMs
    fun sorted(stream: Stream) = recording.streams[stream].orEmpty().sortedBy { it.timeMs }

    fun times(samples: List<Sample>): Map<Int, Long> {
        val sum = sortedMapOf<Int, Long>()
        samples.forEachIndexed { i, s ->
            val gear = s.value.toInt()
            val to = minOf(samples.getOrNull(i + 1)?.timeMs ?: end, end)
            val paused = pauses.sumOf {
                (minOf(it.last, to) - maxOf(it.first, s.timeMs)).coerceAtLeast(0)
            }
            val time = to - s.timeMs - paused
            if (gear > 0 && time > 0) sum[gear] = (sum[gear] ?: 0) + time
        }
        return sum
    }

    // What happened while it wasn't connected is unknown, and isn't counted as a shift.
    fun shifts(samples: List<Sample>) =
        samples.zipWithNext().count { (a, b) ->
            a.value > 0 && b.value > 0 && a.value != b.value
        }

    val rear = sorted(Stream.REAR_GEAR)
    val front = sorted(Stream.FRONT_GEAR)
    val rearMs = times(rear)
    val battery = sorted(Stream.SHIFTER_BATTERY).lastOrNull()?.value?.toInt()
    if (rearMs.isEmpty() && battery == null) return null
    return Shifting(rearMs, times(front), shifts(rear), shifts(front), battery)
}
