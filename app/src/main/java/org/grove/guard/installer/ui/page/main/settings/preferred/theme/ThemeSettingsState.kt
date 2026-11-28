// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.preferred.theme

import android.os.Build
import androidx.compose.ui.graphics.Color
import org.grove.guard.installer.domain.settings.model.preferences.PredictiveBackAnimation
import org.grove.guard.installer.domain.settings.model.preferences.PredictiveBackExitDirection
import org.grove.guard.installer.domain.settings.model.preferences.theme.PaletteStyle
import org.grove.guard.installer.domain.settings.model.preferences.theme.ThemeColorSpec
import org.grove.guard.installer.domain.settings.model.preferences.theme.ThemeMode
import org.grove.guard.installer.ui.theme.material.PresetColors
import org.grove.guard.installer.ui.theme.material.RawColor

data class ThemeSettingsState(
    val showMiuixUI: Boolean = false,
    val useBlur: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useAmoled: Boolean = false,
    val paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    val colorSpec: ThemeColorSpec = ThemeColorSpec.SPEC_2025,
    val useDynamicColor: Boolean = true,
    val useMiuixOs4: Boolean = false,
    val useMiuixMonet: Boolean = false,
    val useAppleFloatingBar: Boolean = false,
    val seedColor: Color = PresetColors[0].color,
    val availableColors: List<RawColor> = PresetColors,
    val useDynColorFollowPkgIcon: Boolean = false,
    val useDynColorFollowPkgIconForLiveActivity: Boolean = false,
    val preferSystemIcon: Boolean = false,
    val showLiveActivity: Boolean = false,
    val predictiveBackAnimation: PredictiveBackAnimation = PredictiveBackAnimation.None,
    val predictiveBackExitDirection: PredictiveBackExitDirection = PredictiveBackExitDirection.FOLLOW_GESTURE,
)
