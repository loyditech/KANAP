@file:Suppress("DEPRECATION") // Core annotations provide stall and position markers.

package com.example.kanap

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.kanap.ui.theme.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource

// Initial viewport only: not the user's GPS location or a stall coordinate.
private val pilotViewport = StallLocation(13.785, 121.073)
private const val MAP_STYLE = "https://tiles.openfreemap.org/styles/positron"
internal data class MealPin(val mealId: String, val location: StallLocation, val label: String, val selected: Boolean)

internal val canteenEntrance = StallLocation(13.784187811482852, 121.07499871675418)

internal fun pinLabel(point: StallLocation, stalls: Int, price: String): String = when {
    point == canteenEntrance -> "Canteen · $stalls ${if (stalls == 1) "stall" else "stalls"}"
    stalls > 1 -> "$stalls stalls"
    else -> price
}

@Composable
internal fun <T> LocationChoices(
    options: List<T>,
    current: T,
    stallId: (T) -> String,
    stallName: (T) -> String,
    mealLabel: (T) -> String,
    select: (T) -> Unit,
) {
    val stalls = options.distinctBy(stallId)
    if (stalls.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            stalls.forEach { stall ->
                FilterChip(
                    selected = stallId(stall) == stallId(current),
                    onClick = { select(stall) },
                    label = { Text(stallName(stall)) },
                )
            }
        }
    }
    val menu = options.filter { stallId(it) == stallId(current) }
    if (menu.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            menu.forEach { option ->
                FilterChip(
                    selected = option == current,
                    onClick = { select(option) },
                    label = { Text(mealLabel(option)) },
                )
            }
        }
    }
}

@Composable
internal fun MealMapScreen(
    budget: Long,
    area: SearchArea,
    meals: List<MealListing>,
    locations: Map<String, StallLocation>,
    openNow: Boolean,
    withinFive: Boolean,
    onOpenNow: () -> Unit,
    onWithinFive: () -> Unit,
    onArrival: (MealListing) -> Unit,
    onList: () -> Unit,
    onBack: () -> Unit,
    onMeal: (MealListing) -> Unit,
    onSetPin: (MealListing) -> Unit,
    userFix: NavigationFix? = null,
) {
    val firstMeal = meals.firstOrNull() ?: return
    var selectedId by rememberSaveable { mutableStateOf(firstMeal.id) }
    var followUser by remember { mutableStateOf(false) }
    val meal = meals.find { it.id == selectedId } ?: firstMeal
    val location = locations[meal.stallId]
    val groups = meals.filter { it.stallId in locations }.groupBy { locations.getValue(it.stallId) }
    val pins = groups.map { (point, options) ->
        val representative = options.find { it.id == meal.id } ?: options.minBy { it.priceMinor }
        val stalls = options.distinctBy { it.stallId }.size
        MealPin(representative.id, point, pinLabel(point, stalls, pesos(representative.priceMinor)), point == location)
    }

    Scaffold(containerColor = KanapCream) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Header(
                title = stringResource(R.string.results_title, pesos(budget)),
                subtitle = area.shortName,
                onBack = onBack,
            )
            MealViewSwitch(isMap = true) { if (!it) onList() }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToggleChip(stringResource(R.string.open_now), openNow, onOpenNow, "filter_open")
                ToggleChip(stringResource(R.string.five_min_walk), withinFive, onWithinFive, "filter_walk")
            }

            Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, KanapBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 160.dp)
                    .testTag("meal_map"),
            ) {
                Box(Modifier.fillMaxSize()) {
                    NativeStallMap(
                        pins = pins,
                        focus = location,
                        onMealSelected = { selectedId = it; followUser = false },
                        userFix = userFix,
                        followUser = followUser,
                    )
                    if (userFix != null) {
                        Surface(
                            onClick = { followUser = !followUser },
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, KanapBorder),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .testTag("recenter_user"),
                        ) {
                            Text(
                                text = if (followUser) "Following you" else "My location",
                                color = if (followUser) KanapOrange else KanapInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            if (pins.isEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    meals.forEach { option ->
                        FilterChip(
                            selected = option.id == meal.id,
                            onClick = { selectedId = option.id },
                            label = { Text("${pesos(option.priceMinor)} · ${option.name}", fontSize = 11.sp) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }

            Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, KanapBorder),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LocationChoices(
                        options = groups[location].orEmpty(),
                        current = meal,
                        stallId = { it.stallId },
                        stallName = { it.establishment },
                        mealLabel = { "${it.name} · ${pesos(it.priceMinor)}" },
                        select = { selectedId = it.id },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (meal.photoUrl != null) FoodPhoto(meal, Modifier.size(56.dp), compact = true)
                        Column(Modifier.weight(1f)) {
                            Text(meal.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = KanapInk)
                            Text(meal.establishment, fontSize = 12.sp, color = KanapMuted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(pesos(meal.priceMinor), fontWeight = FontWeight.Bold, color = KanapInk, fontSize = 21.sp)
                            Text(
                                stringResource(R.string.money_left, pesos(budget - meal.priceMinor)),
                                color = KanapGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    meal.sampleDistances[area.id]?.let { distance ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon("walk", KanapOrange, Modifier.size(14.dp))
                            Text(
                                stringResource(R.string.walk_distance, walkingMinutes(distance), distance),
                                color = KanapOrange,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Text(
                        stringResource(
                            if (location == null) R.string.pin_missing
                            else if (LocalCatalog.current.isDemo) R.string.pin_saved
                            else R.string.shared_pin,
                        ),
                        color = KanapMuted,
                        fontSize = 11.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onMeal(meal) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.meal_details), fontSize = 12.sp)
                        }
                        if (LocalCatalog.current.isDemo) {
                            OutlinedButton(
                                onClick = { onSetPin(meal) },
                                modifier = Modifier.weight(1f).testTag("set_stall_pin"),
                            ) {
                                Text(
                                    stringResource(if (location == null) R.string.set_pin else R.string.edit_pin),
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    DirectionsButton(location) { onArrival(meal) }
                }
            }
        }
    }
}

// Remembers the last position so the thumb slides when the screen switches between list and map.
private var lastViewWasMap = false

@Composable
internal fun MealViewSwitch(isMap: Boolean, onChange: (Boolean) -> Unit) {
    var shown by remember { mutableStateOf(lastViewWasMap) }
    LaunchedEffect(isMap) { shown = isMap; lastViewWasMap = isMap }
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(250), label = "viewSwitch")

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(KanapSubtle, RoundedCornerShape(28.dp))
            .padding(4.dp),
    ) {
        val segment = maxWidth / 2
        Box(
            Modifier
                .offset(x = segment * progress)
                .width(segment)
                .fillMaxHeight()
                .shadow(2.dp, RoundedCornerShape(24.dp))
                .background(Color.White, RoundedCornerShape(24.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            listOf(false, true).forEach { map ->
                val selected = isMap == map
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .selectable(selected = selected, onClick = { onChange(map) }, role = Role.RadioButton)
                        .testTag(if (map) "view_map" else "view_list"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(if (map) "map" else "list", if (selected) KanapInk else KanapMuted, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(if (map) R.string.map else R.string.list),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) KanapInk else KanapMuted,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DirectionsButton(location: StallLocation?, onArrival: () -> Unit) {
    var open by rememberSaveable(location) { mutableStateOf(false) }
    Button(
        onClick = { open = true },
        enabled = location != null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("walking_directions"),
    ) {
        Text(stringResource(R.string.walking_directions), fontSize = 13.sp)
    }
    if (open && location != null) WalkingNavigationScreen(location, { open = false; onArrival() }) { open = false }
}

@Composable
internal fun StallPinPicker(
    stall: String,
    initial: StallLocation?,
    onDismiss: () -> Unit,
    onSave: (StallLocation) -> Unit,
) {
    var center by remember { mutableStateOf(initial ?: pilotViewport) }
    var ready by remember { mutableStateOf(false) }
    var coordinatesDialog by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(containerColor = KanapCream) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.set_pin_title), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                Text(stall, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.set_pin_description),
                    color = KanapMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Box(Modifier.fillMaxWidth().weight(1f).testTag("pin_picker_map")) {
                    NativeStallMap(
                        pins = emptyList(),
                        focus = initial,
                        onCenter = { point ->
                            if (point != center || !ready) {
                                center = point
                                ready = true
                            }
                        },
                    )
                    Box(
                        Modifier.align(Alignment.Center).size(28.dp).background(KanapOrange, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    }
                }
                Text(center.coordinateText(), color = KanapMuted, fontSize = 12.sp)
                Button(
                    onClick = { onSave(center) },
                    enabled = ready,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save_stall_pin"),
                ) {
                    Text(stringResource(R.string.save_pin))
                }
                OutlinedButton(
                    onClick = { coordinatesDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("enter_coordinates"),
                ) {
                    Text(stringResource(R.string.enter_coordinates))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cancel))
                }
            }
        }
        if (coordinatesDialog) CoordinateEntry(initial, { coordinatesDialog = false }, onSave)
    }
}

@Composable
private fun CoordinateEntry(initial: StallLocation?, onDismiss: () -> Unit, onSave: (StallLocation) -> Unit) {
    var latitude by rememberSaveable { mutableStateOf(initial?.latitude?.toString() ?: "") }
    var longitude by rememberSaveable { mutableStateOf(initial?.longitude?.toString() ?: "") }
    val parsed = parseStallLocation(latitude, longitude)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.enter_coordinates)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.coordinates_hint), fontSize = 12.sp)
                OutlinedTextField(
                    latitude, { latitude = it }, label = { Text(stringResource(R.string.latitude)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.testTag("pin_latitude"),
                )
                OutlinedTextField(
                    longitude, { longitude = it }, label = { Text(stringResource(R.string.longitude)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.testTag("pin_longitude"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(checkNotNull(parsed)) },
                enabled = parsed != null,
                modifier = Modifier.testTag("confirm_coordinates"),
            ) { Text(stringResource(R.string.save_pin)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Owns the native view and annotation callbacks; released with the composition lifecycle. */
private class MapHolder(val view: MapView) {
    var map: MapLibreMap? = null
    var styleReady = false
    var pins: List<MealPin> = emptyList()
    var renderedPins: List<MealPin>? = null
    var routePoints: List<StallLocation> = emptyList()
    var renderedRoute: List<StallLocation>? = null
    var userFix: NavigationFix? = null
    var renderedFix: NavigationFix? = null
    var followUser = false
    var followedFix: NavigationFix? = null
    var focus: StallLocation? = null
    var appliedFocus: StallLocation? = null
    var alive = true
    var onSelect: (String) -> Unit = {}
    var onCenter: (StallLocation) -> Unit = {}
    val markerIds = mutableMapOf<Long, String>()
    private val pinIconCache = mutableMapOf<Pair<String, Boolean>, Icon>()
    private var locationDotIcon: Icon? = null

    private fun getLocationDotIcon(): Icon {
        locationDotIcon?.let { return it }
        val density = view.resources.displayMetrics.density
        val size = (22 * density).toInt().coerceAtLeast(1)
        val dot = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        Canvas(dot).apply {
            drawCircle(size / 2f, size / 2f, size / 2f, paint)
            paint.color = 0xFF2563EB.toInt()
            drawCircle(size / 2f, size / 2f, size / 3f, paint)
        }
        return IconFactory.getInstance(view.context).fromBitmap(dot).also { locationDotIcon = it }
    }

    private fun getPinIcon(label: String, selected: Boolean): Icon {
        val key = label to selected
        pinIconCache[key]?.let { return it }
        val density = view.resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 14 * density
            typeface = Typeface.DEFAULT_BOLD
        }
        val width = (paint.measureText(label) + 24 * density).toInt().coerceAtLeast(1)
        val height = (36 * density).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        paint.color = if (selected) 0xFFC2410C.toInt() else 0xFF25221F.toInt()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 12 * density, 12 * density, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawText(label, 12 * density, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        return IconFactory.getInstance(view.context).fromBitmap(bitmap).also { pinIconCache[key] = it }
    }

    fun render() {
        val map = map ?: return
        if (!alive || !styleReady) return
        val style = map.style ?: return
        val routeChanged = renderedRoute != routePoints
        val pinsChanged = renderedPins != pins
        val fixChanged = renderedFix != userFix

        fun coordinates(points: List<StallLocation>): JSONArray = JSONArray().apply {
            points.forEach { put(JSONArray().put(it.longitude).put(it.latitude)) }
        }

        fun geoJson(type: String, values: JSONArray): String = JSONObject()
            .put("type", "FeatureCollection")
            .put("features", JSONArray().apply {
                if (values.length() > 0) {
                    put(
                        JSONObject()
                            .put("type", "Feature")
                            .put("properties", JSONObject())
                            .put("geometry", JSONObject().put("type", type).put("coordinates", values)),
                    )
                }
            })
            .toString()

        fun source(id: String, data: String) {
            val existing = style.getSourceAs<GeoJsonSource>(id)
            if (existing == null) style.addSource(GeoJsonSource(id, data)) else existing.setGeoJson(data)
        }

        if (fixChanged) {
            val ring = userFix?.let { fix ->
                (0..48).map { index ->
                    val angle = 2 * Math.PI * index / 48
                    StallLocation(
                        (fix.point.latitude + fix.accuracyMeters * kotlin.math.sin(angle) / 111_195).coerceIn(-85.0, 85.0),
                        (fix.point.longitude + fix.accuracyMeters * kotlin.math.cos(angle) /
                                (111_195 * kotlin.math.cos(Math.toRadians(fix.point.latitude)))).coerceIn(-180.0, 180.0),
                    )
                }
            }.orEmpty()
            source("kanap-accuracy", geoJson("Polygon", JSONArray().apply { if (ring.isNotEmpty()) put(coordinates(ring)) }))
            if (style.getLayer("kanap-accuracy-fill") == null) {
                style.addLayer(
                    FillLayer("kanap-accuracy-fill", "kanap-accuracy")
                        .withProperties(fillColor(0xFF2563EB.toInt()), fillOpacity(0.15f)),
                )
            }
        }

        if (routeChanged) {
            source("kanap-walking-route", geoJson("LineString", coordinates(routePoints)))
            if (style.getLayer("kanap-route-line") == null) {
                style.addLayer(
                    LineLayer("kanap-route-line", "kanap-walking-route")
                        .withProperties(lineColor(0xFFC2410C.toInt()), lineWidth(6f), lineCap("round"), lineJoin("round")),
                )
            }
        }

        if (pinsChanged || fixChanged) {
            map.clear()
            markerIds.clear()
            userFix?.let { fix ->
                map.addMarker(
                    MarkerOptions()
                        .position(LatLng(fix.point.latitude, fix.point.longitude))
                        .icon(getLocationDotIcon())
                        .title("Your location"),
                )
            }
            pins.forEach { pin ->
                val marker = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(pin.location.latitude, pin.location.longitude))
                        .icon(getPinIcon(pin.label, pin.selected))
                        .title(pin.label),
                )
                markerIds[marker.id] = pin.mealId
            }
            renderedPins = pins.toList()
            renderedRoute = routePoints.toList()
            renderedFix = userFix
        } else if (routeChanged) {
            renderedRoute = routePoints.toList()
        }

        if (!followUser) followedFix = null
        val following = userFix?.takeIf { followUser && (it != followedFix || routeChanged) }
        when {
            following != null -> {
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(following.point.latitude, following.point.longitude), 17.0))
                followedFix = following
                appliedFocus = focus
            }
            routeChanged && routePoints.size >= 2 -> {
                map.moveCamera(
                    CameraUpdateFactory.newLatLngBounds(
                        LatLngBounds.Builder().includes(routePoints.map { LatLng(it.latitude, it.longitude) }).build(),
                        60,
                    ),
                )
                appliedFocus = focus
            }
            focus != null && focus != appliedFocus -> focus?.let {
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 16.5))
                appliedFocus = it
            }
        }
    }
}

@Composable
internal fun NativeStallMap(
    pins: List<MealPin>,
    focus: StallLocation?,
    onMealSelected: (String) -> Unit = {},
    onCenter: (StallLocation) -> Unit = {},
    routePoints: List<StallLocation> = emptyList(),
    userFix: NavigationFix? = null,
    followUser: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(attempt) {
        delay(20_000)
        if (loading) {
            loading = false
            error = true
        }
    }

    val mapDescription = stringResource(R.string.map_accessibility)
    val holder = remember(context, attempt) {
        MapLibre.getInstance(context)
        val options = MapLibreMapOptions.createFromAttributes(context, null)
            .textureMode(true)
            .camera(
                CameraPosition.Builder()
                    .target(LatLng((focus ?: pilotViewport).latitude, (focus ?: pilotViewport).longitude))
                    .zoom(15.5)
                    .build(),
            )
        MapHolder(MapView(context, options).also { it.onCreate(null) })
    }

    DisposableEffect(holder, lifecycle) {
        var started = false
        var resumed = false
        fun sync() {
            if (!holder.alive) return
            val state = lifecycle.currentState
            if (!state.isAtLeast(Lifecycle.State.RESUMED) && resumed) {
                holder.view.onPause()
                resumed = false
            }
            if (!state.isAtLeast(Lifecycle.State.STARTED) && started) {
                holder.view.onStop()
                started = false
            }
            if (state.isAtLeast(Lifecycle.State.STARTED) && !started) {
                holder.view.onStart()
                started = true
            }
            if (state.isAtLeast(Lifecycle.State.RESUMED) && !resumed) {
                holder.view.onResume()
                resumed = true
            }
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        val memory = object : ComponentCallbacks {
            override fun onConfigurationChanged(config: Configuration) = Unit
            override fun onLowMemory() {
                if (holder.alive) holder.view.onLowMemory()
            }
        }
        context.registerComponentCallbacks(memory)
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterComponentCallbacks(memory)
            holder.alive = false
            if (resumed) holder.view.onPause()
            if (started) holder.view.onStop()
            holder.view.onDestroy()
        }
    }

    Box(Modifier.fillMaxSize()) {
        key(holder) {
            AndroidView(
                factory = {
                    holder.view.apply {
                        addOnDidFailLoadingMapListener {
                            if (holder.alive) {
                                error = true
                                loading = false
                            }
                        }
                        getMapAsync { map ->
                            if (!holder.alive) return@getMapAsync
                            holder.map = map
                            map.setOnMarkerClickListener { marker ->
                                holder.markerIds[marker.id]?.let(holder.onSelect)
                                true
                            }
                            map.addOnCameraIdleListener {
                                if (holder.alive) {
                                    map.cameraPosition.target?.let { target ->
                                        parseStallLocation(target.latitude.toString(), target.longitude.toString())
                                            ?.let(holder.onCenter)
                                    }
                                }
                            }
                            map.setStyle(Style.Builder().fromUri(MAP_STYLE)) {
                                if (holder.alive) {
                                    error = false
                                    loading = false
                                    holder.styleReady = true
                                    holder.render()
                                }
                            }
                        }
                    }
                },
                update = {
                    holder.pins = pins
                    holder.focus = focus
                    holder.routePoints = routePoints
                    holder.userFix = userFix
                    holder.followUser = followUser
                    holder.onSelect = onMealSelected
                    holder.onCenter = onCenter
                    holder.render()
                },
                modifier = Modifier.fillMaxSize().semantics { contentDescription = mapDescription },
            )
        }
        if (loading || error) {
            Surface(
                Modifier.align(Alignment.TopCenter).padding(8.dp),
                color = Color.White,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(if (error) R.string.map_load_failed else R.string.map_loading),
                        fontSize = 12.sp,
                    )
                    if (error) {
                        TextButton(onClick = { error = false; loading = true; attempt++ }) {
                            Text(stringResource(R.string.retry_map))
                        }
                    }
                }
            }
        }
    }
}