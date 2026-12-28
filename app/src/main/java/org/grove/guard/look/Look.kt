/*
 * Bastion — the installer's colours and shapes: Material You, the same as the rest of the app (see ui/Ui.java).
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.look

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Shapes
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

/** Follows Bastion's own theme setting so every screen looks like one app. */
object Look {
    /** 0 = follow the phone, 1 = dark, 2 = light, 3 = dark with a pure black page. */
    fun mode(c: Context): Int = c.applicationContext.getSharedPreferences("guard", Context.MODE_PRIVATE).getInt("theme", 0)

    fun isDark(c: Context, systemDark: Boolean): Boolean = when (mode(c)) {
        1, 3 -> true
        2 -> false
        else -> systemDark
    }

    fun scheme(c: Context, dark: Boolean): ColorScheme {
        val base = when {
            Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
            dark -> darkColorScheme(
                primary = Color(0xFFAAC7FF), onPrimary = Color(0xFF0A305F), primaryContainer = Color(0xFF284777), onPrimaryContainer = Color(0xFFD6E3FF),
                secondary = Color(0xFFBEC6DC), secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFDAE2F9),
                surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9), onSurfaceVariant = Color(0xFFC4C6D0), surfaceContainer = Color(0xFF1D2024),
            )
            else -> lightColorScheme(
                primary = Color(0xFF415F91), onPrimary = Color.White, primaryContainer = Color(0xFFD6E3FF), onPrimaryContainer = Color(0xFF001B3E),
                secondary = Color(0xFF565F71), secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF131C2B),
                surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20), onSurfaceVariant = Color(0xFF44474E), surfaceContainer = Color(0xFFEDEDF4), surfaceBright = Color(0xFFF9F9FF),
            )
        }
        val black = mode(c) == 3
        // the page, and the cards on it
        val page = if (black) Color.Black else if (dark) base.surface else base.surfaceContainer
        val card = if (black) lerp(Color.Black, base.surfaceContainer, 0.75f) else if (dark) base.surfaceContainer else base.surfaceBright
        return base.copy(background = page, surface = page, surfaceBright = card, surfaceContainer = card)
    }

    /** The tick on a switch that is on. */
    fun tick(on: Boolean): (@Composable () -> Unit)? = if (!on) null else {
        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )
}
