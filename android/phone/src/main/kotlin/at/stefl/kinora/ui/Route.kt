package at.stefl.kinora.ui

sealed interface Route {
    data class Main(val tab: Tab) : Route

    data class Workout(val id: String) : Route

    data class Curve(val workout: String, val metric: Metric) : Route

    data class Follow(val trend: Trend) : Route

    data object Heart : Route

    data object Energy : Route

    data object Food : Route

    /** Writes something down for a day, or changes an entry. */
    data class Eat(val day: Long, val id: String?) : Route

    data object Form : Route

    data object Settings : Route

    data object Strap : Route

    data object Vo2max : Route

    data object Gear : Route

    data object Privacy : Route
}
