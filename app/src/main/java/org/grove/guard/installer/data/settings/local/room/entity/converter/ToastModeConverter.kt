// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room.entity.converter

import androidx.room3.ColumnTypeConverter
import org.grove.guard.installer.domain.settings.model.config.ToastMode

object ToastModeConverter {
    @ColumnTypeConverter
    fun fromToastMode(mode: ToastMode): Int = mode.value

    @ColumnTypeConverter
    fun toToastMode(value: Int): ToastMode = ToastMode.fromValue(value)
}
