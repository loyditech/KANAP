package com.example.kanap.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.example.kanap.R

// Bundled locally for offline use; OFL license is in assets/licenses.
private val KanapFont = FontFamily(Font(R.font.plus_jakarta_sans))

val Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = KanapFont),
        displayMedium = base.displayMedium.copy(fontFamily = KanapFont),
        displaySmall = base.displaySmall.copy(fontFamily = KanapFont),
        headlineLarge = base.headlineLarge.copy(fontFamily = KanapFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = KanapFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = KanapFont),
        titleLarge = base.titleLarge.copy(fontFamily = KanapFont),
        titleMedium = base.titleMedium.copy(fontFamily = KanapFont),
        titleSmall = base.titleSmall.copy(fontFamily = KanapFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = KanapFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = KanapFont),
        bodySmall = base.bodySmall.copy(fontFamily = KanapFont),
        labelLarge = base.labelLarge.copy(fontFamily = KanapFont),
        labelMedium = base.labelMedium.copy(fontFamily = KanapFont),
        labelSmall = base.labelSmall.copy(fontFamily = KanapFont),
    )
}
