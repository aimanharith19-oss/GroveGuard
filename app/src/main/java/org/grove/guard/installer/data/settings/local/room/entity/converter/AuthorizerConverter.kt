// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room.entity.converter

import androidx.room3.ColumnTypeConverter
import org.grove.guard.installer.domain.settings.model.config.Authorizer

object AuthorizerConverter {
    @ColumnTypeConverter
    fun revert(value: String?): Authorizer {
        if (value == null) return Authorizer.Shizuku
        return Authorizer.entries.find { it.value == value } ?: Authorizer.Shizuku
    }

    @ColumnTypeConverter
    fun convert(value: Authorizer): String = value.value
}
