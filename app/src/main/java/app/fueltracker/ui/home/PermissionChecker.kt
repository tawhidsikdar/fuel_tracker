package app.fueltracker.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Whether every permission ride tracking needs is granted. Behind an interface so tests can fake it. */
fun interface PermissionChecker {
    fun trackingPermissionsGranted(): Boolean
}

class AndroidPermissionChecker(private val context: Context) : PermissionChecker {
    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun trackingPermissionsGranted(): Boolean {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) return false
        // Background location and activity recognition are runtime permissions from Android 10 (API 29).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) &&
            granted(Manifest.permission.ACTIVITY_RECOGNITION)
    }
}
