// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room.entity.converter

import androidx.room3.ColumnTypeConverter
import org.grove.guard.installer.domain.settings.model.config.InstallMode

object InstallModeConverter {
    @ColumnTypeConverter
    fun revert(value: String?): InstallMode = (
        if (value != null) {
            InstallMode.entries.find { it.value == value }
        } else {
            null
        }
        ) ?: InstallMode.Dialog

    @ColumnTypeConverter
    fun convert(value: InstallMode): String = value.value
}
