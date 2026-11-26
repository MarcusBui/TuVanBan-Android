package vn.tuvanban

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Brand = Color(0xFF2D5E40)
val BrandSoft = Color(0xFFDFF3E8)
val Amber = Color(0xFFD98E04)
val Blue = Color(0xFF2F6FDB)
val Danger = Color(0xFFB42318)
val Muted = Color(0xFF6B7280)
val Ink = Color(0xFF1F2937)
val PageBg = Color(0xFFF4F6F5)

@Composable
fun TvbTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Brand,
            onPrimary = Color.White,
            primaryContainer = BrandSoft,
            onPrimaryContainer = Brand,
            secondaryContainer = BrandSoft,
            onSecondaryContainer = Brand,
            background = PageBg,
            surface = Color.White,
            surfaceVariant = Color(0xFFF1F3F2),
            error = Danger,
        ),
        content = content,
    )
}
