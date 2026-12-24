package com.vivitv.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object ViviColors {
    val Background = Color(0xFF0B0D11)
    val RailSurface = Color(0xFF101217)
    val CardSurface = Color(0xFF161921)
    val CardFocused = Color(0xFF1F2430)
    val PillSurface = Color(0xFF1E222B)
    val BorderSubtle = Color(0xFF252934)
    val Orange = Color(0xFFF97316)
    val OrangeDeep = Color(0xFFEA580C)
    val OrangeSoft = Color(0x36F97316)
    val OrangePillBg = Color(0xFF2B1B12)
    val TextPrimary = Color(0xFFF4F4F5)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)
    val OnlineGreen = Color(0xFF22C55E)
    val OfflineRed = Color(0xFFEF4444)
}

val ViviFocusBorder = BorderStroke(2.5.dp, ViviColors.Orange)
val ViviSubtleBorder = BorderStroke(1.dp, ViviColors.BorderSubtle)
val ViviCardShape = RoundedCornerShape(12.dp)
val ViviPillShape = RoundedCornerShape(999.dp)

private val ViviDarkScheme = darkColorScheme(
    primary = ViviColors.Orange,
    onPrimary = Color.White,
    secondary = ViviColors.OrangeDeep,
    background = ViviColors.Background,
    surface = ViviColors.CardSurface,
    onBackground = ViviColors.TextPrimary,
    onSurface = ViviColors.TextPrimary,
    onSurfaceVariant = ViviColors.TextSecondary,
)

@Composable
fun ViviTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ViviDarkScheme,
        content = content
    )
}
