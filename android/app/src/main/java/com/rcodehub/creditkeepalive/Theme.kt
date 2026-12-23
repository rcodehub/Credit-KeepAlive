package com.rcodehub.creditkeepalive

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF2F5BDB), onPrimary = Color.White, primaryContainer = Color(0xFFDDE5FF), onPrimaryContainer = Color(0xFF0E2A78),
    secondary = Color(0xFF4F5D78), secondaryContainer = Color(0xFFDDE5FF), onSecondaryContainer = Color(0xFF0E2A78),
    background = Color(0xFFEEF1F6), onBackground = Color(0xFF162033), surface = Color(0xFFEEF1F6), onSurface = Color(0xFF162033),
    surfaceVariant = Color(0xFFDDE3EE), onSurfaceVariant = Color(0xFF55617A), outline = Color(0xFF7C879E), outlineVariant = Color(0xFFD0D7E5),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF7F9FC),
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE2E7F0), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9DB3FF), onPrimary = Color(0xFF0A1F5C), primaryContainer = Color(0xFF26397A), onPrimaryContainer = Color(0xFFDDE5FF),
    secondary = Color(0xFFB4BFD6), secondaryContainer = Color(0xFF26397A), onSecondaryContainer = Color(0xFFDDE5FF),
    background = Color(0xFF0D1017), onBackground = Color(0xFFE9EDF5), surface = Color(0xFF0D1017), onSurface = Color(0xFFE9EDF5),
    surfaceVariant = Color(0xFF262E3F), onSurfaceVariant = Color(0xFFA2ADC4), outline = Color(0xFF7D88A0), outlineVariant = Color(0xFF2E374A),
    surfaceContainerLowest = Color(0xFF171C27), surfaceContainerLow = Color(0xFF171C27), surfaceContainer = Color(0xFF141924),
    surfaceContainerHigh = Color(0xFF1D2331), surfaceContainerHighest = Color(0xFF262E3F), error = Color(0xFFFFB4AB),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

/** The web app's card colours: top left, bottom right. */
val CardColors = linkedMapOf(
    "graphite" to (0xFF4A5366 to 0xFF141821), "ocean" to (0xFF2C8CF0 to 0xFF0C3576), "ember" to (0xFFFF8A4C to 0xFF9A2E12),
    "forest" to (0xFF36B67C to 0xFF0D4A33), "violet" to (0xFF9B75FF to 0xFF3A1C86), "gold" to (0xFFF0C75E to 0xFF8E6512),
    "rose" to (0xFFFF6FAE to 0xFF8C1D55), "slate" to (0xFF8A96AA to 0xFF2C3443),
)

/** Text colour and background for a status label. */
@Composable
fun statusColors(card: Card): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    return when {
        card.waiting || card.status == "paused" -> MaterialTheme.colorScheme.onSurfaceVariant to MaterialTheme.colorScheme.surfaceVariant
        card.status == "overdue" -> if (dark) Color(0xFFFFB4AB) to Color(0xFF4A1B18) else Color(0xFF9B1C14) to Color(0xFFFCE1DE)
        card.status == "due" || card.status == "soon" -> if (dark) Color(0xFFF7CB73) to Color(0xFF43320B) else Color(0xFF7A4D00) to Color(0xFFFFEBC2)
        else -> if (dark) Color(0xFF8BDDB0) to Color(0xFF12382A) else Color(0xFF17633F) to Color(0xFFD6F3E3)
    }
}
