/*
 * Groveguard — Fluent look shared by the installer (InstallerX) and Private DNS (ADNS) screens.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fluent

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Reads Groveguard's own theme (System / Dark / Light) and accent so every screen looks like one app. */
object GroveFluent {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("guard", Context.MODE_PRIVATE)

    fun isDark(c: Context, systemDark: Boolean): Boolean = when (prefs(c).getInt("theme", 0)) {
        1 -> true
        2 -> false
        else -> systemDark
    }

    fun accent(c: Context): Int = prefs(c).getInt("accent", 0xFF00CC6A.toInt())

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t).toInt() and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun onColor(c: Int): Color {
        val r = ((c shr 16) and 0xFF) / 255.0; val g = ((c shr 8) and 0xFF) / 255.0; val b = (c and 0xFF) / 255.0
        return if (0.2126 * r + 0.7152 * g + 0.0722 * b > 0.55) Color.Black else Color.White
    }

    /** Windows 11 Fluent colours: Mica background, layered cards, the user's accent. */
    fun scheme(c: Context, dark: Boolean): ColorScheme {
        val acc = accent(c)
        val mica = if (dark) 0xFF202020.toInt() else 0xFFF3F3F3.toInt()
        val layer = if (dark) 0xFF2B2B2B.toInt() else 0xFFFBFBFB.toInt()
        val layerAlt = if (dark) 0xFF323232.toInt() else 0xFFFFFFFF.toInt()
        val fg = if (dark) 0xFFFFFFFF.toInt() else 0xFF1B1B1B.toInt()
        val dim = if (dark) 0xFFC5C5C5.toInt() else 0xFF5F5F5F.toInt()
        val primary = if (dark) mix(acc, 0xFFFFFFFF.toInt(), 0.28f) else mix(acc, 0xFF000000.toInt(), 0.18f)
        val container = mix(acc, mica, if (dark) 0.72f else 0.80f)
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = Color(primary), onPrimary = onColor(primary),
            primaryContainer = Color(container), onPrimaryContainer = Color(fg),
            inversePrimary = Color(acc),
            secondary = Color(primary), onSecondary = onColor(primary),
            secondaryContainer = Color(mix(layerAlt, acc, 0.14f)), onSecondaryContainer = Color(fg),
            tertiary = Color(primary), onTertiary = onColor(primary),
            tertiaryContainer = Color(container), onTertiaryContainer = Color(fg),
            background = Color(mica), onBackground = Color(fg),
            surface = Color(mica), onSurface = Color(fg),
            surfaceVariant = Color(layerAlt), onSurfaceVariant = Color(dim),
            surfaceTint = Color.Transparent,
            surfaceDim = Color(mica), surfaceBright = Color(layerAlt),
            surfaceContainerLowest = Color(mica), surfaceContainerLow = Color(layer),
            surfaceContainer = Color(layer), surfaceContainerHigh = Color(layerAlt),
            surfaceContainerHighest = Color(mix(layerAlt, if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), 0.05f)),
            outline = Color(if (dark) 0x33FFFFFF else 0x29000000),
            outlineVariant = Color(if (dark) 0x18FFFFFF else 0x14000000),
            error = Color(if (dark) 0xFFFF99A4.toInt() else 0xFFC42B1C.toInt()),
        )
    }

    /** Fluent corners: 4dp controls, 8dp cards and dialogs. */
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(8.dp),
        extraLarge = RoundedCornerShape(8.dp),
    )
}
