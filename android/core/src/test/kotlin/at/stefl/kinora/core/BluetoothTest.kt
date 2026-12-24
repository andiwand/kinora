package at.stefl.kinora.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothTest {
    private fun bytes(hex: String) = hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()

    /** Adds the checksum both families end with. */
    private fun frame(hex: String) = bytes(hex).let { it + it.sum().toByte() }

    private val profile = Profile(Sex.FEMALE, 1986, 170.0, 60.0)

    @Test
    fun heartRateWithIntervals() {
        val beat = parseHeartRate(bytes("16 48 00 04 00 02"))!!
        assertEquals(72, beat.heartRate)
        assertTrue(beat.contact)
        assertEquals(listOf(1000.0, 500.0), beat.intervalsMs)
        assertFalse(parseHeartRate(bytes("04 48"))!!.contact)
        assertEquals(300, parseHeartRate(bytes("01 2c 01"))!!.heartRate)
        assertNull(parseHeartRate(bytes("00")))
    }

    private fun weight(message: Renpho.Message?) = (message as Renpho.Message.Weight).reading

    @Test
    fun qnBasic() {
        // 72.40 kg is 0x1C48.
        assertEquals(
            ScaleReading(72.4, false),
            weight(Renpho.parseQn(frame("10 0b ff 1c 48 00 00 00 00 00"), profile, 0, 2026)),
        )
        assertEquals(
            ScaleReading(72.4, true),
            weight(Renpho.parseQn(frame("10 0b ff 1c 48 01 01 f4 01 f5"), profile, 0, 2026)),
        )
    }

    @Test
    fun qnWithBodyFat() {
        val reading =
            weight(
                Renpho.parseQn(frame("10 0e ff fe 02 1c 48 01 f4 01 f5 00 dd"), profile, 0, 2026)
            )
        assertEquals(ScaleReading(72.4, true, 22.1), reading)
        assertFalse(
            weight(
                    Renpho.parseQn(
                        frame("10 0e ff fe 01 1c 48 00 00 00 00 00 00"),
                        profile,
                        0,
                        2026,
                    )
                )
                .final
        )
    }

    @Test
    fun qnAnswers() {
        val unit = Renpho.parseQn(frame("12 05 ff 01"), profile, 0, 2026) as Renpho.Message.Reply
        assertArrayEquals(frame("13 09 ff 01 10 00 00 00"), unit.bytes)
        val time =
            Renpho.parseQn(frame("14 05 ff 01"), profile, 946_656_258_000, 2026)
                as Renpho.Message.Reply
        assertArrayEquals(frame("20 08 ff 02 01 00 00"), time.bytes)
        val who = Renpho.parseQn(frame("21 05 ff 01"), profile, 0, 2026) as Renpho.Message.Reply
        assertArrayEquals(frame("a0 0d 02 fe ff ee 01 28 06 a4 04 02"), who.bytes)
        // The basic kind starts by itself.
        assertNull(Renpho.parseQn(frame("21 04 ff"), profile, 0, 2026))
    }

    @Test
    fun brokenFramesAreIgnored() {
        assertNull(Renpho.parseQn(bytes("10 0b ff 1c 48 01 01 f4 01 f5 00"), profile, 0, 2026))
        assertNull(Renpho.parseLefu(bytes("55 aa 14 00 07 01")))
        assertNull(Renpho.parseBroadcast(0xFFFF, bytes("aa bb 00")))
    }

    @Test
    fun lefu() {
        assertEquals(
            ScaleReading(72.4, true),
            Renpho.parseLefu(frame("55 aa 14 00 07 01 00 00 1c 48 01 f4")),
        )
        assertEquals(
            ScaleReading(72.4, false),
            Renpho.parseLefu(frame("55 aa 14 00 07 00 00 00 1c 48 00 00")),
        )
        assertEquals(
            ScaleReading(72.4, true, 22.1),
            Renpho.parseLefu(frame("55 aa 18 00 0d 01 01 09 00 00 1c 48 01 f4 00 fa 00 dd")),
        )
    }

    @Test
    fun broadcast() {
        val data = bytes("aa bb 01 02 03 04 05 06 00 00 00 00 00 00 00 03 00 48 1c")
        assertEquals(ScaleReading(72.4, true), Renpho.parseBroadcast(0xFFFF, data))
        assertNull(Renpho.parseBroadcast(0x1234, data))
        assertTrue(Renpho.isScale(null, 0xFFFF, data, bytes("01 02 03 04 05 06")))
        assertTrue(Renpho.isScale("QN-Scale", null, null, null))
        assertFalse(Renpho.isScale("Headphones", 0x1234, data, bytes("01 02 03 04 05 06")))
    }
}
