// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room.entity.converter

import androidx.room3.ColumnTypeConverter
import org.grove.guard.installer.domain.settings.model.config.InstallRequesterMode

object InstallRequesterModeConverter {
    @ColumnTypeConverter
    fun fromInstallRequesterMode(mode: InstallRequesterMode): Int = mode.value

    @ColumnTypeConverter
    fun toInstallRequesterMode(value: Int): InstallRequesterMode = InstallRequesterMode.entries.find { it.value == value } ?: InstallRequesterMode.Disable
}
