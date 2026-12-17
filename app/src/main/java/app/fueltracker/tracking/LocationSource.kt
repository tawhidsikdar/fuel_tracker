package app.fueltracker.tracking

import android.annotation.SuppressLint
import android.content.Context
import app.fueltracker.core.tracking.LocationFix
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.time.Instant
import java.util.concurrent.Executors

/** Where GPS fixes come from during a ride. Only started while a ride is being tracked. */
interface LocationSource {
    /** Starts delivering fixes to [onFix], on a background thread. */
    fun start(onFix: (LocationFix) -> Unit)
    fun stop()
}

/** Fused Location at high accuracy, about every 5 s (§7). */
class FusedLocationSource(context: Context) : LocationSource {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(context.applicationContext) }
    private val executor by lazy { Executors.newSingleThreadExecutor() }
    private var callback: LocationCallback? = null

    @SuppressLint("MissingPermission") // the service checks the permissions before starting a ride
    override fun start(onFix: (LocationFix) -> Unit) {
        stop()
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(INTERVAL_MS)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { l ->
                    // A fix with no accuracy is treated as unusable and filtered out by RideDistance.
                    val accuracy = if (l.hasAccuracy()) l.accuracy else Float.MAX_VALUE
                    onFix(LocationFix(Instant.ofEpochMilli(l.time), l.latitude, l.longitude, accuracy))
                }
            }
        }
        callback = cb
        client.requestLocationUpdates(request, executor, cb)
    }

    override fun stop() {
        callback?.let { client.removeLocationUpdates(it) }
        callback = null
    }

    private companion object {
        const val INTERVAL_MS = 5_000L
    }
}
