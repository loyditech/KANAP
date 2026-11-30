package com.example.kanap

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

internal data class NavigationFix(val point: StallLocation, val accuracyMeters: Float, val elapsedMillis: Long)

internal class NavigationLocationState {
    var fix by mutableStateOf<NavigationFix?>(null)
    var precise by mutableStateOf(false)
    var permitted by mutableStateOf(false)
    var enabled by mutableStateOf(false)
    var foreground by mutableStateOf(false)
    var elapsedMillis by mutableLongStateOf(SystemClock.elapsedRealtime())
    val usable get() = foreground && enabled && fix?.let {
        usableNavigationFix(it.accuracyMeters, elapsedMillis - it.elapsedMillis, precise)
    } == true
}

/** Foreground-only updates, API 24+, with no background permission or stored GPS history. */
@Composable
internal fun rememberNavigationLocation(): Pair<NavigationLocationState, () -> Unit> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { NavigationLocationState() }
    var revision by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { revision++ }
    val request: () -> Unit = {
        permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    // Refresh elapsedMillis every 10s instead of every 1s so borderline fix ages don't thrash UI every second.
    LaunchedEffect(Unit) {
        while (true) {
            state.elapsedMillis = SystemClock.elapsedRealtime()
            delay(10_000L)
        }
    }

    DisposableEffect(context, lifecycle, revision) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var listening = false
        fun permissions() {
            state.precise = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            state.permitted = state.precise || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val point = parseStallLocation(location.latitude.toString(), location.longitude.toString()) ?: return
                val fix = NavigationFix(
                    point = point,
                    accuracyMeters = if (location.hasAccuracy()) location.accuracy else Float.POSITIVE_INFINITY,
                    elapsedMillis = location.elapsedRealtimeNanos / 1_000_000,
                )
                val old = state.fix
                // Ignore out-of-order updates; do not replace a recent GPS fix with a coarse network fix.
                if (old == null || (fix.elapsedMillis > old.elapsedMillis &&
                            (fix.elapsedMillis - old.elapsedMillis > 5000 || fix.accuracyMeters <= old.accuracyMeters * 1.5))) {
                    state.fix = fix
                    state.elapsedMillis = SystemClock.elapsedRealtime()
                }
            }
            override fun onProviderEnabled(provider: String) {
                state.enabled = true
                state.elapsedMillis = SystemClock.elapsedRealtime()
            }
            override fun onProviderDisabled(provider: String) {
                state.enabled = runCatching {
                    manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                }.getOrDefault(false)
                state.elapsedMillis = SystemClock.elapsedRealtime()
            }
            @Deprecated("Required for Android 7–9")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        fun sync() {
            if (listening) { manager.removeUpdates(listener); listening = false }
            permissions()
            state.foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            state.enabled = runCatching {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
            state.elapsedMillis = SystemClock.elapsedRealtime()
            if (!state.foreground || !state.permitted) return
            try {
                listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
                    if ((provider != LocationManager.GPS_PROVIDER || state.precise) && manager.allProviders.contains(provider)) {
                        manager.requestLocationUpdates(provider, 2000L, 1f, listener, Looper.getMainLooper())
                        listening = true
                    }
                }
            } catch (_: SecurityException) {
                state.permitted = false
                state.precise = false
            }
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        onDispose {
            lifecycle.removeObserver(observer)
            manager.removeUpdates(listener)
        }
    }
    return state to request
}