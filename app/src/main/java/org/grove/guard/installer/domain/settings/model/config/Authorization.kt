// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.model.config

import androidx.annotation.StringRes
import org.grove.guard.installer.R

/**
 * Define Authorizers used by InstallerX
 */
enum class Authorizer(val value: String, @field:StringRes val displayNameRes: Int) {
    Global("global", R.string.config_authorizer_global),
    None("none", R.string.config_authorizer_none),
    Root("root", R.string.config_authorizer_root),
    Dhizuku("dhizuku", R.string.config_authorizer_dhizuku),
    Customize("customize", R.string.config_authorizer_customize),
    ;

    companion object {
        /** "shizuku" was saved by older versions: Android's own install screen takes over. */
        fun fromValueOrDefault(value: String) = if (value == "shizuku") None else entries.find { it.value == value } ?: Global
    }
}
