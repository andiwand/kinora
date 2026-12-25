package at.stefl.kinora.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Sunrise and sunset in hours of the local day, such as 7.75. In the far north the sun can set
 * after 24.
 */
data class Daylight(val rise: Double, val set: Double)

/**
 * When the sun rises and sets, to about two minutes: the equation of time and the declination of
 * NOAA. The sun counts as risen when its upper edge shows, with the bending of the air. A day
 * without a night is 0 to 24, and one without a day is noon to noon.
 */
fun daylight(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId): Daylight {
    val year = 2 * Math.PI / date.lengthOfYear() * (date.dayOfYear - 1)
    val minutes =
        229.18 *
            (0.000075 + 0.001868 * cos(year) -
                0.032077 * sin(year) -
                0.014615 * cos(2 * year) -
                0.040849 * sin(2 * year))
    val declination =
        0.006918 - 0.399912 * cos(year) + 0.070257 * sin(year) - 0.006758 * cos(2 * year) +
            0.000907 * sin(2 * year) - 0.002697 * cos(3 * year) + 0.00148 * sin(3 * year)
    val offset = zone.rules.getOffset(date.atTime(12, 0).atZone(zone).toInstant()).totalSeconds
    // Beyond the date line a clock can be a day ahead of its sun.
    val noon = (12 - minutes / 60 - longitude / 15 + offset / 3600.0).mod(24.0)
    val north = Math.toRadians(latitude.coerceIn(-89.0, 89.0))
    val edge = sin(Math.toRadians(-0.833))
    val angle = (edge - sin(north) * sin(declination)) / (cos(north) * cos(declination))
    if (angle >= 1) return Daylight(noon, noon)
    if (angle <= -1) return Daylight(0.0, 24.0)
    val half = Math.toDegrees(acos(angle)) / 15
    return Daylight(noon - half, noon + half)
}

/**
 * The moon of a day: its [phase], when it stands highest, and how many hours before and after that
 * it is up. Hours are those of the local day, and can be over 24.
 */
data class Moon(val phase: Double, val top: Double, val half: Double) {
    /**
     * How far it is on its way over the sky, from 0 at its rise to 1 at its set. Null: it is down.
     */
    fun way(hour: Double): Double? {
        val part = (hour - top + half).mod(24.0) / (2 * half)
        return part.takeIf { half > 0 && it <= 1 }
    }
}

/**
 * Where the moon stands. It trails the sun by its phase, and is up for as long as the sun is in
 * that season which is as far away: a full moon in winter is up like the sun in summer. That is
 * half an hour off as a rule and an hour at most, two in the far north, which is enough for a
 * picture.
 */
fun moonAt(now: Instant, latitude: Double, longitude: Double, zone: ZoneId): Moon {
    val phase = moonPhase(now)
    val date = now.atZone(zone).toLocalDate()
    val sun = daylight(date, latitude, longitude, zone)
    val away = daylight(date.plusDays((phase * 365.25).roundToLong()), latitude, longitude, zone)
    return Moon(phase, (sun.rise + sun.set) / 2 + 24 * phase, (away.set - away.rise) / 2)
}

/** The same without a place, for a day of twelve hours. */
fun moonAt(now: Instant): Moon = moonPhase(now).let { Moon(it, 12 + 24 * it, 6.0) }

/**
 * The phase of the moon: 0 is new, a quarter is half and growing, 0.5 is full. Good to a few hours.
 */
fun moonPhase(now: Instant): Double {
    val newMoon = LocalDate.of(2000, 1, 6).atTime(18, 14).toInstant(ZoneOffset.UTC)
    val days = (now.epochSecond - newMoon.epochSecond) / 86_400.0
    val month = 29.530588853
    // The path of the moon and the one of the earth are no circles.
    val moon = Math.toRadians(134.963 + 13.064993 * (days + 5.26))
    val sun = Math.toRadians(357.529 + 0.98560028 * (days + 5.26))
    val degrees = 360 * days / month + 6.289 * sin(moon) - 2.1 * sin(sun)
    return (degrees / 360).mod(1.0)
}
