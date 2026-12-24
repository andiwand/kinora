package at.stefl.kinora.ui

sealed interface Route {
    data class Main(val tab: Tab) : Route

    data class Workout(val id: String) : Route

    data object Settings : Route

    data object Strap : Route

    data object Vo2max : Route

    data object Gear : Route

    data object Privacy : Route
}
