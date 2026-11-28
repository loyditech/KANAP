package com.example.kanap

import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.example.kanap.ui.theme.*
import java.math.BigDecimal
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Price status pill (Verified / Community-reported / Needs updating). */
@Composable
private fun StatusBadge(status: String, teamChecked: Boolean) {
    val (bg, fg) = when (status) {
        "verified" -> KanapGreenTint to KanapGreen
        "community_reported" -> KanapBlueTint to KanapBlue
        else -> KanapAmberTint to KanapAmber
    }
    Surface(color = bg, shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon(if (teamChecked) "check" else "people", fg, Modifier.size(14.dp))
            Text(stringResource(when (status) { "verified" -> R.string.verified
                "community_reported" -> R.string.community_reported; else -> R.string.needs_updating }),
                color = fg, fontSize = 12.sp)
        }
    }
}

/** Icon + muted label + content, used inside the meal details card. */
@Composable
private fun DetailRow(icon: String, label: String, content: @Composable ColumnScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(icon, KanapOrange, Modifier.padding(top = 2.dp).size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = KanapMuted, fontSize = 12.sp)
            content()
        }
    }
}
private class PlanStep(val time: Int, val title: String, val detail: String)

@Composable
private fun PlanBanner(title: String, subtitle: String?, ok: Boolean) {
    val fg = if (ok) KanapGreen else KanapAmber
    Surface(color = if (ok) KanapGreenTint else KanapAmberTint, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon("check", fg, Modifier.size(24.dp))
            Column {
                Text(title, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (subtitle != null) Text(subtitle, color = fg, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PlanTimeline(steps: List<PlanStep>) {
    Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            steps.forEachIndexed { index, step ->
                val last = index == steps.lastIndex
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(clockLabel(step.time), color = KanapOrange, fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp, modifier = Modifier.width(68.dp))
                    Box(Modifier.width(12.dp).fillMaxHeight()) {
                        if (!last) Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(2.dp)
                            .fillMaxHeight().background(KanapBorder))
                        Box(Modifier.align(Alignment.TopCenter).padding(top = 3.dp).size(10.dp)
                            .background(KanapOrange, CircleShape))
                    }
                    Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 18.dp)) {
                        Text(step.title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(step.detail, color = KanapMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Overrides keep previews and UI tests independent of preferences and the wall clock. */
@Composable
fun KanapApp(startWithOnboarding: Boolean? = null, clockMinutes: Int? = null, collected: Boolean = false) {
    val environment = LocalCatalog.current
    val sourceCatalog = environment.meals
    val (gps, requestGps) = rememberNavigationLocation()
    var useGps by rememberSaveable { mutableStateOf(false) }
    var draftGps by rememberSaveable { mutableStateOf(false) }

    // Dual-edge debounce on gps.usable so borderline ticks don't rapidly flip currentFix / waitingForLocation.
    val rawUsable = gps.usable
    var stableUsable by remember { mutableStateOf(rawUsable) }
    LaunchedEffect(rawUsable, gps.enabled, gps.foreground, gps.permitted) {
        if (!gps.foreground || !gps.enabled || !gps.permitted) {
            stableUsable = false
            return@LaunchedEffect
        }
        if (rawUsable == stableUsable) return@LaunchedEffect
        delay(2_500L)
        if (gps.usable == rawUsable) {
            stableUsable = rawUsable
        }
    }

    val currentFix = if (stableUsable) gps.fix else null
    val fallbackFix = if (gps.enabled && gps.permitted) gps.fix else null
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("kanap_local", 0) }
    var screen by rememberSaveable { mutableStateOf(
        if (startWithOnboarding ?: !preferences.getBoolean("intro_seen", false)) "intro" else "home") }
    var budgetText by rememberSaveable { mutableStateOf("100") }
    var activeBudget by rememberSaveable { mutableLongStateOf(10000L) }
    var hasError by rememberSaveable { mutableStateOf(false) }
    var areaId by rememberSaveable { mutableStateOf("campus") }
    var draftAreaId by rememberSaveable { mutableStateOf("campus") }
    var duration by rememberSaveable { mutableIntStateOf(30) } // 0 = Any, -1 = deadline
    var deadline by rememberSaveable { mutableIntStateOf(13 * 60) }
    var activeDuration by rememberSaveable { mutableIntStateOf(30) }
    var activeDeadline by rememberSaveable { mutableIntStateOf(13 * 60) }
    var sortName by rememberSaveable { mutableStateOf(MealSort.CHEAPEST.name) }
    var showTimeSheet by rememberSaveable { mutableStateOf(false) }
    var arrivalPlan by rememberSaveable { mutableStateOf(false) }
    var selectedMealId by rememberSaveable { mutableStateOf<String?>(null) }
    var mapViewSelected by rememberSaveable { mutableStateOf(false) }
    var pinEditorMealId by rememberSaveable { mutableStateOf<String?>(null) }
    var pinRevision by remember { mutableIntStateOf(0) }
    val locations = remember(pinRevision, sourceCatalog, environment.isDemo) {
        sourceCatalog.map { it.stallId }.distinct().mapNotNull { stall ->
            val raw = if (environment.isDemo) preferences.getString("stall_pin_$stall", null)?.split(',') else null
            val point = raw?.takeIf { it.size == 2 }?.let { parseStallLocation(it[0], it[1]) }
                ?: sourceCatalog.first { it.stallId == stall }.location
            point?.let { stall to it }
        }.toMap()
    }
    val catalog = if (useGps) currentFix?.let { fix ->
        mealsFromLocation(sourceCatalog, fix.point, locations)
    } ?: emptyList() else sourceCatalog
    val locationLabel = if (!useGps) null else if (currentFix != null)
        "Current location · ±${currentFix.accuracyMeters.toInt()} m" else "Waiting for a precise location"
    var now by remember { mutableIntStateOf(clockMinutes ?: manilaMinute()) }
    LaunchedEffect(clockMinutes) {
        if (clockMinutes != null) now = clockMinutes else while (true) {
            now = manilaMinute()
            delay(30_000)
        }
    }
    val focus = LocalFocusManager.current
    val area = if (useGps) SearchArea("gps", "Current location", "Your location") else if (collected) SearchArea("campus", "All Alangilan stalls", "Alangilan") else searchAreas.first { it.id == areaId }
    val sort = MealSort.valueOf(sortName)
    val available = when (activeDuration) {
        0 -> null
        -1 -> minutesUntilDeadline(now, activeDeadline).takeIf { it <= 240 } ?: 0
        else -> activeDuration
    }
    val meals = searchMeals(catalog, activeBudget, area.id, sort, now, available, false, false)
    fun completeIntro() {
        preferences.edit { putBoolean("intro_seen", true) }
        screen = "home"
    }
    fun search() {
        val parsed = parseBudget(budgetText)
        hasError = parsed == null
        if (parsed != null) {
            activeBudget = parsed
            activeDuration = duration
            activeDeadline = deadline
            focus.clearFocus()
            screen = "results"
        }
    }
    BackHandler(screen != "home" && !showTimeSheet && selectedMealId == null && pinEditorMealId == null) { screen = "home" }
    when (screen) {
        "intro" -> HowItWorks(::completeIntro)
        "home" -> BudgetHome(budgetText, hasError, area, duration, deadline,
            { budgetText = it; hasError = false }, ::search,
            { draftAreaId = areaId; draftGps = useGps; focus.clearFocus(); screen = "area" },
            { duration = it }, { focus.clearFocus(); showTimeSheet = true }, locationLabel, collected)
        "area" -> AreaChooser(if (draftGps) "gps" else draftAreaId,
            { draftAreaId = it; draftGps = false }, { screen = "home" },
            { areaId = draftAreaId; useGps = draftGps; screen = "home" }, gps,
            { draftGps = true; if (!gps.precise) requestGps() }, collected)
        else -> if (collected) CollectedMealResults(activeBudget, if (useGps) (currentFix ?: fallbackFix)?.point else null, available, now) { screen = "home" } else MealResults(activeBudget, area, meals, sort, available, now,
            { sortName = it.name },
            { screen = "home" }, { selectedMealId = it.id },
            { budgetText = "50"; activeBudget = 5000 },
            { activeDuration = 0; duration = 0 },
            mapViewSelected, { mapViewSelected = it }, locations, { pinEditorMealId = it.id }, if (useGps) (currentFix ?: fallbackFix) else null, useGps && currentFix == null, { arrivalPlan = true; selectedMealId = it.id })
    }
    if (showTimeSheet) CustomTimeSheet(duration, deadline, now,
        onDismiss = { showTimeSheet = false },
        onConfirm = { minutes, backBy -> duration = minutes; deadline = backBy; showTimeSheet = false })
    selectedMealId?.let { id -> catalog.find { it.id == id }?.let { meal ->
        MealDetails(
            meal = meal,
            areaId = area.id,
            now = now,
            available = available,
            budget = activeBudget,
            location = locations[meal.stallId],
            userFix = currentFix ?: fallbackFix,
            onSetPin = { selectedMealId = null; pinEditorMealId = meal.id },
            startInPlan = arrivalPlan,
            onFinish = { selectedMealId = null; arrivalPlan = false; screen = "home" },
            onDismiss = { selectedMealId = null; arrivalPlan = false },
        )
    } }
    pinEditorMealId?.let { id -> catalog.find { it.id == id }?.let { meal ->
        StallPinPicker(meal.establishment, locations[meal.stallId], { pinEditorMealId = null }) { point ->
            preferences.edit { putString("stall_pin_${meal.stallId}", point.coordinateText()) }
            pinRevision++
            pinEditorMealId = null
        }
    } }
}

private fun manilaMinute(): Int = Calendar.getInstance(TimeZone.getTimeZone("Asia/Manila")).let {
    it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
}

@Composable
private fun Page(
    header: @Composable () -> Unit,
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(modifier = Modifier.fillMaxSize().imePadding(), containerColor = KanapCream) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = footer)
        }
    }
}

@Composable
private fun HowItWorks(onContinue: () -> Unit) {
    Page(header = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onContinue, modifier = Modifier.testTag("skip_intro")) { Text(stringResource(R.string.skip)) }
        }
    },
        footer={PrimaryAction(stringResource(R.string.get_started), onContinue, "get_started") }) {
        Text(stringResource(R.string.intro_title), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.intro_description), color = KanapMuted, fontSize = 14.sp, lineHeight = 21.sp)
        val titles = listOf(R.string.intro_step_one, R.string.intro_step_two, R.string.intro_step_three)
        val descriptions = listOf(R.string.intro_body_one, R.string.intro_body_two, R.string.intro_body_three)
        listOf("budget", "list", "pin").forEachIndexed { index, icon ->
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(KanapPeach, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        AppIcon(icon, KanapOrange, Modifier.size(24.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(stringResource(R.string.step_number, index + 1), color = KanapOrange, fontSize = 11.sp)
                        Text(stringResource(titles[index]), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(descriptions[index]), fontSize = 12.sp, lineHeight = 18.sp, color = KanapMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepLabel(number: Int, label: String, optional: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(22.dp).background(KanapOrange, CircleShape), contentAlignment = Alignment.Center) {
            Text(number.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (optional) Text(stringResource(R.string.optional), fontSize = 11.sp, color = KanapMuted)
    }
}

/** Plain pill used for budget and time choices (no check mark, as in the design). */
@Composable
private fun Choice(label: String, chosen: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp),
        color = if (chosen) KanapOrange else Color.White, contentColor = if (chosen) Color.White else KanapInk,
        border = if (chosen) null else BorderStroke(1.dp, KanapBorder),
        modifier = modifier.heightIn(min = 48.dp).semantics { selected = chosen; role = Role.RadioButton }) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(label, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

/** Track with a white thumb that slides to the selected option (same look as List / Map). */
@Composable
private fun SlidingToggle(
    options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, tags: List<String>,
    modifier: Modifier = Modifier,
) {
    val position by animateFloatAsState(selectedIndex.toFloat(), tween(250), label = "slidingToggle")
    BoxWithConstraints(modifier.fillMaxWidth().height(56.dp)
        .background(KanapSubtle, RoundedCornerShape(28.dp)).padding(4.dp)) {
        val segment = maxWidth / options.size
        Box(Modifier.offset(x = segment * position).width(segment).fillMaxHeight()
            .shadow(2.dp, RoundedCornerShape(24.dp)).background(Color.White, RoundedCornerShape(24.dp)))
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp))
                    .selectable(selected = selected, onClick = { onSelect(index) }, role = Role.RadioButton)
                    .testTag(tags[index]), contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = if (selected) KanapInk else KanapMuted)
                }
            }
        }
    }
}

/** Pill with a check mark when selected. Used for the sort row and the filter chips. */
@Composable
private fun CheckChip(
    label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    horizontalPadding: Dp = 8.dp,
) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(24.dp),
        color = if (selected) KanapOrange else Color.White,
        contentColor = if (selected) Color.White else KanapInk,
        border = if (selected) null else BorderStroke(1.dp, KanapBorder),
        modifier = modifier.heightIn(min = 48.dp).semantics { this.selected = selected; role = Role.RadioButton },
    ) {
        Row(Modifier.padding(horizontal = horizontalPadding), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (selected) { AppIcon("check", Color.White, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
            Text(label, fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MealSortRow(sort: MealSort, onSort: (MealSort) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MealSort.entries.forEach { item ->
            CheckChip(stringResource(when (item) { MealSort.CHEAPEST -> R.string.cheapest
                MealSort.NEAREST -> R.string.nearest; MealSort.BEST_FIT -> R.string.best_fit }),
                sort == item, { onSort(item) }, Modifier.weight(1f).testTag("sort_${item.name}"))
        }
    }
}

@Composable
private fun <T : Any> MealChoices(
    options: List<T>, stall: (T) -> String, name: (T) -> String,
    price: (T) -> String, onOpen: (T) -> Unit, card: @Composable (T) -> Unit,
) {
    if (options.isEmpty()) return
    var picked by remember(options) { mutableStateOf<T?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().background(KanapPeach, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val currentPick = picked
        if (currentPick == null) {
            PrimaryAction("Pick for me", {
                picked = options.randomOrNull()
            }, "pick_meal")
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Your pick",
                    color = KanapOrange,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
                Text(
                    "Clear",
                    color = KanapMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { picked = null },
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                FoodIcon(name(currentPick), stall(currentPick), Modifier.size(44.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name(currentPick), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = KanapInk)
                    Text(stall(currentPick), fontSize = 13.sp, color = KanapMuted)
                }
                Text(
                    price(currentPick),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = KanapOrange,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onOpen(currentPick) },
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, KanapOrange),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = KanapOrange),
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                ) {
                    Text("View details", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Button(
                    onClick = {
                        picked = options.filter { it != picked }.randomOrNull() ?: options.first()
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = KanapOrange, contentColor = Color.White),
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp).testTag("pick_meal"),
                ) {
                    Text("Pick again", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
    options.groupBy(stall).forEach { (vendor, menu) ->
        Text(vendor, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp))
        menu.take(if (expanded == vendor) menu.size else 3).forEach { card(it) }
        if (menu.size > 3) TextButton(onClick = { expanded = if (expanded == vendor) null else vendor }) {
            Text(if (expanded == vendor) "Show less" else "View all ${menu.size} meals")
        }
    }
}
private data class SurveyItem(val stall: String, val name: String, val price: Long, val status: String = "verified", val checked: Boolean = true, val checkedDate: String? = null)

/** Price, money left, quantity stepper and total in one organised card. */
@Composable
private fun PriceQuantityCard(unitPrice: Long, quantity: Int, budget: Long, onQuantity: (Int) -> Unit) {
    val total = unitPrice * quantity
    val canAdd = unitPrice <= budget - total
    val maxAffordable = if (unitPrice > 0) (budget / unitPrice).coerceAtLeast(1) else 1
    Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("Price each", color = KanapMuted, fontSize = 12.sp)
                    Text(pesos(unitPrice), fontWeight = FontWeight.ExtraBold, fontSize = 28.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("From your ${pesos(budget)}", color = KanapMuted, fontSize = 12.sp)
                    Text("${pesos(budget - total)} left", color = KanapGreen,
                        fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            }
            HorizontalDivider(color = KanapBorder)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Quantity", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Up to $maxAffordable within your budget", color = KanapMuted, fontSize = 11.sp)
                }
                StepperButton("−", "Decrease quantity", quantity > 1) { onQuantity(quantity - 1) }
                Text(quantity.toString(), Modifier.width(44.dp), textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold, fontSize = 20.sp)
                StepperButton("+", "Increase quantity", canAdd) { onQuantity(quantity + 1) }
            }
            Surface(color = KanapPeach) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Total", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(pesos(total), color = KanapOrange, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                }
            }
        }
    }
}

@Composable
private fun StepperButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (enabled) KanapPeach else KanapSubtle,
        contentColor = if (enabled) KanapOrange else KanapMuted,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description }) {
        Box(contentAlignment = Alignment.Center) { Text(symbol, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
    }
}

/** Chip for the map card. primary = item chip (solid orange), otherwise stall chip (peach). */
@Composable
private fun MapChip(
    label: String,
    price: String?,
    chosen: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val container = when {
        chosen && primary -> KanapOrange
        chosen -> KanapPeach
        else -> Color.White
    }
    val content = when {
        chosen && primary -> Color.White
        chosen -> KanapOrange
        else -> KanapInk
    }
    val border = when {
        chosen && primary -> null
        chosen -> BorderStroke(1.dp, KanapOrange)
        else -> BorderStroke(1.dp, KanapBorder)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = container,
        contentColor = content,
        border = border,
        modifier = Modifier.semantics {
            this.selected = chosen
            role = Role.RadioButton
        },
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (chosen) AppIcon("check", content, Modifier.size(16.dp))
            Text(label, fontSize = 13.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
            if (price != null) Text(price, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun ChipRow(selectedIndex: Int, count: Int, chip: @Composable (Int) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0) state.animateScrollToItem(selectedIndex)
    }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(end = 12.dp),
    ) {
        items(count) { chip(it) }
    }
}

/** Stall row (secondary) + item row (primary) for the stalls at the selected map pin. */
@Composable
private fun MapChoiceRows(
    options: List<SurveyItem>,
    selected: SurveyItem,
    priceOf: (SurveyItem) -> String,
    onSelect: (SurveyItem) -> Unit,
) {
    val stalls = options.map { it.stall }.distinct()
    val items = options.filter { it.stall == selected.stall }
    ChipRow(stalls.indexOf(selected.stall), stalls.size) { i ->
        val stall = stalls[i]
        MapChip(
            label = stall,
            price = null,
            chosen = stall == selected.stall,
            primary = false,
            onClick = { onSelect(options.first { it.stall == stall }) },
        )
    }
    ChipRow(items.indexOf(selected), items.size) { i ->
        val item = items[i]
        MapChip(
            label = item.name,
            price = priceOf(item),
            chosen = item == selected,
            primary = true,
            onClick = { onSelect(item) },
        )
    }
}

/** Bottom card that collapses to a slim summary on swipe down, expands on swipe up or tap. */
@Composable
private fun CollapsibleSheet(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    peek: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var drag by remember { mutableFloatStateOf(0f) }
    Surface(
        color = Color.White,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        modifier = Modifier.pointerInput(expanded) {
            detectVerticalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    if (drag > 40f) onExpandedChange(false) else if (drag < -40f) onExpandedChange(true)
                },
                onVerticalDrag = { _, amount -> drag += amount },
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth().animateContentSize().padding(horizontal = 12.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val handleLabel = if (expanded) "Collapse card" else "Expand card"
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .heightIn(min = 28.dp)
                    .widthIn(min = 72.dp)
                    .clickable { onExpandedChange(!expanded) }
                    .semantics { contentDescription = handleLabel },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp, 4.dp).background(KanapBorder, CircleShape))
            }
            if (expanded) content()
            else Box(Modifier.fillMaxWidth().clickable { onExpandedChange(true) }) { peek() }
        }
    }
}

@Composable
private fun CollectedMealResults(budget: Long, origin: StallLocation?, available: Int?, now: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val catalog = LocalCatalog.current
    val live = catalog.meals.takeIf { !catalog.isDemo && it.isNotEmpty() }
    val items = if (live != null) remember(live) { live.map { SurveyItem(it.establishment, it.name, it.priceMinor, it.priceStatus, it.teamChecked, it.lastCheckedDate) } } else remember(context) {
        val data = context.assets.open("survey_menu.json").bufferedReader().use { org.json.JSONArray(it.readText()) }
        List(data.length()) { index ->
            val row = data.getJSONObject(index)
            SurveyItem(row.getString("stall"), row.getString("item"), row.getLong("centavos"))
        }.sortedBy { it.price }
    }
    val stallHours = if (live != null) remember(live) { live.filter { it.opensAt >= 0 && it.closesAt >= 0 }.associate { it.establishment to "${clockLabel(it.opensAt)} – ${clockLabel(it.closesAt)}" } } else remember(context) {
        val json = context.assets.open("stall_hours.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
        json.keys().asSequence().associateWith { name ->
            val hours = json.getJSONArray(name)
            "${clockLabel(hours.getInt(0))} – ${clockLabel(hours.getInt(1))}"
        }
    }
    val pins = if (live != null) remember(live) { live.mapNotNull { meal -> meal.location?.let { meal.establishment to it } }.toMap() } else remember(context) {
        val json = context.assets.open("stall_locations.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
        json.keys().asSequence().associateWith { name ->
            val point = json.getJSONArray(name)
            StallLocation(point.getDouble(0), point.getDouble(1))
        }
    }
    var navigating by rememberSaveable { mutableStateOf<String?>(null) }
    val matches = items.filter {
        val distance = origin?.let { start -> pins[it.stall]?.let { end -> metersBetween(start, end) } }
        it.price <= budget && (distance == null || (distance <= 1000 &&
                (available == null || walkingMinutes(distance.toInt()) * 2 + 15 <= available)))
    }
    var map by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(MealSort.CHEAPEST) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val quantities = rememberSaveable { mutableStateOf(android.os.Bundle()) }
    fun key(food: SurveyItem) = food.stall + "|" + food.name
    fun count(food: SurveyItem) = quantities.value.getInt(key(food), 1)
    fun distance(food: SurveyItem) = origin?.let { start -> pins[food.stall]?.let { metersBetween(start, it) } }
    val ordered = when (sort) {
        MealSort.CHEAPEST -> matches.sortedBy { it.price * count(it) }
        MealSort.BEST_FIT -> matches.sortedByDescending { it.price * count(it) }
        MealSort.NEAREST -> matches.sortedBy { distance(it) ?: Double.POSITIVE_INFINITY }
    }
    var highlighted by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetOpen by rememberSaveable { mutableStateOf(true) }
    val detail = items.find { key(it) == selected }
    var atStall by rememberSaveable(selected) { mutableStateOf(false) }
    var plan by rememberSaveable(selected) { mutableStateOf(false) }
    fun backFromDetail() { if (atStall) onBack() else if (plan) plan = false else selected = null }
    BackHandler(detail != null && navigating == null) { backFromDetail() }
    var deadline by rememberSaveable(selected) { mutableStateOf<Long?>(null) }
    var actualArrival by rememberSaveable(selected) { mutableStateOf<Long?>(null) }
    var outbound by rememberSaveable(selected) { mutableStateOf<Int?>(null) }
    if (detail != null) {
        val quantity = count(detail)
        val total = detail.price * quantity
        val meters = distance(detail)?.toInt()
        var manualWalk by rememberSaveable(selected) { mutableStateOf("") }
        val walk = meters?.let { walkingMinutes(it) } ?: manualWalk.toIntOrNull()?.takeIf { it in 1..120 }
        LaunchedEffect(selected) { if (deadline == null) deadline = available?.let { System.currentTimeMillis() + it * 60000L } }
        Page(header = { Header(if (plan) "Your break plan" else "Meal details",
            if (plan) "${detail.name} · ${detail.stall}" else detail.stall, ::backFromDetail) },
            footer = {
                if (atStall) PrimaryAction("Done", { cancelReturnReminder(context); onBack() }, "finish_break")
                else if (detail.stall in pins) PrimaryAction("Walking directions", { outbound = walk; navigating = detail.stall }, "directions")
                if (!plan) OutlinedButton(onClick = { plan = true }, modifier = Modifier.fillMaxWidth().testTag("plan_break")) { Text("Plan my break") }
            }) {
            if (atStall) {
                val timestamp = actualArrival ?: System.currentTimeMillis()
                val local = Calendar.getInstance(TimeZone.getTimeZone("Asia/Manila")).apply { timeInMillis = timestamp }
                val minute = local.get(Calendar.HOUR_OF_DAY) * 60 + local.get(Calendar.MINUTE)
                val eatMinutes = returnReminderTime(deadline, outbound)?.let { ((it - timestamp) / 60000L).coerceIn(0L, 15L).toInt() } ?: 15
                ArrivedBreakPlan(detail.name, pesos(total), minute, outbound, eatMinutes)
                ReturnReminder(deadline, outbound)
                return@Page
            }
            if (plan) {
                val presetWalks = listOf(2, 5, 10, 15)
                var customWalkMode by rememberSaveable(selected) { mutableStateOf(false) }

                if (meters == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Estimated walk each way", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val selectedPreset = if (!customWalkMode) manualWalk.toIntOrNull()?.takeIf { it in presetWalks } else null
                            presetWalks.forEach { preset ->
                                Choice(
                                    label = "${preset}m",
                                    chosen = selectedPreset == preset,
                                    onClick = {
                                        customWalkMode = false
                                        manualWalk = preset.toString()
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Choice(
                                label = "Custom",
                                chosen = customWalkMode || (manualWalk.isNotEmpty() && selectedPreset == null),
                                onClick = { customWalkMode = true },
                                modifier = Modifier.weight(1.2f),
                            )
                        }
                        if (customWalkMode || (manualWalk.isNotEmpty() && manualWalk.toIntOrNull() !in presetWalks)) {
                            OutlinedTextField(
                                value = manualWalk,
                                onValueChange = { manualWalk = it.filter(Char::isDigit).take(3) },
                                label = { Text("Walk each way (1–120 min)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (walk != null) {
                    ReturnReminder(deadline, walk)
                    val trip = 2 * walk + 15
                    PlanBanner(
                        when {
                            available == null -> "$trip min round trip"
                            trip <= available -> "Fits your $available min break"
                            else -> "Over your break by ${trip - available} min"
                        },
                        "Estimated return · ${clockLabel(now + trip)}",
                        available == null || trip <= available,
                    )
                    Text(
                        "~$walk min walk each way + 15 min order & eat = $trip min total",
                        color = KanapMuted,
                        fontSize = 12.sp,
                    )
                    PlanTimeline(
                        listOf(
                            PlanStep(now, "Leave now", "~$walk min walk"),
                            PlanStep(now + walk, "Arrive at ${detail.stall}", detail.name),
                            PlanStep(now + walk, "Order and eat", "$quantity × ${pesos(detail.price)} · ${pesos(total)} total"),
                            PlanStep(now + walk + 15, "Walk back", "~$walk min walk"),
                            PlanStep(
                                now + trip,
                                "Back where you started",
                                available?.let { "Break ends at ${clockLabel(now + it)}" } ?: "Estimated return",
                            ),
                        ),
                    )
                    Text(
                        "Includes 15 minutes to order and eat. " +
                                (stallHours[detail.stall]?.let { "Stall hours: $it." } ?: "Opening hours are unconfirmed."),
                        color = KanapMuted,
                        fontSize = 12.sp,
                    )
                } else {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, KanapBorder),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Preview your return time", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "Pick a walking time above to see when to leave, order, and head back. Every plan includes ~15 minutes to order and eat.",
                                color = KanapMuted,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                            stallHours[detail.stall]?.let { hours ->
                                Text("Stall hours: $hours", color = KanapMuted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                return@Page
            }
            FoodIcon(detail.name, detail.stall, Modifier.size(64.dp))
                        Text(detail.name, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            PriceQuantityCard(detail.price, quantity, budget) { n ->
                quantities.value = android.os.Bundle(quantities.value).apply { putInt(key(detail), n) }
            }
            StatusBadge(detail.status, detail.checked)
            Text(detail.checkedDate?.let { "Price checked · $it" } ?: "Price check date unavailable", color = KanapMuted, fontSize = 13.sp)
            Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow("pin", "Location") { Text(if (pins[detail.stall] == canteenEntrance) "Alangilan campus canteen" else pins[detail.stall]?.let { stallPlace(detail.stall) } ?: "Stall pin pending") }
                    HorizontalDivider()
                    DetailRow("clock", "Hours today") { Text(stallHours[detail.stall] ?: "Hours not yet confirmed") }
                    HorizontalDivider()
                    DetailRow("walk", "Getting there") { Text(if (meters != null) "~$walk min walk · $meters m (estimate)" else if (detail.stall in pins) "Use your current location to estimate the walk" else "Awaiting a stall pin") }
                }
            }
        }
    } else if (map) {
        val food = ordered.find { key(it) == highlighted } ?: ordered.firstOrNull { it.stall in pins } ?: ordered.firstOrNull()
        val groups = ordered.filter { it.stall in pins }.groupBy { pins.getValue(it.stall) }
        val markers = groups.map { (point, options) ->
            val activeStall = options.find { it == food }?.stall
            val entry = options.filter { activeStall == null || it.stall == activeStall }.minBy { it.price * count(it) }
            MealPin(key(entry), point, pesos(entry.price * count(entry)),
                food?.let { pins[it.stall] } == point)
        }
        Scaffold(containerColor = KanapCream) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    NativeStallMap(
                        markers,
                        food?.let { pins[it.stall] } ?: origin,
                        onMealSelected = { highlighted = it; sheetOpen = true },
                    )
                    Surface(
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                        onClick = onBack,
                        color = Color.White,
                        shape = CircleShape,
                    ) { Text("←", Modifier.padding(12.dp)) }
                    Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(180.dp)) {
                        MealViewSwitch(true) { map = it }
                    }
                }
                CollapsibleSheet(
                    expanded = sheetOpen,
                    onExpandedChange = { sheetOpen = it },
                    peek = {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(food?.name ?: "No meals within this budget", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (food != null) Text(food.stall, color = KanapMuted, fontSize = 12.sp)
                            }
                            if (food != null) {
                                Text(pesos(food.price * count(food)), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            }
                        }
                    },
                ) {
                    if (food != null) {
                        MapChoiceRows(
                            options = groups[pins[food.stall]].orEmpty(),
                            selected = food,
                            priceOf = { pesos(it.price * count(it)) },
                            onSelect = { highlighted = key(it) },
                        )
                        Row {
                            FoodIcon(food.name, food.stall, Modifier.size(36.dp))
                        Text(food.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(pesos(food.price * count(food)), fontWeight = FontWeight.Bold)
                        }
                        Row {
                            Text(food.stall, Modifier.weight(1f), color = KanapMuted, fontSize = 13.sp)
                            Text("${pesos(budget - food.price * count(food))} left", color = KanapGreen, fontSize = 13.sp)
                        }
                        StatusBadge(food.status, food.checked)
                        if (food.stall !in pins) Text("Official stall pin pending", color = KanapMuted, fontSize = 12.sp)
                        PrimaryAction("View details", { selected = key(food) }, "map_details")
                    } else {
                        Text("No meals within this budget.")
                    }
                }
            }
        }
    } else Page(header = { Header("Meals within ${pesos(budget)}", "${matches.size} options · Alangilan", onBack) }) {
        if (items.none { it.price <= budget }) {
            Spacer(Modifier.height(64.dp))
            AppIcon("bowl", KanapOrange, Modifier.align(Alignment.CenterHorizontally).size(52.dp))
            Text("Nothing within ${pesos(budget)} yet", Modifier.align(Alignment.CenterHorizontally), fontWeight = FontWeight.Bold)
            items.minOfOrNull { it.price }?.let { Text("Prices start at ${pesos(it)}.", Modifier.align(Alignment.CenterHorizontally)) }
            PrimaryAction("Change budget", onBack, "change_budget")
            return@Page
        }
        MealViewSwitch(map, { map = it })
        if (!map) MealSortRow(sort) { sort = it }
        if (!map && sort == MealSort.NEAREST && matches.none { distance(it) != null })
            Text("Nearest needs your location and a stall pin.", color = KanapMuted, fontSize = 12.sp)
        if (matches.isEmpty()) Text("No meals match this budget and location.")
        MealChoices(ordered, { it.stall }, { it.name }, { pesos(it.price * count(it)) }, { selected = key(it) }) { food ->
            val n = count(food)
            val total = food.price * n
            Surface(onClick = { selected = key(food) }, color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FoodIcon(food.name, food.stall, Modifier.size(40.dp))
                        Text(if (n == 1) food.name else "${food.name} × $n", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(pesos(total), fontWeight = FontWeight.Bold)
                    }
                    Row {
                        Text(distance(food)?.let { "${food.stall} · ~${it.toInt()} m" } ?: food.stall, Modifier.weight(1f), color = KanapMuted, fontSize = 13.sp)
                        Text("${pesos(budget - total)} left", color = KanapGreen, fontSize = 13.sp)
                    }
                    StatusBadge(food.status, food.checked)
                    HorizontalDivider(Modifier.padding(vertical = 5.dp))
                    Text(distance(food)?.let { "~${walkingMinutes(it.toInt())} min walk · ${it.toInt()} m" }
                        ?: if (pins[food.stall] == canteenEntrance) "Alangilan campus canteen" else if (food.stall in pins) "Stall location available" else "Stall pin pending",
                        fontSize = 12.sp, color = KanapMuted)
                }
            }
        }
    }
    navigating?.let { stall -> pins[stall]?.let { WalkingNavigationScreen(it, { navigating = null; atStall = true; plan = true }, onDetected = { actualArrival = System.currentTimeMillis() }) { navigating = null } } }
}

@Composable
private fun BudgetHome(
    budgetText: String, hasError: Boolean, area: SearchArea, duration: Int, deadline: Int,
    onBudgetChange: (String) -> Unit, onSearch: () -> Unit, onChangeArea: () -> Unit,
    onDuration: (Int) -> Unit, onCustomTime: () -> Unit, locationLabel: String? = null, collected: Boolean = false,
) {
    val parsed = parseBudget(budgetText)
    val overCap = budgetText.trim().toBigDecimalOrNull()?.let { it > BigDecimal(MAX_BUDGET_MINOR / 100) } == true
    val showBudgetError = hasError || overCap
    val errorLabel = stringResource(R.string.budget_error)
    val budgetLabel = stringResource(R.string.budget_accessibility)
    Page(header = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(
                painter = painterResource(R.drawable.kanap_icon),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Text(stringResource(R.string.app_name), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }, footer = {
        if (collected) Notice("Collected prices may change. Distances are straight-line estimates.", KanapPeach, KanapOrange, "pin") else Text(stringResource(R.string.price_notice), color = KanapMuted, fontSize = 11.sp, lineHeight = 15.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        PrimaryAction(if (parsed == null) stringResource(R.string.show_meals_default) else
            stringResource(R.string.show_meals, pesos(parsed)), onSearch, "search_button")
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (collected) "What can you eat with your budget?" else stringResource(R.string.home_title), fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 29.sp)
            Text(if (collected) "Enter how much you have for one meal. See affordable food nearby and how much you’ll have left." else stringResource(R.string.home_description), color = KanapMuted, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StepLabel(1, stringResource(R.string.budget_step))
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (showBudgetError) MaterialTheme.colorScheme.error else KanapOrange),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.budget_label), color = KanapMuted, fontSize = 11.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("₱", color = KanapOrange, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        BasicTextField(
                            budgetText,
                            onBudgetChange,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("budget_input")
                                .semantics {
                                    contentDescription = budgetLabel
                                    if (showBudgetError) error(errorLabel)
                                },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = KanapInk,
                            ),
                            singleLine = true,
                            cursorBrush = SolidColor(KanapOrange),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { onSearch() }),
                        )
                    }
                }
            }
            if (showBudgetError) {
                Text(
                    errorLabel,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StepLabel(2, stringResource(R.string.quick_amounts))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(50, 75, 100, 150, 200).forEach { amount ->
                    Choice(pesos(amount * 100L), parsed == amount * 100L, { onBudgetChange(amount.toString()) },
                        Modifier.weight(1f).testTag("quick_$amount"))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StepLabel(3, stringResource(R.string.time_have), optional = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0, 15, 30, 60).forEach { value ->
                    Choice(when (value) { 0 -> stringResource(R.string.any_time); 60 -> stringResource(R.string.one_hour)
                        else -> stringResource(R.string.minute_short, value) }, duration == value,
                        { onDuration(value) }, Modifier.weight(1f).testTag("time_$value"))
                }
                Choice(stringResource(R.string.custom), duration !in listOf(0, 15, 30, 60), onCustomTime,
                    Modifier.weight(1.25f).testTag("custom_time"))
            }
            if (duration == -1 || duration !in listOf(0, 15, 30, 60)) {
                Text(if (duration == -1) stringResource(R.string.back_by_value, clockLabel(deadline)) else
                    stringResource(R.string.minute_short, duration), color = KanapOrange, fontSize = 12.sp)
            }
        }
        Surface(onClick = onChangeArea, color = Color.White, shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, KanapBorder), modifier = Modifier.testTag("change_area")) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AppIcon("pin", KanapOrange, Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (locationLabel != null) "Using your location" else stringResource(R.string.selected_area_title), fontSize = 13.sp)
                    Text(locationLabel ?: stringResource(R.string.selected_area, area.shortName), color = KanapMuted, fontSize = 11.sp)
                }
                Text(stringResource(R.string.change), color = KanapOrange, fontSize = 12.sp)
            }
        }
        if (!collected) SampleNotice()
    }
}

/** Shared by the list screen and the map screen (MealMapScreen.kt). */
@Composable
internal fun Header(title: String, subtitle: String, onBack: () -> Unit) {
    val backLabel = stringResource(R.string.back)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = backLabel }) {
            AppIcon("back", KanapInk, Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
            Text(subtitle, color = KanapMuted, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun MealResults(
    budget: Long, area: SearchArea, meals: List<MealListing>, sort: MealSort, available: Int?, now: Int,
    onSort: (MealSort) -> Unit, onBack: () -> Unit, onMeal: (MealListing) -> Unit,
    onTryBudget: () -> Unit, onClearFilters: () -> Unit,
    mapSelected: Boolean = false, onViewChange: (Boolean) -> Unit = {},
    locations: Map<String, StallLocation> = emptyMap(), onSetPin: (MealListing) -> Unit = {},
    userFix: NavigationFix? = null, waitingForLocation: Boolean = false, onArrival: (MealListing) -> Unit = {},
) {
    if (mapSelected && meals.isNotEmpty()) {
        MealMapScreen(
            budget = budget,
            area = area,
            meals = meals,
            locations = locations,
            openNow = false,
            withinFive = false,
            onOpenNow = {},
            onWithinFive = {},
            onArrival = onArrival,
            onList = { onViewChange(false) },
            onBack = onBack,
            onMeal = onMeal,
            onSetPin = onSetPin,
            userFix = userFix,
        )
        return
    }
    val subtitle = if (available != null && meals.isNotEmpty()) stringResource(R.string.fits_break, available, area.shortName)
    else pluralStringResource(R.plurals.results_count, meals.size, meals.size, area.shortName)
    Page(header = { Header(stringResource(R.string.results_title, pesos(budget)), subtitle, onBack) },
        footer = { if (meals.isEmpty()) Notice(stringResource(R.string.pilot_coverage),
            MaterialTheme.colorScheme.surfaceVariant, KanapMuted, "map") }) {
        if (LocalCatalog.current.cached) Notice("Offline · showing saved meals.", KanapInk, Color.White, "map")
        if (waitingForLocation) {
            Notice("Getting your location… Allow precise location or choose an area.", KanapBlueTint, KanapBlue, "pin")
            TextButton(onClick = onBack) { Text("Change location") }
        } else if (meals.isEmpty()) {
            EmptyContent(budget, area, available != null, onTryBudget, onBack, onClearFilters)
        } else {
            MealViewSwitch(false, onViewChange)
            MealSortRow(sort, onSort)
            if (sort == MealSort.BEST_FIT) Text(stringResource(R.string.best_fit_explanation), color = KanapMuted, fontSize = 11.sp)
            MealChoices(meals, { it.establishment }, { it.name }, { pesos(it.priceMinor) }, onMeal) { meal -> MealCard(meal, budget, area.id, now) { onMeal(meal) } }
            Text(stringResource(R.string.area_distance_note), color = KanapMuted, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

/** Filter chip with a check mark when selected. Shared by the list screen and the map screen. */
@Composable
internal fun ToggleChip(label: String, selected: Boolean, onClick: () -> Unit, tag: String) {
    CheckChip(label, selected, onClick, Modifier.testTag(tag), horizontalPadding = 14.dp)
}

@Composable
private fun OpeningStatus(meal: MealListing, now: Int, size: Int = 13) {
    val remaining = minutesUntilClose(meal, now)
    val label = when {
        remaining == null -> stringResource(R.string.opens_at, clockLabel(meal.opensAt))
        remaining <= 30 -> stringResource(R.string.closing_at, clockLabel(meal.closesAt))
        else -> stringResource(R.string.open_until, clockLabel(meal.closesAt))
    }
    val color = if (remaining == null) KanapMuted else if (remaining <= 30) KanapAmber else KanapGreen
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).background(color, CircleShape))
        Text(label, color = color, fontSize = size.sp)
    }
}

/** Walk icon + "~3 min walk · 140 m" label. */
@Composable
private fun WalkLabel(minutes: Int, distance: Int, size: Int = 13) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon("walk", KanapOrange, Modifier.size((size + 4).dp))
        Text(stringResource(R.string.walk_distance, minutes, distance), fontSize = size.sp, color = KanapOrange)
    }
}

@Composable
private fun MealCard(meal: MealListing, budget: Long, areaId: String, now: Int, onClick: () -> Unit) {
    val distance = meal.sampleDistances.getValue(areaId)
    Surface(onClick = onClick, color = Color.White, shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, KanapBorder), modifier = Modifier.testTag("meal_${meal.id}")) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (meal.photoUrl != null) FoodPhoto(meal, Modifier.size(64.dp), compact = true)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(meal.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(meal.establishment, color = KanapMuted, fontSize = 14.sp)
                    Surface(color = when (meal.priceStatus) {
                        "verified" -> KanapGreenTint
                        "community_reported" -> KanapBlueTint
                        else -> KanapAmberTint
                    }, shape = RoundedCornerShape(10.dp)) {
                        Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val color = when (meal.priceStatus) {
                                "verified" -> KanapGreen
                                "community_reported" -> KanapBlue
                                else -> KanapAmber
                            }
                            AppIcon(if (meal.teamChecked) "check" else "people", color, Modifier.size(12.dp))
                            Text(stringResource(when (meal.priceStatus) { "verified" -> R.string.verified; "community_reported" -> R.string.community_reported; "needs_updating" -> R.string.needs_updating; else -> R.string.unconfirmed }),
                                color = color, fontSize = 13.sp)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(pesos(meal.priceMinor), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.money_left, pesos(budget - meal.priceMinor)), color = KanapGreen,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider(color = KanapBorder)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WalkLabel(walkingMinutes(distance), distance)
                OpeningStatus(meal, now)
            }
        }
    }
}

@Composable
private fun EmptyContent(budget: Long, area: SearchArea, filtersActive: Boolean,
                         onTryBudget: () -> Unit, onBack: () -> Unit, onClearFilters: () -> Unit) {
    val cheapest = LocalCatalog.current.meals.filter { area.id in it.sampleDistances }.minOfOrNull { it.priceMinor }
    val belowCheapest = cheapest != null && budget < cheapest
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Box(Modifier.size(112.dp).background(KanapPeach, CircleShape), contentAlignment = Alignment.Center) {
            AppIcon("bowl", KanapOrange, Modifier.size(52.dp))
        }
        Text(stringResource(if (belowCheapest) R.string.no_results else R.string.no_filter_results, pesos(budget)),
            fontWeight = FontWeight.Bold, fontSize = 23.sp, textAlign = TextAlign.Center, lineHeight = 29.sp)
        Text(if (belowCheapest) stringResource(R.string.empty_explanation, pesos(checkNotNull(cheapest))) else
            if (area.id == "gps") "No matching meals with saved stall coordinates within 1 km of your current location. Try another budget or choose an area." else stringResource(if (cheapest == null) R.string.catalog_empty else R.string.filters_empty_explanation), fontSize = 13.sp, lineHeight = 21.sp,
            color = KanapMuted, textAlign = TextAlign.Center)
        if (budget < 5000 && belowCheapest) PrimaryAction(stringResource(R.string.try_budget, pesos(5000)), onTryBudget, "try_budget")
        else if (filtersActive) PrimaryAction(stringResource(R.string.clear_time_filters), onClearFilters, "clear_filters")
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.change_budget)) }
        SampleNotice()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomTimeSheet(initialDuration: Int, initialDeadline: Int, now: Int,
                            onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var backBy by rememberSaveable { mutableStateOf(initialDuration == -1) }
    var minutesText by rememberSaveable { mutableStateOf((if (initialDuration > 0) initialDuration else 120).toString()) }
    var deadline by rememberSaveable { mutableIntStateOf(initialDeadline) }
    val context = LocalContext.current
    val minutes = minutesText.toIntOrNull()
    val valid = if (backBy) minutesUntilDeadline(now, deadline) in 10..240 else minutes != null && minutes in 10..240
    val label = if (backBy) stringResource(R.string.back_by_value, clockLabel(deadline)) else durationLabel(minutes ?: 0)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag("time_sheet")) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp)
            .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.time_sheet_title), fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.time_sheet_description), fontSize = 12.sp, lineHeight = 18.sp, color = KanapMuted)
            SlidingToggle(
                options = listOf(stringResource(R.string.duration), stringResource(R.string.back_by)),
                selectedIndex = if (backBy) 1 else 0,
                onSelect = { backBy = it == 1 },
                tags = listOf("duration_mode", "deadline_mode"))
            if (backBy) {
                OutlinedButton(onClick = {
                    TimePickerDialog(context, { _, hour, minute -> deadline = hour * 60 + minute },
                        deadline / 60, deadline % 60, false).show()
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("pick_deadline")) {
                    Text(clockLabel(deadline), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Text(stringResource(R.string.deadline_note), color = KanapMuted, fontSize = 12.sp)
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedButton(onClick = { minutesText = ((minutes ?: 120) - 15).coerceIn(10, 240).toString() },
                        enabled = (minutes ?: 120) > 10, contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp).testTag("time_minus")) { Text("−", fontSize = 24.sp) }
                    var editing by remember { mutableStateOf(false) }
                    if (editing) BasicTextField(value = minutesText, onValueChange = { minutesText = it }, singleLine = true,
                        modifier = Modifier.weight(1f).testTag("custom_minutes"),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { editing = false }),
                        decorationBox = { inner -> Column(horizontalAlignment = Alignment.CenterHorizontally) { inner(); Text("minutes", fontSize = 12.sp, color = KanapMuted) } })
                    else TextButton(onClick = { editing = true }, modifier = Modifier.weight(1f).testTag("edit_duration")) {
                        Text(durationLabel(minutes ?: 0), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = KanapInk)
                    }
                    OutlinedButton(onClick = { minutesText = ((minutes ?: 120) + 15).coerceIn(10, 240).toString() },
                        enabled = (minutes ?: 120) < 240, contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp).testTag("time_plus")) { Text("+", fontSize = 24.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(60, 120, 180, 240).forEach { value ->
                        Choice(stringResource(R.string.hours_short, value / 60), minutes == value,
                            { minutesText = value.toString() }, Modifier.weight(1f))
                    }
                }
                Text(stringResource(R.string.duration_hint), color = KanapMuted, fontSize = 12.sp, lineHeight = 18.sp)
            }
            if (!valid) Text(stringResource(R.string.time_error), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            Button(onClick = { onConfirm(if (backBy) -1 else checkNotNull(minutes), deadline) }, enabled = valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("confirm_time")) {
                Text(stringResource(R.string.use_time, label))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun durationLabel(minutes: Int): String = if (minutes > 0 && minutes % 60 == 0)
    stringResource(R.string.hours_short, minutes / 60) else stringResource(R.string.minute_short, minutes)

@Composable
internal fun MealDetails(
    meal: MealListing,
    areaId: String,
    now: Int,
    available: Int?,
    budget: Long,
    location: StallLocation? = null,
    userFix: NavigationFix? = null,
    onSetPin: () -> Unit = {},
    startInPlan: Boolean = false,
    onFinish: () -> Unit,
    onDismiss: () -> Unit,
) {
    var plan by rememberSaveable { mutableStateOf(startInPlan) }
    var atStall by rememberSaveable { mutableStateOf(startInPlan) }
    val areaDistance = meal.sampleDistances[areaId]
    val liveMeters = if (userFix != null && location != null) {
        metersBetween(userFix.point, location).roundToInt().coerceAtLeast(0)
    } else {
        null
    }
    val effectiveDistance = liveMeters ?: areaDistance
    val walk = effectiveDistance?.let(::walkingMinutes) ?: 1
    val hasConfirmedHours = meal.opensAt != meal.closesAt

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler { if (atStall) onFinish() else if (plan) plan = false else onDismiss() }
        Page(
            header = {
                Header(
                    if (plan) "Your break plan" else "Meal details",
                    meal.establishment,
                    { if (atStall) onFinish() else if (plan) plan = false else onDismiss() },
                )
            },
            footer = {
                if (atStall) PrimaryAction("Done", onFinish, "finish_break")
                else DirectionsButton(location) { atStall = true; plan = true }
                if (!plan) {
                    OutlinedButton(
                        onClick = { plan = true },
                        shape = RoundedCornerShape(26.dp),
                        border = BorderStroke(1.dp, KanapOrange),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = KanapOrange),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("plan_break"),
                    ) {
                        Text("Plan my break", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            },
        ) {
            if (atStall) {
                ArrivedBreakPlan(meal.name, pesos(meal.priceMinor), now, effectiveDistance?.let(::walkingMinutes))
                return@Page
            }
            if (plan) {
                val roundTrip = walk * 2 + 15
                val fits = available != null && fitsTime(meal, walk, now, available)
                val spare = available?.minus(roundTrip)
                PlanBanner(
                    title = when {
                        fits -> "Fits your $available min break"
                        available != null -> "May not fit your $available min break"
                        else -> "Estimated round trip: $roundTrip min"
                    },
                    subtitle = when {
                        fits && spare != null -> "Back by ${clockLabel(now + roundTrip)}, $spare min before your deadline"
                        available != null -> "Estimated round trip: $roundTrip min"
                        else -> "Back by ${clockLabel(now + roundTrip)}"
                    },
                    ok = fits || available == null,
                )
                val arrival = if (!hasConfirmedHours) {
                    "Hours not yet confirmed"
                } else if (minutesUntilClose(meal, now + walk) == null) {
                    "Opens at ${clockLabel(meal.opensAt)}"
                } else {
                    "Open until ${clockLabel(meal.closesAt)}"
                }
                PlanTimeline(
                    listOf(
                        PlanStep(now, "Leave now", "Walk ~$walk min (estimate)"),
                        PlanStep(now + walk, "Arrive at ${meal.establishment}", arrival),
                        PlanStep(now + walk, "Order and eat", "About 15 min, ${pesos(meal.priceMinor)}"),
                        PlanStep(now + walk + 15, "Walk back", "~$walk min (estimate)"),
                        PlanStep(
                            now + roundTrip,
                            if (areaId == "gps" || liveMeters != null) "Back where you started" else "Back at school",
                            if (available != null) "Deadline is ${clockLabel(now + available)}" else "Allow extra time for queues",
                        ),
                    ),
                )
                Text(
                    "Based on estimated walk times and reported opening hours. Real times may differ.",
                    color = KanapMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            } else {
                if (meal.photoUrl != null) FoodPhoto(meal, Modifier.fillMaxWidth().height(180.dp))
                Text(meal.name, fontWeight = FontWeight.Bold, fontSize = 25.sp)
                Text(meal.establishment, color = KanapMuted, fontSize = 13.sp)
                Text(
                    stringResource(if (meal.includesDrink) R.string.drink_included else R.string.drinks_excluded),
                    color = KanapMuted,
                    fontSize = 11.sp,
                )
                Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Price", color = KanapMuted, fontSize = 12.sp)
                            Text(pesos(meal.priceMinor), fontWeight = FontWeight.Bold, fontSize = 28.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("From your ${pesos(budget)}", color = KanapMuted, fontSize = 12.sp)
                            Text("${pesos(budget - meal.priceMinor)} left", color = KanapGreen, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        }
                    }
                }
                StatusBadge(meal.priceStatus, meal.teamChecked)
                Surface(color = Color.White, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, KanapBorder)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailRow("pin", "Location") {
                            Text(location?.let { stallPlace(meal.establishment) } ?: "Stall location has not been verified", fontSize = 14.sp)
                        }
                        HorizontalDivider(color = KanapBorder)
                        DetailRow("clock", "Hours today") {
                            if (hasConfirmedHours) {
                                Text("${clockLabel(meal.opensAt)} – ${clockLabel(meal.closesAt)}", fontSize = 14.sp)
                                OpeningStatus(meal, now, 12)
                            } else {
                                Text("Hours not yet confirmed", fontSize = 14.sp, color = KanapMuted)
                            }
                        }
                        HorizontalDivider(color = KanapBorder)
                        DetailRow("walk", "Getting there") {
                            when {
                                liveMeters != null && userFix != null -> {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "~$walk min walk",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = KanapInk,
                                        )
                                        Text(
                                            text = "~$liveMeters m",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = KanapOrange,
                                        )
                                        Surface(
                                            color = KanapPeach,
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text(
                                                text = "estimate",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = KanapOrange,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        "Live GPS (±${userFix.accuracyMeters.toInt()} m)",
                                        fontSize = 12.sp,
                                        color = KanapMuted,
                                    )
                                }
                                areaDistance != null -> {
                                    Text(stringResource(R.string.walk_distance, walk, areaDistance), fontSize = 14.sp)
                                }
                                else -> {
                                    Text(
                                        "Use your current location to estimate the walk",
                                        fontSize = 14.sp,
                                        color = KanapMuted,
                                    )
                                }
                            }
                        }
                    }
                }
                if (LocalCatalog.current.isDemo) TextButton(onClick = onSetPin, modifier = Modifier.testTag("detail_set_pin")) { Text(if (location == null) "Set demo stall pin" else "Edit demo stall pin") }
            }
            Text(stringResource(R.string.price_notice), color = KanapMuted, fontSize = 11.sp, lineHeight = 16.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("close_details")) { Text(stringResource(R.string.close)) }
        }
    }
}
@Composable
private fun AreaChooser(selectedId: String, onSelect: (String) -> Unit, onBack: () -> Unit, onContinue: () -> Unit, gps: NavigationLocationState, onCurrent: () -> Unit, collected: Boolean = false) {
    val context = LocalContext.current
    Page(
        header = { Header(stringResource(R.string.choose_area), stringResource(R.string.manual_location), onBack) },
        footer = {
            PrimaryAction(stringResource(R.string.continue_area), onContinue, "continue_area")
            OutlinedButton(
                onClick = { context.startActivity(if (!gps.enabled || gps.precise) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                border = BorderStroke(1.dp, KanapOrange),
            ) {
                AppIcon("pin", KanapOrange, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.location_settings))
            }
        },
    ) {
        Notice(if (gps.usable) "Location ready. Use your position or choose an area." else if (!gps.enabled) "Device location is off. Turn it on in settings." else if (gps.permitted && !gps.precise) "Approximate location is on. Allow precise location for walking directions." else if (gps.permitted) "Waiting for a precise GPS signal…" else "Location access is off. Choose an area or allow access.", KanapBlueTint, KanapBlue, "pin")
        OutlinedButton(onClick = onCurrent, modifier = Modifier.fillMaxWidth().testTag("use_current_location")) {
            Text(if (selectedId == "gps") "✓ Use my current location" else "Use my current location")
        }
        if (selectedId == "gps" && gps.usable) Text("${gps.fix!!.point.coordinateText()} · accuracy ±${gps.fix!!.accuracyMeters.toInt()} m", fontSize = 12.sp, color = KanapMuted)
        Text(stringResource(R.string.area_title), fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 31.sp)
        Text(stringResource(R.string.area_description), color = KanapMuted, fontSize = 14.sp, lineHeight = 21.sp)
        (if (collected) listOf(SearchArea("campus", "All Alangilan stalls", "Alangilan")) else searchAreas).forEach { area ->
            val selected = area.id == selectedId
            val mealCount = LocalCatalog.current.meals.count { area.id in it.sampleDistances }
            Surface(
                onClick = { onSelect(area.id) },
                modifier = Modifier.fillMaxWidth().testTag("area_${area.id}")
                    .semantics { this.selected = selected; role = Role.RadioButton },
                shape = RoundedCornerShape(16.dp), color = if (selected) KanapPeach else Color.White,
                border = BorderStroke(1.dp, if (selected) KanapOrange else KanapBorder),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon("pin", if (selected) KanapOrange else KanapMuted, Modifier.size(22.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(area.name, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(if (collected) "Browse collected prices" else pluralStringResource(R.plurals.area_listing_count, mealCount, mealCount),
                            color = KanapMuted, fontSize = 12.sp)
                    }
                    if (selected) AppIcon("check", KanapOrange, Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit, tag: String) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag),
        shape = RoundedCornerShape(26.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, fontSize = 14.sp)
    }
}

@Composable
private fun Notice(text: String, background: Color, foreground: Color, icon: String) {
    Surface(color = background, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, foreground, Modifier.size(18.dp))
            Text(text, color = foreground, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun SampleNotice() {
    Text(stringResource(if (LocalCatalog.current.isDemo) R.string.sample_notice else R.string.shared_catalog_notice),
        color = KanapMuted, fontSize = 12.sp, lineHeight = 18.sp)
}

/** Small decorative icons; control semantics are supplied by their labeled parent. */
@Composable
internal fun AppIcon(kind: String, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val w = size.width
        val h = size.height
        val stroke = (w * .065f).coerceAtLeast(1f)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(w * x1, h * y1), Offset(w * x2, h * y2), stroke, StrokeCap.Round)
        when (kind) {
            "budget" -> {
                drawRoundRect(tint, Offset(w * .1f, h * .27f), Size(w * .8f, h * .55f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * .08f), style = Stroke(stroke))
                line(.35f, .27f, .35f, .12f); line(.35f, .12f, .65f, .12f); line(.65f, .12f, .65f, .27f)
                line(.68f, .53f, .9f, .53f)
            }
            "bowl" -> {
                drawArc(tint, 0f, 180f, false, Offset(w * .13f, h * .35f), Size(w * .74f, h * .46f), style = Stroke(stroke))
                line(.13f, .58f, .87f, .58f)
                line(.35f, .35f, .40f, .23f)
                line(.57f, .35f, .62f, .20f)
            }
            "pin" -> {
                val path = Path().apply {
                    moveTo(w * .5f, h * .92f)
                    cubicTo(w * .10f, h * .48f, w * .18f, h * .10f, w * .5f, h * .10f)
                    cubicTo(w * .82f, h * .10f, w * .90f, h * .48f, w * .5f, h * .92f)
                }
                drawPath(path, tint, style = Stroke(stroke))
                drawCircle(tint, w * .10f, Offset(w * .5f, h * .39f), style = Stroke(stroke))
            }
            "back" -> { line(.82f, .5f, .18f, .5f); line(.18f, .5f, .48f, .2f); line(.18f, .5f, .48f, .8f) }
            "list" -> { for (y in listOf(.25f, .5f, .75f)) { line(.12f, y, .18f, y); line(.35f, y, .9f, y) } }
            "map" -> { line(.12f, .2f, .12f, .85f); line(.38f, .1f, .38f, .75f); line(.65f, .23f, .65f, .88f); line(.9f, .1f, .9f, .75f); line(.12f, .2f, .38f, .1f); line(.38f, .1f, .65f, .23f); line(.65f, .23f, .9f, .1f) }
            "check" -> { drawCircle(tint, w * .4f, Offset(w / 2, h / 2), style = Stroke(stroke)); line(.3f, .5f, .45f, .65f); line(.45f, .65f, .72f, .35f) }
            "people" -> { drawCircle(tint, w * .13f, Offset(w * .35f, h * .28f), style = Stroke(stroke)); drawCircle(tint, w * .11f, Offset(w * .72f, h * .33f), style = Stroke(stroke)); drawArc(tint, 180f, 180f, false, Offset(w * .08f, h * .53f), Size(w * .55f, h * .6f), style = Stroke(stroke)); drawArc(tint, 180f, 180f, false, Offset(w * .5f, h * .58f), Size(w * .4f, h * .45f), style = Stroke(stroke)) }
            "walk" -> {
                drawCircle(tint, w * .09f, Offset(w * .52f, h * .14f))          // head
                line(.50f, .26f, .46f, .56f)                                      // torso
                line(.50f, .32f, .30f, .46f); line(.50f, .32f, .70f, .44f)       // arms
                line(.46f, .56f, .30f, .88f); line(.46f, .56f, .68f, .88f)       // legs
            }
            "clock" -> { drawCircle(tint, w * .4f, Offset(w / 2, h / 2), style = Stroke(stroke)); line(.5f, .28f, .5f, .5f); line(.5f, .5f, .66f, .6f) }
            else -> { drawCircle(tint, w * .4f, Offset(w / 2, h / 2), style = Stroke(stroke)); line(.5f, .45f, .5f, .7f); drawCircle(tint, stroke / 2, Offset(w * .5f, h * .28f)) }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun BudgetHomePreview() { KANAPTheme { KanapApp(false, 12 * 60 + 5) } }

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun OnboardingPreview() { KANAPTheme { HowItWorks {} } }

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun ResultsPreview() { KANAPTheme {
    MealResults(10000, searchAreas.first(), searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST,
        725, 30, true, false), MealSort.CHEAPEST, 30, 725, {}, {}, {}, {}, {})
} }

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun EmptyPreview() { KANAPTheme {
    MealResults(2500, searchAreas.first(), emptyList(), MealSort.CHEAPEST, 30, 725,
        {}, {}, {}, {}, {})
} }

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun AreaPreview() { KANAPTheme { AreaChooser("campus", {}, {}, {}, remember { NavigationLocationState() }, {}) } }

@Preview(showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun CustomTimePreview() { KANAPTheme { CustomTimeSheet(120, 780, 725, {}, { _, _ -> }) } }
private fun stallPlace(name: String): String =
    if (name in setOf("Julie's Bakeshop", "Tender Juicy Hotdog", "RC Beef", "Waffle Time"))
        "$name · Alangilan campus canteen"
    else name

@Composable
private fun ArrivedBreakPlan(meal: String, price: String, now: Int, returnWalk: Int?, eatMinutes: Int = 15) {
    val arrival = rememberSaveable { now }
    Text(meal, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    PlanTimeline(buildList {
        add(PlanStep(arrival, "Arrived at the stall", meal))
        if (eatMinutes > 0) add(PlanStep(arrival, "Order and eat", "Allow $eatMinutes min · $price"))
        add(PlanStep(arrival + eatMinutes, "Walk back", returnWalk?.let { "~$it min (estimate)" } ?: "Allow time to return"))
        if (returnWalk != null) add(PlanStep(arrival + eatMinutes + returnWalk, "Estimated return", "Back at your starting point"))
    })
}
