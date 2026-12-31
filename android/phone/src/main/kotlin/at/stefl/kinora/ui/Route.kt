package at.stefl.kinora.ui

import at.stefl.kinora.core.Sport

sealed interface Route {
    data class Main(val tab: Tab) : Route

    data object Start : Route

    data class Workout(val id: String) : Route

    /** Its route on the whole screen. */
    data class Map(val workout: String) : Route

    /** A picture or a text of it, to send to somebody. */
    data class Share(val workout: String) : Route

    data class Curve(val workout: String, val metric: Metric) : Route

    data class Follow(val trend: Trend) : Route

    data object Heart : Route

    data object Energy : Route

    data object Food : Route

    /** Writes something down for a day, or changes an entry. */
    data class Eat(val day: Long, val id: String?) : Route

    data object Form : Route

    /** How each sport changes over months and years. */
    data object Progress : Route

    /** Puts a workout together, or changes one that is given as its line. */
    data class Make(val sport: Sport, val line: String?) : Route

    data object Plan : Route

    data object MakePlan : Route

    /** A plan as text: one that is there, or something that came from another app. */
    data class PlanText(val id: String?, val text: String) : Route

    data object Settings : Route

    data object Strap : Route

    data object Shifter : Route

    data object Vo2max : Route

    data object Readiness : Route

    data object Gear : Route

    data object Privacy : Route

    data object Licences : Route
}
