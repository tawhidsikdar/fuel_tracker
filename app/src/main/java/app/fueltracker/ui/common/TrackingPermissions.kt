package app.fueltracker.ui.common

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** The permissions ride tracking asks for, in Android's required order (§5.8). */
object TrackingPermissions {
    val ordered = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        Manifest.permission.ACTIVITY_RECOGNITION,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    fun label(permission: String) = when (permission) {
        Manifest.permission.ACCESS_FINE_LOCATION -> "Location"
        Manifest.permission.ACCESS_BACKGROUND_LOCATION -> "Background location"
        Manifest.permission.ACTIVITY_RECOGNITION -> "Physical activity"
        else -> "Notifications"
    }

    /** Background location and activity recognition are runtime permissions from API 29, notifications from 33. */
    fun needed(permission: String) = when (permission) {
        Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION ->
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        else -> true
    }

    fun granted(context: Context, permission: String) =
        !needed(permission) || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Opens this app's page in the system settings, where any permission can be changed. */
    fun openAppSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * Asks for each missing tracking permission in turn (background location only once location is granted), then
 * calls [onFinished] with whether a location or activity permission was refused. Refusing notifications alone
 * does not count: tracking works without them. Returns the function that starts the sequence.
 */
@Composable
fun rememberTrackingPermissionRequest(onFinished: (refused: Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val finished by rememberUpdatedState(onFinished)
    var current by remember { mutableStateOf<String?>(null) }
    var refused by remember { mutableStateOf(false) }
    val asked = remember { mutableSetOf<String>() }
    lateinit var requestNext: () -> Unit
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok && current != android.Manifest.permission.POST_NOTIFICATIONS) refused = true
        requestNext()
    }
    requestNext = {
        val next = TrackingPermissions.ordered.firstOrNull { p ->
            p !in asked && !TrackingPermissions.granted(context, p) &&
                (p != android.Manifest.permission.ACCESS_BACKGROUND_LOCATION ||
                    TrackingPermissions.granted(context, android.Manifest.permission.ACCESS_FINE_LOCATION))
        }
        if (next != null) {
            asked += next
            current = next
            launcher.launch(next)
        } else {
            finished(refused)
        }
    }
    return {
        asked.clear()
        refused = false
        requestNext()
    }
}
