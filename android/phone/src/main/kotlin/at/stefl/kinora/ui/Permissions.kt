package at.stefl.kinora.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

val PERMISSIONS_LOCATION =
    listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
val PERMISSIONS_STEPS = listOf(Manifest.permission.ACTIVITY_RECOGNITION)
val PERMISSIONS_NOTIFY = listOf(Manifest.permission.POST_NOTIFICATIONS)
val PERMISSIONS_BLUETOOTH =
    listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

class PermissionState(val granted: Boolean, val ask: () -> Unit)

/**
 * Asks for permissions. When the system no longer shows its question, leads to the settings
 * instead.
 */
@Composable
fun rememberPermission(names: List<String>, onAnswer: (Boolean) -> Unit = {}): PermissionState {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun check() = names.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(check()) }
    var askedAt by remember { mutableStateOf(0L) }
    LifecycleResumeEffect(names) {
        granted = check()
        onPauseOrDispose {}
    }
    val launcher =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
            granted = check()
            // Answered faster than anybody can read: the system didn't show the question.
            val silent = System.currentTimeMillis() - askedAt < 300
            if (!granted && silent && answers.isNotEmpty())
                activity?.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                )
            onAnswer(granted)
        }
    return PermissionState(granted) {
        askedAt = System.currentTimeMillis()
        launcher.launch(names.toTypedArray())
    }
}
