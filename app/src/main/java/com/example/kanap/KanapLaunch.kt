package com.example.kanap

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun KanapLaunch() {
    var finished by rememberSaveable { mutableStateOf(false) }
    if (finished) {
        SupabaseCatalogApp()
        return
    }
    val title = remember { Animatable(0f) }
    val caption = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        title.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        caption.animateTo(1f, tween(850))
        finished = true
    }
    Column(Modifier.fillMaxSize().background(Color(0xFFFFF8F2)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.kanap_icon), null, Modifier.size(88.dp))
        Spacer(Modifier.height(16.dp))
        Text("KANAP", Modifier.graphicsLayer {
            alpha = title.value
            scaleX = 0.85f + 0.15f * title.value
            scaleY = scaleX
            translationY = (1f - title.value) * 16.dp.toPx()
        }, color = Color(0xFF362219), fontSize = 42.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
        Text("KAIN HANAP", Modifier.graphicsLayer { alpha = caption.value },
            color = Color(0xFFAC390B), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
    }
}
