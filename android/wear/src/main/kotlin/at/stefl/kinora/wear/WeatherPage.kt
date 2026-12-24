package at.stefl.kinora.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * The way from the watch face to the weather app: the face can only open an app whose name it
 * knows, and that differs from watch to watch.
 */
class WeatherPage : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val main = Intent(Intent.ACTION_MAIN)
        val weather = Intent(main).addCategory(Intent.CATEGORY_APP_WEATHER)
        val launcher = Intent(main).addCategory(Intent.CATEGORY_LAUNCHER)
        val found =
            packageManager.queryIntentActivities(weather, 0).firstOrNull()
                ?: packageManager.queryIntentActivities(launcher, 0).firstOrNull {
                    "weather" in it.activityInfo.packageName ||
                        "weather" in it.activityInfo.name.lowercase()
                }
        if (found == null) Toast.makeText(this, R.string.no_weather_app, Toast.LENGTH_LONG).show()
        else
            startActivity(
                Intent(main).setClassName(found.activityInfo.packageName, found.activityInfo.name)
            )
        finish()
    }
}
