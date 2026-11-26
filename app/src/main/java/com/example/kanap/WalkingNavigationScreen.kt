package com.example.kanap

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.kanap.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max

@Composable
internal fun WalkingNavigationScreen(destination: StallLocation, onDone: () -> Unit, onDismiss: () -> Unit) {
    val (gps, requestLocation) = rememberNavigationLocation()
    val settings = remember {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) null else SupabaseSettings(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    }
    val api = remember(settings) { WalkingRouteApi(settings) }
    val publicRouter = remember { WalkingRouteApi(null) }
    var allowed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (!allowed) {
        AlertDialog(onDismissRequest = onDismiss, title = { Text("Find a walking route?") },
            text = { Text("KANAP sends your current location and stall pin to its walking route provider. If the KANAP routing endpoint is unavailable, FOSSGIS can calculate the route and logs requests.") },
            confirmButton = { TextButton(onClick = { allowed = true }) { Text("Show route") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
    } else WalkingNavigationContent(destination, gps, requestLocation, { origin, target ->
        try { api.route(origin, target) }
        catch (failure: WalkingRouteFailure) {
            if (settings == null || failure.status != 404) throw failure
            publicRouter.route(origin, target)
        }
    }, onDismiss, onDone = onDone)
}

/** UI state is independent of the provider and GPS hardware for emulator route simulation. */
@Composable
internal fun WalkingNavigationContent(
    destination: StallLocation, gps: NavigationLocationState, requestLocation: () -> Unit,
    loadRoute: (suspend (StallLocation, StallLocation) -> WalkingRoute)?, onDismiss: () -> Unit,
    elapsedRealtime: () -> Long = SystemClock::elapsedRealtime, onDone: () -> Unit = onDismiss,
) {
    var route by remember { mutableStateOf<WalkingRoute?>(null) }
    var origin by remember { mutableStateOf<StallLocation?>(null) }
    var progress by remember { mutableStateOf<RouteProgress?>(null) }
    var active by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var arrived by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var offRouteCount by remember { mutableIntStateOf(0) }
    var lastRequest by remember { mutableLongStateOf(-30_000L) }
    val scope = rememberCoroutineScope()
    var routeJob by remember { mutableStateOf<Job?>(null) }
    fun fetchRoute(resume: Boolean) {
        val start = gps.fix?.point ?: return
        val service = loadRoute ?: return
        if (!gps.usable || loading) return
        if (metersBetween(start, destination) > 10_000) { error = R.string.nav_too_far; active = false; return }
        lastRequest = elapsedRealtime()
        loading = true; error = 0; active = false; arrived = false
        route = null; progress = null; offRouteCount = 0
        routeJob = scope.launch {
            try {
                val result = service(start, destination)
                route = result; origin = start
                progress = routeProgress(result, start)
                active = resume && gps.usable
                follow = active
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = when ((e as? WalkingRouteFailure)?.status) {
                    429 -> R.string.nav_rate_limit
                    422 -> R.string.nav_no_route
                    401, 404, 503 -> R.string.nav_service_unavailable
                    else -> R.string.nav_route_failed
                }
            } finally { loading = false }
        }
    }
    val atStall = gps.usable && gps.fix?.let {
        it.accuracyMeters <= 15 && metersBetween(it.point, destination) <= 10
    } == true
    LaunchedEffect(atStall) {
        if (atStall && !arrived) {
            routeJob?.cancel()
            arrived = true
            active = false
            follow = false
        }
    }
    LaunchedEffect(arrived) {
        if (arrived) {
            val vibrator = context.getSystemService(android.os.Vibrator::class.java)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                vibrator?.vibrate(android.os.VibrationEffect.createOneShot(300, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(300)
            }
        }
    }
    var previewRequested by remember(destination) { mutableStateOf(false) }
    LaunchedEffect(destination, gps.usable, loadRoute != null) {
        if (!atStall && !arrived && !previewRequested && gps.usable && loadRoute != null) {
            previewRequested = true
            fetchRoute(false)
        }
    }
    LaunchedEffect(gps.foreground) {
        if (!gps.foreground) { routeJob?.cancel(); active = false; follow = false }
    }
    LaunchedEffect(gps.fix, active, route) {
        val current = route ?: return@LaunchedEffect
        val fix = gps.fix ?: return@LaunchedEffect
        if (!active || !gps.usable) return@LaunchedEffect
        val position = routeProgress(current, fix.point, progress?.alongMeters)
        progress = position
        offRouteCount = if (position.awayMeters > max(40.0, fix.accuracyMeters * 2.0)) offRouteCount + 1 else 0
        if (offRouteCount >= 3 && elapsedRealtime() - lastRequest >= 30_000) {
            fetchRoute(true)
        } else if (position.awayMeters <= 35 && current.cumulative.last() - position.alongMeters <= 25 &&
            fix.accuracyMeters <= 25 && metersBetween(fix.point, destination) <= 25) {
            arrived = true; active = false; follow = false

        }
    }
    val freshOrigin = origin?.let { start -> gps.fix?.let { metersBetween(start, it.point) <= 40 } } == true
    val currentRoute = route
    val position = progress
    val remainingRatio = if (currentRoute != null && position != null)
        (1 - position.alongMeters / currentRoute.cumulative.last()).coerceIn(0.0, 1.0) else 1.0
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(containerColor = KanapCream) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.nav_title), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("close_navigation")) { Text(stringResource(R.string.close)) }
                }
                Text(stringResource(when {
                    !gps.permitted -> R.string.nav_permission
                    !gps.enabled -> R.string.nav_location_off
                    !gps.precise -> R.string.nav_approximate
                    !gps.usable -> R.string.nav_waiting
                    else -> R.string.nav_location_ready
                }), color = KanapMuted, fontSize = 12.sp)
                gps.fix?.let { Text(stringResource(R.string.nav_accuracy, ceil(it.accuracyMeters.toDouble()).toInt(),
                    ((gps.elapsedMillis - it.elapsedMillis).coerceAtLeast(0) / 1000).toInt()), fontSize = 11.sp, color = KanapMuted) }
                if (!gps.permitted || !gps.precise) OutlinedButton(onClick = requestLocation,
                    modifier = Modifier.fillMaxWidth().testTag("request_navigation_location")) { Text(stringResource(R.string.nav_use_location)) }
                Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 140.dp).testTag("navigation_map")) {
                    NativeStallMap(listOf(MealPin("destination", destination, stringResource(R.string.nav_destination), true)),
                        destination, routePoints = currentRoute?.points.orEmpty(),
                        userFix = gps.fix?.takeIf { gps.usable }, followUser = follow && gps.usable)
                }
                if (arrived) {
                    Dialog(onDismissRequest = onDone) {
                        Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = KanapCream) {
                            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(shape = androidx.compose.foundation.shape.CircleShape, color = KanapGreenTint) {
                                    AppIcon("check", KanapGreen, Modifier.padding(12.dp).size(26.dp))
                                }
                                Text("You’ve arrived", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(stringResource(R.string.nav_arrived), color = KanapMuted)
                                Button(onClick = onDone, modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = KanapOrange)) {
                                    Text("View break plan")
                                }
                            }
                        }
                    }
                    return@Column
                }
                if (loadRoute == null) Text(stringResource(R.string.nav_setup_needed), color = KanapMuted,
                    fontSize = 12.sp, modifier = Modifier.testTag("navigation_setup_needed"))
                if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.nav_calculating), fontSize = 12.sp) }
                if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                if (currentRoute != null) {
                    Text(stringResource(if (active) R.string.nav_remaining else R.string.nav_route_summary,
                        ceil(currentRoute.distanceMeters * remainingRatio).toInt(),
                        max(1, ceil(currentRoute.durationSeconds * remainingRatio / 60).toInt())), fontWeight = FontWeight.Bold)
                    if (active && offRouteCount > 0) Text(stringResource(R.string.nav_off_route), fontSize = 12.sp, color = KanapOrange)
                    if (active && gps.usable && offRouteCount == 0 && position != null) {
                        Text(position.step.instruction, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("navigation_instruction"))
                        currentRoute.steps.getOrNull(currentRoute.steps.indexOf(position.step) + 1)?.let { next ->
                            Text(stringResource(R.string.nav_next_instruction, next.instruction), fontSize = 12.sp)
                        }
                        Text(stringResource(R.string.nav_step_distance,
                            ceil((currentRoute.cumulative[position.step.end] - position.alongMeters).coerceAtLeast(0.0)).toInt()), fontSize = 12.sp)
                    }
                    if (!active) Column(Modifier.heightIn(max = 110.dp).verticalScroll(rememberScrollState())) {
                        currentRoute.steps.forEachIndexed { i, step -> Text("${i + 1}. ${step.instruction}", fontSize = 12.sp) }
                    }
                    Text(currentRoute.attribution.ifBlank { "© openrouteservice · © OpenStreetMap contributors" }, fontSize = 10.sp, color = KanapMuted)
                }
                if (active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { follow = !follow }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(if (follow) R.string.nav_explore else R.string.nav_follow))
                        }
                        Button(onClick = { active = false; follow = false }, modifier = Modifier.weight(1f).testTag("stop_navigation")) {
                            Text(stringResource(R.string.nav_stop))
                        }
                    }
                } else {
                    Button(onClick = {
                        if (currentRoute != null && freshOrigin && !arrived) { active = true; follow = true }
                        else fetchRoute(false)
                    }, enabled = loadRoute != null && gps.usable && !loading &&
                        ((currentRoute != null && freshOrigin && !arrived) || elapsedRealtime() - lastRequest >= 3000),
                        modifier = Modifier.fillMaxWidth().testTag("start_navigation")) {
                        Text(stringResource(if (currentRoute != null && freshOrigin && !arrived) R.string.nav_start else R.string.nav_get_route))
                    }
                }
                Text(stringResource(R.string.nav_foreground_notice), color = KanapMuted, fontSize = 10.sp)
            }
        }
    }
}
