package at.stefl.kinora.core

/**
 * What wears out while training, and how many kilometres it usually lasts. The ranges are what
 * makers and shops commonly say, see "Shoes and bikes" in spec/data.md: a guide, not a measurement.
 */
enum class GearKind(val lasts: IntRange?, val sports: List<Sport>) {
    RUNNING(500..800, listOf(Sport.RUN, Sport.WALK, Sport.HIKE)),
    /** Light ones with a plate, made for races. */
    RACING(250..500, listOf(Sport.RUN, Sport.WALK, Sport.HIKE)),
    HIKING(800..1600, listOf(Sport.RUN, Sport.WALK, Sport.HIKE)),
    /** Its parts wear out one by one, so there is no number for the whole. */
    BIKE(null, listOf(Sport.RIDE)),
}

enum class Wear {
    GOOD,
    /** In the range where many need new ones. */
    LOOK,
    WORN,
}

/** From where to where it is time to look: what the user set, or what is usual. */
fun GearKind.lasts(limitKm: Int?): IntRange? =
    if (limitKm != null) limitKm * 4 / 5..limitKm else lasts

fun wearOf(metres: Double, lasts: IntRange?): Wear =
    when {
        lasts == null || metres < lasts.first * 1000.0 -> Wear.GOOD
        metres < lasts.last * 1000.0 -> Wear.LOOK
        else -> Wear.WORN
    }
