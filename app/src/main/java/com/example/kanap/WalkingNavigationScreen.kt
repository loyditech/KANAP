package com.example.kanap

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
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
internal fun WalkingNavigationScreen(destination: StallLocation, onDismiss: () -> Unit) {
    val (gps, requestLocation) = rememberNavigationLocation()
    val settings = remember {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) null
        else SupabaseSettings(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    }
    val api = remember(settings) { WalkingRouteApi(settings) }
    var allowed by rememberSaveable { mutableStateOf(settings != null) }
    if (!allowed) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color.White,
            title = { Text("Find a walking route?", fontWeight = FontWeight.Bold, color = KanapInk) },
            text = {
                Text(
                    "KANAP shares your current coordinates and the stall pin with FOSSGIS to find a walking path. The service logs route requests.",
                    color = KanapMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { allowed = true }) {
                    Text("Show route", color = KanapOrange, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = KanapMuted)
                }
            },
        )
    } else {
        WalkingNavigationContent(destination, gps, requestLocation, api::route, onDismiss)
    }
}

/** UI state is independent of the provider and GPS hardware for emulator route simulation. */
@Composable
internal fun WalkingNavigationContent(
    destination: StallLocation,
    gps: NavigationLocationState,
    requestLocation: () -> Unit,
    loadRoute: (suspend (StallLocation, StallLocation) -> WalkingRoute)?,
    onDismiss: () -> Unit,
    elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    val uriHandler = LocalUriHandler.current
    var linkFailed by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<WalkingRoute?>(null) }
    var origin by remember { mutableStateOf<StallLocation?>(null) }
    var progress by remember { mutableStateOf<RouteProgress?>(null) }
    var active by remember { mutableStateOf(false) }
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
        if (metersBetween(start, destination) > 10_000) {
            error = R.string.nav_too_far
            active = false
            return
        }
        lastRequest = elapsedRealtime()
        loading = true
        error = 0
        active = false
        arrived = false
        route = null
        progress = null
        offRouteCount = 0
        routeJob = scope.launch {
            try {
                val result = service(start, destination)
                route = result
                origin = start
                progress = routeProgress(result, start)
                active = resume && gps.usable
                follow = active
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when ((e as? WalkingRouteFailure)?.status) {
                    429 -> R.string.nav_rate_limit
                    422 -> R.string.nav_no_route
                    401, 404, 503 -> R.string.nav_service_unavailable
                    else -> R.string.nav_route_failed
                }
            } finally {
                loading = false
            }
        }
    }

    var previewRequested by remember(destination) { mutableStateOf(false) }
    LaunchedEffect(destination, gps.usable, loadRoute != null) {
        if (!previewRequested && gps.usable && loadRoute != null) {
            previewRequested = true
            fetchRoute(false)
        }
    }
    LaunchedEffect(gps.foreground) {
        if (!gps.foreground) {
            routeJob?.cancel()
            active = false
            follow = false
        }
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
            arrived = true
            active = false
            follow = false
        }
    }

    val freshOrigin = origin?.let { start -> gps.fix?.let { metersBetween(start, it.point) <= 40 } } == true
    val currentRoute = route
    val position = progress
    val remainingRatio = if (currentRoute != null && position != null)
        (1 - position.alongMeters / currentRoute.cumulative.last()).coerceIn(0.0, 1.0) else 1.0

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(containerColor = KanapCream) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.nav_title),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = KanapInk,
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("close_navigation")) {
                        Text(stringResource(R.string.close), color = KanapOrange, fontWeight = FontWeight.SemiBold)
                    }
                }

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, KanapBorder),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppIcon("pin", KanapOrange, Modifier.size(16.dp))
                            Text(
                                stringResource(
                                    when {
                                        !gps.permitted -> R.string.nav_permission
                                        !gps.enabled -> R.string.nav_location_off
                                        !gps.precise -> R.string.nav_approximate
                                        !gps.usable -> R.string.nav_waiting
                                        else -> R.string.nav_location_ready
                                    },
                                ),
                                color = KanapInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        gps.fix?.let {
                            Text(
                                stringResource(
                                    R.string.nav_accuracy,
                                    ceil(it.accuracyMeters.toDouble()).toInt(),
                                    ((gps.elapsedMillis - it.elapsedMillis).coerceAtLeast(0) / 1000).toInt(),
                                ),
                                fontSize = 11.sp,
                                color = KanapMuted,
                                modifier = Modifier.padding(start = 24.dp),
                            )
                        }
                        if (!gps.permitted || !gps.precise) {
                            OutlinedButton(
                                onClick = requestLocation,
                                border = BorderStroke(1.dp, KanapOrange),
                                modifier = Modifier.fillMaxWidth().testTag("request_navigation_location"),
                            ) {
                                Text(stringResource(R.string.nav_use_location), color = KanapOrange)
                            }
                        }
                    }
                }

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, KanapBorder),
                    modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 140.dp).testTag("navigation_map"),
                ) {
                    NativeStallMap(
                        listOf(MealPin("destination", destination, stringResource(R.string.nav_destination), true)),
                        destination,
                        routePoints = currentRoute?.points.orEmpty(),
                        userFix = gps.fix?.takeIf { gps.usable },
                        followUser = follow && gps.usable,
                    )
                }

                if (loadRoute == null) {
                    Surface(
                        color = KanapSubtle,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("navigation_setup_needed"),
                    ) {
                        Text(
                            stringResource(R.string.nav_setup_needed),
                            color = KanapMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                }

                if (loading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = KanapOrange, trackColor = KanapPeach)
                        Text(stringResource(R.string.nav_calculating), fontSize = 12.sp, color = KanapMuted)
                    }
                }

                if (error != 0) {
                    Surface(color = KanapAmberTint, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            stringResource(error),
                            color = KanapAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                }

                if (currentRoute != null) {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, KanapBorder),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier.size(34.dp).background(KanapPeach, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppIcon("walk", KanapOrange, Modifier.size(18.dp))
                                }
                                Text(
                                    stringResource(
                                        if (active) R.string.nav_remaining else R.string.nav_route_summary,
                                        ceil(currentRoute.distanceMeters * remainingRatio).toInt(),
                                        max(1, ceil(currentRoute.durationSeconds * remainingRatio / 60).toInt()),
                                    ),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = KanapInk,
                                )
                            }

                            if (arrived) {
                                Surface(color = KanapGreenTint, shape = RoundedCornerShape(10.dp)) {
                                    Text(
                                        stringResource(R.string.nav_arrived),
                                        color = KanapGreen,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }

                            if (active && offRouteCount > 0) {
                                Surface(color = KanapAmberTint, shape = RoundedCornerShape(10.dp)) {
                                    Text(
                                        stringResource(R.string.nav_off_route),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = KanapAmber,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }

                            if (active && gps.usable && offRouteCount == 0 && position != null) {
                                Surface(
                                    color = KanapPeach,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, KanapBorder),
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            position.step.instruction,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = KanapInk,
                                            modifier = Modifier.testTag("navigation_instruction"),
                                        )
                                        currentRoute.steps.getOrNull(currentRoute.steps.indexOf(position.step) + 1)?.let { next ->
                                            Text(
                                                stringResource(R.string.nav_next_instruction, next.instruction),
                                                fontSize = 12.sp,
                                                color = KanapMuted,
                                            )
                                        }
                                        Text(
                                            stringResource(
                                                R.string.nav_step_distance,
                                                ceil((currentRoute.cumulative[position.step.end] - position.alongMeters).coerceAtLeast(0.0)).toInt(),
                                            ),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KanapOrange,
                                        )
                                    }
                                }
                            }

                            if (!active) {
                                Column(
                                    Modifier.heightIn(max = 128.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    currentRoute.steps.forEachIndexed { i, step ->
                                        if (i > 0) HorizontalDivider(color = KanapBorder)
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                Modifier.size(22.dp).background(KanapPeach, CircleShape),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    (i + 1).toString(),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = KanapOrange,
                                                )
                                            }
                                            Text(
                                                step.instruction,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = KanapInk,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                currentRoute.attribution.ifBlank { "© openrouteservice · © OpenStreetMap contributors" },
                                fontSize = 10.sp,
                                color = KanapMuted,
                            )
                        }
                    }
                }

                if (active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { follow = !follow },
                            border = BorderStroke(1.dp, KanapOrange),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(if (follow) R.string.nav_explore else R.string.nav_follow),
                                color = KanapOrange,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Button(
                            onClick = { active = false; follow = false },
                            colors = ButtonDefaults.buttonColors(containerColor = KanapOrange, contentColor = Color.White),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("stop_navigation"),
                        ) {
                            Text(stringResource(R.string.nav_stop), fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            if (currentRoute != null && freshOrigin && !arrived) {
                                active = true
                                follow = true
                            } else {
                                fetchRoute(false)
                            }
                        },
                        enabled = loadRoute != null && gps.usable && !loading &&
                                ((currentRoute != null && freshOrigin && !arrived) || elapsedRealtime() - lastRequest >= 3000),
                        colors = ButtonDefaults.buttonColors(containerColor = KanapOrange, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("start_navigation"),
                    ) {
                        Text(
                            stringResource(if (currentRoute != null && freshOrigin && !arrived) R.string.nav_start else R.string.nav_get_route),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                if (linkFailed) {
                    Text("No app available to open this link.", fontSize = 12.sp, color = KanapMuted)
                }

                Text(stringResource(R.string.nav_foreground_notice), color = KanapMuted, fontSize = 10.sp)
            }
        }
    }
}