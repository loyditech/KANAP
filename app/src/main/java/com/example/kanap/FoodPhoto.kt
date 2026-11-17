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
    Box(modifier.clip(MaterialTheme.shapes.medium).background(KanapPeach), contentAlignment = Alignment.Center) {
        if (meal.photoUrl == null || failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AppIcon("bowl", KanapOrange, Modifier.size(if (compact) 28.dp else 44.dp))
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
