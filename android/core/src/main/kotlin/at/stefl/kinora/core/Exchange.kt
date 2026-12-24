package at.stefl.kinora.core

import java.io.InputStream
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

private fun escape(text: String) =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** The workout as GPX 1.1, with heart rate in the extension most programs read. */
fun writeGpx(title: String, info: RecordingInfo, result: WorkoutResult): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    append("<gpx version=\"1.1\" creator=\"Kinora\" xmlns=\"http://www.topografix.com/GPX/1/1\"")
    append(" xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\">\n")
    append("<trk><name>").append(escape(title)).append("</name><type>")
    append(info.sport.name.lowercase()).append("</type><trkseg>\n")
    val beats = result.moments.filter { it.heartRate != null }
    // One moment stands for the time until the next. Farther away nobody measured anything.
    val reach =
        result.moments
            .zipWithNext { a, b -> b.timeMs - a.timeMs }
            .firstOrNull()
            .let {
                maxOf(15_000, it ?: 0)
            }
    var i = 0
    for (p in result.track) {
        append("<trkpt lat=\"")
            .append(p.latitude)
            .append("\" lon=\"")
            .append(p.longitude)
            .append("\">")
        p.altitude?.let { append("<ele>").append(it).append("</ele>") }
        append("<time>").append(Instant.ofEpochMilli(info.startedAt + p.timeMs)).append("</time>")
        while (i + 1 < beats.size && beats[i + 1].timeMs <= p.timeMs) i++
        val near = beats.getOrNull(i)?.takeIf { abs(it.timeMs - p.timeMs) <= reach }
        near?.heartRate?.let {
            append("<extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>").append(it.toInt())
            append("</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions>")
        }
        append("</trkpt>\n")
    }
    append("</trkseg></trk>\n</gpx>\n")
}

/**
 * Reads GPX (Strava and most others) and TCX (Google Takeout, Garmin). Returns null when there is
 * nothing with a time in it. The ID comes from the start and the source, so the same file read
 * twice is the same recording.
 */
fun readExchange(input: InputStream): Recording? {
    val handler = ExchangeHandler()
    val factory = SAXParserFactory.newInstance()
    try {
        factory.newSAXParser().parse(input, handler)
    } catch (_: org.xml.sax.SAXException) {
        return null
    }
    return handler.recording()
}

private class ExchangeHandler : DefaultHandler() {
    private class Point(
        val time: Long,
        val latitude: Double?,
        val longitude: Double?,
        val altitude: Double?,
        val heartRate: Double?,
    )

    private val points = mutableListOf<Point>()
    private val text = StringBuilder()
    private var inPoint = false
    private var inHeartRate = false
    private var time: Long? = null
    private var latitude: Double? = null
    private var longitude: Double? = null
    private var altitude: Double? = null
    private var heartRate: Double? = null
    private var sport = Sport.OTHER

    // Never fetch anything a file points to.
    override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

    override fun startElement(
        uri: String?,
        localName: String?,
        qName: String,
        attributes: Attributes,
    ) {
        text.clear()
        when (qName.substringAfter(':')) {
            "trkpt",
            "Trackpoint" -> {
                inPoint = true
                time = null
                altitude = null
                heartRate = null
                latitude = attributes.getValue("lat")?.toDoubleOrNull()
                longitude = attributes.getValue("lon")?.toDoubleOrNull()
            }
            "HeartRateBpm" -> inHeartRate = true
            "Activity" -> attributes.getValue("Sport")?.let { sport = sportOf(it) }
        }
    }

    override fun characters(characters: CharArray, start: Int, length: Int) {
        text.appendRange(characters, start, start + length)
    }

    override fun endElement(uri: String?, localName: String?, qName: String) {
        val value = text.toString().trim()
        text.clear()
        val name = qName.substringAfter(':')
        if (!inPoint) {
            if (name == "type") sport = sportOf(value)
            return
        }
        when (name) {
            "time",
            "Time" ->
                time =
                    runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
                        .getOrNull()
            "ele",
            "AltitudeMeters" -> altitude = value.toDoubleOrNull()
            "LatitudeDegrees" -> latitude = value.toDoubleOrNull()
            "LongitudeDegrees" -> longitude = value.toDoubleOrNull()
            "hr" -> heartRate = value.toDoubleOrNull()
            "Value" -> if (inHeartRate) heartRate = value.toDoubleOrNull()
            "HeartRateBpm" -> inHeartRate = false
            "trkpt",
            "Trackpoint" -> {
                inPoint = false
                time?.let { points += Point(it, latitude, longitude, altitude, heartRate) }
            }
        }
    }

    private fun sportOf(name: String): Sport {
        val lower = name.lowercase()
        return when {
            "run" in lower -> Sport.RUN
            "walk" in lower -> Sport.WALK
            "hik" in lower -> Sport.HIKE
            "bik" in lower || "cycl" in lower || "ride" in lower -> Sport.RIDE
            else -> Sport.OTHER
        }
    }

    fun recording(): Recording? {
        if (points.isEmpty()) return null
        points.sortBy { it.time }
        val start = points.first().time
        val info = RecordingInfo("import-$start", Source.IMPORT, sport, start, "Z")
        val track = points.mapNotNull { p ->
            if (p.latitude == null || p.longitude == null) null
            else TrackPoint(p.time - start, p.latitude, p.longitude, p.altitude)
        }
        val heart = points.mapNotNull { p ->
            p.heartRate?.let { Sample(p.time - start, it, Source.IMPORT) }
        }
        return Recording(
            info,
            track,
            if (heart.isEmpty()) emptyMap() else mapOf(Stream.HEART_RATE to heart),
            listOf(Mark(points.last().time - start, MarkType.END)),
        )
    }
}
