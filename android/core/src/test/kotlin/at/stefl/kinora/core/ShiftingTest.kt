package at.stefl.kinora.core

import java.io.StringReader
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShiftingTest {
    private fun bytes(hex: String) = hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    private val info = RecordingInfo("r", Source.PHONE, Sport.RIDE, 1_000_000, "Z")

    private fun samples(vararg values: Pair<Long, Int>) = values.map { (time, value) ->
        Sample(time, value.toDouble(), Source.PHONE)
    }

    @Test
    fun oneChainring() {
        val message = bytes("00 00 03 FF FF 05 0C 80 80 80 FC EE 12 FF FF 16 00")
        assertEquals(Gears(5, 12, null, null), Di2.parse(message))
    }

    @Test
    fun twoChainrings() {
        val message = bytes("00 00 03 02 02 0B 0C 80 80 80 FC EE 12 FF FF 16 00")
        assertEquals(Gears(11, 12, 2, 2), Di2.parse(message))
    }

    @Test
    fun nonsenseIsNoGear() {
        assertNull(Di2.parse(byteArrayOf()))
        assertNull(Di2.parse(bytes("00 01 02")))
        assertNull(Di2.parse(bytes("00 00 03 FF FF FF FF 80 80 80 FC EE 12 FF FF 16 00")))
        assertNull(Di2.parse(bytes("00 00 03 FF FF 0D 0C 80 80 80 FC EE 12 FF FF 16 00")))
        // An impossible chainring doesn't spoil the cog.
        val odd = Di2.parse(bytes("00 00 03 07 02 05 0C 80 80 80 FC EE 12 FF FF 16 00"))
        assertEquals(Gears(5, 12, null, null), odd)
    }

    @Test
    fun shiftersTellTheirCharge() {
        val left = WirelessShifter(WirelessShifter.Side.LEFT, CellCharge.HIGH)
        val right = WirelessShifter(WirelessShifter.Side.RIGHT, CellCharge.HIGH)
        // The slots come in either order.
        assertEquals(listOf(left, right), Di2.parseShifters(bytes("06 12 11 00 00 0F")))
        assertEquals(listOf(left, right), Di2.parseShifters(bytes("06 11 12 00 00 0F")))
        // The right one is in the first slot and low, the left one in the second and medium.
        assertEquals(
            listOf(left.copy(charge = CellCharge.MEDIUM), right.copy(charge = CellCharge.LOW)),
            Di2.parseShifters(bytes("06 12 11 00 00 09")),
        )
    }

    @Test
    fun anUnknownChargeStaysUnknown() {
        assertEquals(
            listOf(WirelessShifter(WirelessShifter.Side.LEFT, null), WirelessShifter(null, null)),
            Di2.parseShifters(bytes("06 11 50 00 00 00")),
        )
        assertEquals(emptyList<WirelessShifter>(), Di2.parseShifters(bytes("06 00 00 00 00 FF")))
        assertNull(Di2.parseShifters(bytes("04 FF FF")))
        assertNull(Di2.parseShifters(bytes("05 12 11 00 00 0F")))
        assertNull(Di2.parse(bytes("06 12 11 00 00 0F")))
    }

    @Test
    fun theIdSpellsItsMaker() =
        assertEquals("000018ef-5348-494d-414e-4f5f424c4500", Di2.uuid(Di2.SERVICE))

    @Test
    fun pausesAndLostConnectionsDoNotCount() {
        val ride =
            Recording(
                info,
                streams =
                    mapOf(
                        // Unknown from 40 to 60 s, and in the same gear as before after it.
                        Stream.REAR_GEAR to
                            samples(10_000L to 5, 20_000L to 6, 40_000L to 0, 60_000L to 6),
                        Stream.FRONT_GEAR to samples(10_000L to 2),
                        Stream.SHIFTER_BATTERY to samples(10_000L to 90, 50_000L to 80),
                    ),
                marks =
                    listOf(
                        Mark(25_000, MarkType.PAUSE),
                        Mark(30_000, MarkType.RESUME),
                        Mark(100_000, MarkType.END),
                    ),
            )
        val shifting = shiftingOf(ride)!!
        assertEquals(mapOf(5 to 10_000L, 6 to 55_000L), shifting.rearMs)
        assertEquals(mapOf(2 to 85_000L), shifting.frontMs)
        assertEquals(1, shifting.rearShifts)
        assertEquals(0, shifting.frontShifts)
        assertEquals(80, shifting.battery)
    }

    @Test fun withoutAShiftingThereIsNothing() = assertNull(shiftingOf(Recording(info)))

    @Test
    fun theFileKeepsTheGears() {
        val text = StringWriter()
        RecordingWriter(text, info).use {
            it.sample(Stream.REAR_GEAR, Sample(1000, 7.0, Source.PHONE))
            it.sample(Stream.FRONT_GEAR, Sample(1000, 2.0, Source.PHONE))
            it.sample(Stream.SHIFTER_BATTERY, Sample(1000, 80.0, Source.PHONE))
        }
        val read = readRecording(StringReader(text.toString()))!!
        assertEquals(7.0, read.streams.getValue(Stream.REAR_GEAR).single().value, 0.0)
        assertEquals(2.0, read.streams.getValue(Stream.FRONT_GEAR).single().value, 0.0)
        assertEquals(80.0, read.streams.getValue(Stream.SHIFTER_BATTERY).single().value, 0.0)
    }

    @Test
    fun twoDevicesCountAShiftOnce() {
        fun from(id: String, source: Source) =
            Recording(
                info.copy(id = id, source = source),
                streams =
                    mapOf(
                        Stream.REAR_GEAR to
                            samples(0L to 5, 10_000L to 6).map { it.copy(source = source) }
                    ),
                marks = listOf(Mark(20_000, MarkType.END)),
            )
        val both = merge(listOf(from("a", Source.PHONE), from("b", Source.WATCH)))
        assertEquals(1, shiftingOf(both)!!.rearShifts)
        assertEquals(mapOf(5 to 10_000L, 6 to 10_000L), shiftingOf(both)!!.rearMs)
    }
}
