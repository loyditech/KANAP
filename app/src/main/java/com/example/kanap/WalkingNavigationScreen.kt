package com.example.kanap

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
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
import androidx.compose.ui.platform.LocalContext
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
internal fun WalkingNavigationScreen(destination: StallLocation, onDone: () -> Unit, onDetected: () -> Unit = {}, onDismiss: () -> Unit) {
    val (gps, requestLocation) = rememberNavigationLocation()
    val settings = remember {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) null
        else SupabaseSettings(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    }
    val api = remember(settings) { WalkingRouteApi(settings) }
    val publicRouter = remember { WalkingRouteApi(null) }
    var allowed by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { allowed = true }
    if (!allowed) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color.White,
            title = { Text("Find a walking route?", color = KanapInk, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "KANAP sends your current location and stall pin to its walking route provider. If the KANAP routing endpoint is unavailable, FOSSGIS can calculate the route and logs requests.",
                    color = KanapMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else allowed = true
                }) {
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
        WalkingNavigationContent(
            destination = destination,
            gps = gps,
            requestLocation = requestLocation,
            loadRoute = { origin, target ->
                try {
                    api.route(origin, target)
                } catch (failure: WalkingRouteFailure) {
                    if (settings == null || failure.status != 404) throw failure
                    publicRouter.route(origin, target)
                }
            },
            onDismiss = onDismiss,
            onDetected = onDetected,
            onDone = onDone,
        )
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
    onDetected: () -> Unit = {},
    onDone: () -> Unit = onDismiss,
) {
    var route by remember { mutableStateOf<WalkingRoute?>(null) }
    var origin by remember { mutableStateOf<StallLocation?>(null) }
    var progress by remember { mutableStateOf<RouteProgress?>(null) }
    var active by remember { mutableStateOf(false) }
    val context = LocalContext.current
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
            onDetected()
            notifyStallArrival(context)
            val vibrator = context.getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 120, 350), -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 250, 120, 350), -1)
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

    LaunchedEffect(gps.foreground, gps.usable) {
        if (!gps.foreground || !gps.usable) {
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
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.nav_title),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = KanapInk,
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.testTag("close_navigation")) {
                        Text(stringResource(R.string.close), color = KanapOrange, fontWeight = FontWeight.SemiBold)
                    }
                }

                Text(
                    text = stringResource(
                        when {
                            !gps.permitted -> R.string.nav_permission
                            !gps.enabled -> R.string.nav_location_off
                            !gps.precise -> R.string.nav_approximate
                            !gps.usable -> R.string.nav_waiting
                            else -> R.string.nav_location_ready
                        },
                    ),
                    color = KanapMuted,
                    fontSize = 12.sp,
                )

                if (!gps.enabled) {
                    Surface(
                        color = KanapAmberTint,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, KanapAmber),
                        modifier = Modifier.fillMaxWidth().testTag("nav_location_off_banner"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(KanapAmber.copy(alpha = 0.16f), CircleShape),
                            ) {
                                AppIcon("pin", KanapAmber, Modifier.size(18.dp))
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "Device location is off",
                                    color = KanapInk,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Turn on location to update your position and route.",
                                    color = KanapMuted,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                )
                            }
                            Button(
                                onClick = {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                },
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = KanapAmber,
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 36.dp).testTag("turn_on_location"),
                            ) {
                                Text("Turn on", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                gps.fix?.let {
                    Text(
                        text = stringResource(
                            R.string.nav_accuracy,
                            ceil(it.accuracyMeters.toDouble()).toInt(),
                            ((gps.elapsedMillis - it.elapsedMillis).coerceAtLeast(0) / 1000).toInt(),
                        ),
                        fontSize = 11.sp,
                        color = KanapMuted,
                    )
                }

                if (!gps.permitted || !gps.precise) {
                    OutlinedButton(
                        onClick = requestLocation,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, KanapOrange),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = KanapOrange),
                        modifier = Modifier.fillMaxWidth().testTag("request_navigation_location"),
                    ) {
                        Text(stringResource(R.string.nav_use_location))
                    }
                }

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, KanapBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 140.dp)
                        .testTag("navigation_map"),
                ) {
                    NativeStallMap(
                        pins = listOf(MealPin("destination", destination, stringResource(R.string.nav_destination), true)),
                        focus = destination,
                        routePoints = currentRoute?.points.orEmpty(),
                        userFix = gps.fix?.takeIf { gps.usable },
                        followUser = follow && gps.usable,
                    )
                }

                if (arrived) {
                    Dialog(onDismissRequest = onDone) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = KanapCream,
                            border = BorderStroke(1.dp, KanapBorder),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(shape = CircleShape, color = KanapGreenTint) {
                                    AppIcon("check", KanapGreen, Modifier.padding(12.dp).size(26.dp))
                                }
                                Text("You’ve arrived", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = KanapInk)
                                Text(stringResource(R.string.nav_arrived), color = KanapMuted)
                                Button(
                                    onClick = onDone,
                                    shape = RoundedCornerShape(26.dp),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = KanapOrange),
                                ) {
                                    Text("View break plan", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    return@Column
                }

                if (loadRoute == null) {
                    Text(
                        text = stringResource(R.string.nav_setup_needed),
                        color = KanapMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("navigation_setup_needed"),
                    )
                }

                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = KanapOrange,
                        trackColor = KanapPeach,
                    )
                    Text(stringResource(R.string.nav_calculating), fontSize = 12.sp, color = KanapMuted)
                }

                if (error != 0) {
                    Surface(
                        color = KanapAmberTint,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(error),
                            color = KanapAmber,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (currentRoute != null) {
                    val remainingMeters = ceil(currentRoute.distanceMeters * remainingRatio).toInt()
                    val remainingMinutes = max(1, ceil(currentRoute.durationSeconds * remainingRatio / 60).toInt())

                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, KanapBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(KanapPeach, RoundedCornerShape(12.dp)),
                                ) {
                                    AppIcon("walk", KanapOrange, Modifier.size(22.dp))
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (active) R.string.nav_remaining else R.string.nav_route_summary,
                                            remainingMeters,
                                            remainingMinutes,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        color = KanapInk,
                                    )
                                    Text(
                                        text = if (active) "Guidance in progress" else "${currentRoute.steps.size} walking steps",
                                        fontSize = 12.sp,
                                        color = KanapMuted,
                                    )
                                }
                            }

                            HorizontalDivider(color = KanapBorder)

                            if (active && offRouteCount > 0) {
                                Surface(
                                    color = KanapAmberTint,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.nav_off_route),
                                        fontSize = 12.sp,
                                        color = KanapAmber,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            if (active && gps.usable && offRouteCount == 0 && position != null) {
                                Surface(
                                    color = KanapPeach,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = position.step.instruction,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = KanapInk,
                                            modifier = Modifier.testTag("navigation_instruction"),
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.nav_step_distance,
                                                ceil((currentRoute.cumulative[position.step.end] - position.alongMeters).coerceAtLeast(0.0)).toInt(),
                                            ),
                                            fontSize = 12.sp,
                                            color = KanapOrange,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        currentRoute.steps.getOrNull(currentRoute.steps.indexOf(position.step) + 1)?.let { next ->
                                            Text(
                                                text = stringResource(R.string.nav_next_instruction, next.instruction),
                                                fontSize = 12.sp,
                                                color = KanapMuted,
                                            )
                                        }
                                    }
                                }
                            }

                            if (!active) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 156.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    currentRoute.steps.forEachIndexed { i, step ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .background(KanapPeach, CircleShape),
                                            ) {
                                                Text(
                                                    text = (i + 1).toString(),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = KanapOrange,
                                                )
                                            }
                                            Text(
                                                text = step.instruction,
                                                fontSize = 14.sp,
                                                lineHeight = 19.sp,
                                                color = KanapInk,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (i < currentRoute.steps.lastIndex) {
                                            HorizontalDivider(color = KanapBorder)
                                        }
                                    }
                                }
                            }

                            Text(
                                text = currentRoute.attribution.ifBlank { "© openrouteservice · © OpenStreetMap contributors" },
                                fontSize = 11.sp,
                                color = KanapMuted,
                            )
                        }
                    }
                }

                if (active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { follow = !follow },
                            shape = RoundedCornerShape(26.dp),
                            border = BorderStroke(1.dp, KanapOrange),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = KanapOrange),
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        ) {
                            Text(stringResource(if (follow) R.string.nav_explore else R.string.nav_follow))
                        }
                        Button(
                            onClick = { active = false; follow = false },
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = KanapOrange),
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp).testTag("stop_navigation"),
                        ) {
                            Text(stringResource(R.string.nav_stop))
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
                        shape = RoundedCornerShape(26.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KanapOrange,
                            contentColor = Color.White,
                            disabledContainerColor = KanapSubtle,
                            disabledContentColor = KanapMuted,
                        ),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("start_navigation"),
                    ) {
                        Text(
                            text = stringResource(
                                if (currentRoute != null && freshOrigin && !arrived) R.string.nav_start else R.string.nav_get_route,
                            ),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.nav_foreground_notice),
                    color = KanapMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}