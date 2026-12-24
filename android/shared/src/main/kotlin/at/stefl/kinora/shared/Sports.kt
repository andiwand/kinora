package at.stefl.kinora.shared

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import at.stefl.kinora.core.Sport

@get:StringRes
val Sport.label: Int
    get() =
        when (this) {
            Sport.RUN -> R.string.sport_run
            Sport.WALK -> R.string.sport_walk
            Sport.HIKE -> R.string.sport_hike
            Sport.RIDE -> R.string.sport_ride
            Sport.STRENGTH -> R.string.sport_strength
            Sport.OTHER -> R.string.sport_other
        }

val Sport.icon: ImageVector
    get() =
        when (this) {
            Sport.RUN -> Icons.Run
            Sport.WALK -> Icons.Walk
            Sport.HIKE -> Icons.Hike
            Sport.RIDE -> Icons.Ride
            Sport.STRENGTH -> Icons.Strength
            Sport.OTHER -> Icons.Other
        }

/** The names of the heart rate zones, from very easy to very hard. */
val ZONE_NAMES =
    listOf(R.string.zone_0, R.string.zone_1, R.string.zone_2, R.string.zone_3, R.string.zone_4)
