/*
 * Bastion — the installer's colours and shapes: black and white, the same as the rest of the app (see ui/Ui.java).
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.look

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Follows Bastion's own theme setting (Black / White / Follow phone) so every screen looks like one app. */
object Mono {
    fun isDark(c: Context, systemDark: Boolean): Boolean =
        when (c.applicationContext.getSharedPreferences("guard", Context.MODE_PRIVATE).getInt("theme", 1)) {
            1 -> true
            2 -> false
            else -> systemDark
        }

    /** Same switch as Ui.styleSwitch: white track when on, an empty outline when off. */
    @androidx.compose.runtime.Composable
    fun switchColors() = with(androidx.compose.material3.MaterialTheme.colorScheme) {
        androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = onPrimary, checkedTrackColor = primary, checkedBorderColor = primary,
            uncheckedThumbColor = onSurfaceVariant, uncheckedTrackColor = background, uncheckedBorderColor = onSurfaceVariant,
        )
    }

    fun scheme(dark: Boolean): ColorScheme {
        val bg = if (dark) Color.Black else Color.White
        val fg = if (dark) Color.White else Color.Black
        val dim = if (dark) Color(0xFF8E8E8E) else Color(0xFF6B6B6B)
        val line = if (dark) Color(0xFF242424) else Color(0xFFE2E2E2)
        val soft = if (dark) Color(0xFF161616) else Color(0xFFF2F2F2)
        val red = if (dark) Color(0xFFFF453A) else Color(0xFFD70015)
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = fg, onPrimary = bg, primaryContainer = soft, onPrimaryContainer = fg, inversePrimary = bg,
            secondary = fg, onSecondary = bg, secondaryContainer = soft, onSecondaryContainer = fg,
            tertiary = fg, onTertiary = bg, tertiaryContainer = soft, onTertiaryContainer = fg,
            background = bg, onBackground = fg, surface = bg, onSurface = fg, surfaceVariant = bg, onSurfaceVariant = dim,
            surfaceTint = Color.Transparent, inverseSurface = fg, inverseOnSurface = bg,
            surfaceDim = bg, surfaceBright = bg, surfaceContainerLowest = bg, surfaceContainerLow = bg,
            surfaceContainer = bg, surfaceContainerHigh = bg, surfaceContainerHighest = soft,
            outline = line, outlineVariant = line,
            error = red, onError = Color.White, errorContainer = soft, onErrorContainer = red,
        )
    }

    /** Square rows, round pop-ups. */
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )
}
