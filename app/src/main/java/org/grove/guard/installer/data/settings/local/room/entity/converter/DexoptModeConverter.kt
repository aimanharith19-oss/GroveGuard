// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room.entity.converter

import androidx.room3.ColumnTypeConverter
import org.grove.guard.installer.domain.settings.model.config.DexoptMode

object DexoptModeConverter {
    @ColumnTypeConverter
    @JvmStatic
    fun revert(value: String): DexoptMode = DexoptMode.entries.firstOrNull { it.value == value } ?: DexoptMode.SpeedProfile

    @ColumnTypeConverter
    @JvmStatic
    fun convert(value: DexoptMode): String = value.value
}
