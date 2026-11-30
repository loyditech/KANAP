package com.example.kanap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.kanap.ui.theme.*

/** Photos are optional. The UI never substitutes a stock/generated photo for an actual meal. */
@Composable
internal fun FoodPhoto(meal: MealListing, modifier: Modifier = Modifier, compact: Boolean = false) {
    var failed by remember(meal.photoUrl) { mutableStateOf(false) }
    var loading by remember(meal.photoUrl) { mutableStateOf(meal.photoUrl != null) }
    var retry by remember(meal.photoUrl) { mutableIntStateOf(0) }
    if (compact && (meal.photoUrl == null || failed)) return
    Box(modifier.clip(MaterialTheme.shapes.medium).background(KanapPeach), contentAlignment = Alignment.Center) {
        if (meal.photoUrl == null || failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if (failed) R.string.photo_unavailable else R.string.no_photo), color = KanapMuted, fontSize = 10.sp)
                if (failed && !compact) TextButton(onClick = { failed = false; loading = true; retry++ }) {
                    Text(stringResource(R.string.retry_photo))
                }
            }
        } else {
            key(retry) {
                AsyncImage(model = meal.photoUrl, contentDescription = stringResource(R.string.meal_photo, meal.name),
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    onLoading = { loading = true }, onSuccess = { loading = false }, onError = { loading = false; failed = true })
            }
            if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
internal fun FoodIcon(name: String, stall: String, modifier: Modifier = Modifier) {
    val drawable = remember(name, stall) {
        val item = name.lowercase()
        fun matches(vararg words: String) = words.any { it in item }
        when {
            stall.contains("Waffle Time", true) || matches("waffle") -> R.drawable.food_waffle
            matches("pizza") || stall.contains("AnJ Pizza", true) -> R.drawable.food_pizza
            matches("burger") && !item.contains("silog") -> R.drawable.food_burger
            stall.contains("Tender Juicy", true) || matches("corndog", "hotdog") -> R.drawable.food_hotdog
            matches("cookie", "crinkle", "bread", "streusel", "chocolate roll", "cinnamon roll", "ensaymada", "muffin", "coffee bun", "egg pie", "pastry", "pastelito", "escargot", "puff") ||
                stall.contains("Bakery", true) || stall.contains("Bakeshop", true) -> R.drawable.cookies
            matches("latte", "milk tea", "juice", "iced", "matcha", "soda", "gulaman", "coke", "kape", "dark choco") ||
                stall.contains("Juice Bar", true) || stall.contains("Barista Project", true) || stall.contains("37 Degrees", true) -> R.drawable.food_drink_removebg
            matches("silog", "breakfast", "fried egg", "egg sandwich") || item == "tapa" -> R.drawable.food_breakfast_removebg
            matches("nacho", "fries", "burger", "sandwich", "corndog", "hotdog", "takoyaki", "fishball", "quesadilla", "pizza", "pita") -> R.drawable.food_fries_balls_removebg
            matches("rice", "meal", "bowl", "lomi", "goto", "pho", "pasta", "noodle", "bihon", "tofu", "sisig", "unli", "arroz", "bolognese", "pomodoro", "fish fillet", "parmesan") ||
                stall.contains("Noodle Haus", true) -> R.drawable.food_braised_bowl_removebg
            matches("chicken", "katsu", "pollo", "wings", "dokito") -> R.drawable.food_chicken_removebg
            stall.contains("Takoyaki", true) || matches("chips", "snack", "fishcake") -> R.drawable.food_fries_balls_removebg
            else -> R.drawable.food_plate
        }
    }
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(drawable), null, modifier)
}
