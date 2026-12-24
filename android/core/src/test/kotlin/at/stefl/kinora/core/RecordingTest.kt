package at.stefl.kinora.core

import java.io.StringReader
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingTest {
    private val info = RecordingInfo("a1", Source.WATCH, Sport.RUN, 1_000_000, "Europe/Berlin")

    private fun written(): String {
        val out = StringWriter()
        RecordingWriter(out, info).use {
            it.point(TrackPoint(1000, 48.1, 16.2, 200.5, 4.0))
            it.point(TrackPoint(2000, 48.2, 16.3))
            it.sample(Stream.HEART_RATE, Sample(1500, 120.0, Source.STRAP))
            it.mark(Mark(3000, MarkType.PAUSE))
            it.mark(Mark(5000, MarkType.RESUME))
            it.mark(Mark(9000, MarkType.END))
        }
        return out.toString()
    }

    @Test
    fun readsWhatItWrote() {
        val read = readRecording(StringReader(written()))!!
        assertEquals(info, read.info)
        assertEquals(TrackPoint(1000, 48.1, 16.2, 200.5, 4.0), read.track[0])
        assertEquals(TrackPoint(2000, 48.2, 16.3), read.track[1])
        assertEquals(listOf(Sample(1500, 120.0, Source.STRAP)), read.streams[Stream.HEART_RATE])
        assertEquals(listOf(3000L..5000L), read.pauses())
        assertEquals(9000, read.durationMs)
    }

    @Test
    fun aFileCutOffAnywhereStillOpens() {
        val text = written()
        val head = text.indexOf('\n') + 1
        for (end in head..text.length) {
            val read = readRecording(StringReader(text.substring(0, end)))!!
            assertTrue(read.track.all { it.latitude > 48 && it.longitude in 16.0..17.0 })
            assertTrue(read.durationMs <= 9000)
        }
    }

    @Test
    fun otherFilesAreRefused() {
        assertNull(readRecording(StringReader("")))
        assertNull(readRecording(StringReader("hello\nworld\n")))
        assertNull(readRecording(StringReader(written().replaceFirst(" 1 ", " 2 "))))
    }

    @Test
    fun unknownLinesAreSkipped() {
        val read = readRecording(StringReader(written() + "x 1 2 3\nh nonsense\n\n"))!!
        assertEquals(2, read.track.size)
    }

    @Test
    fun oneWorkoutOnTwoDevices() {
        val phone = RecordingInfo("b", Source.PHONE, Sport.RUN, 1_060_000, "Z")
        assertTrue(sameWorkout(info, 1_800_000, phone, 1_700_000))
        assertFalse(sameWorkout(info, 1_800_000, phone.copy(sport = Sport.RIDE), 1_700_000))
        assertFalse(sameWorkout(info, 1_800_000, phone.copy(source = Source.WATCH), 1_700_000))
        assertFalse(sameWorkout(info, 1_800_000, phone.copy(startedAt = 2_700_000), 1_700_000))
        assertTrue(sameWorkout(info, 1_800_000, phone.copy(sport = Sport.OTHER), 1_700_000))
    }

    @Test
    fun mergingShiftsTheClockAndCountsStepsOnce() {
        val steps = { source: Source, n: Double ->
            mapOf(Stream.STEPS to listOf(Sample(60_000, n, source)))
        }
        val watch =
            Recording(
                info,
                streams = steps(Source.WATCH, 160.0),
                marks = listOf(Mark(60_000, MarkType.END)),
            )
        val phone =
            Recording(
                RecordingInfo("b", Source.PHONE, Sport.RUN, 1_010_000, "Z"),
                listOf(TrackPoint(0, 48.0, 16.0)),
                steps(Source.PHONE, 150.0),
                listOf(Mark(60_000, MarkType.END)),
            )
        for (order in listOf(listOf(watch, phone), listOf(phone, watch))) {
            val merged = merge(order)
            assertEquals(1_000_000, merged.info.startedAt)
            assertEquals(10_000, merged.track.single().timeMs)
            assertEquals(160.0, merged.streams[Stream.STEPS]!!.last().value, 0.0)
            assertEquals(70_000, merged.durationMs)
        }
    }
}
