package at.stefl.kinora.wear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

private const val HEART_RATE = "android.permission.health.READ_HEART_RATE"
private const val IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

/** Since Android 16 the heart rate has a permission of its own. */
val PERMISSION_HEART =
    if (Build.VERSION.SDK_INT >= 36) HEART_RATE else Manifest.permission.BODY_SENSORS

/** The system only grants this one after the others, and asks on a page of its own. */
val PERMISSION_BACKGROUND =
    if (Build.VERSION.SDK_INT >= 36) IN_BACKGROUND else Manifest.permission.BODY_SENSORS_BACKGROUND

val PERMISSIONS =
    listOf(
        Manifest.permission.ACTIVITY_RECOGNITION,
        PERMISSION_HEART,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.POST_NOTIFICATIONS,
    )

fun Context.may(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

fun Context.mayAll() = PERMISSIONS.all(::may)

/** Nights and the resting heart rate need the sensor also while nobody looks at the app. */
fun Context.lacksBackground() = may(PERMISSION_HEART) && !may(PERMISSION_BACKGROUND)
