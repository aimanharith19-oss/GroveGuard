// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.core.env

import org.grove.guard.installer.BuildConfig
import org.grove.guard.installer.core.device.model.Level

object AppConfig {
    val LEVEL: Level = when (BuildConfig.BUILD_LEVEL) {
        1 -> Level.PREVIEW
        2 -> Level.STABLE
        else -> Level.UNSTABLE
    }

    const val OFFICIAL_PACKAGE_NAME = "org.grove.guard.installer.x.revived"
    val isDebug: Boolean = BuildConfig.DEBUG
    const val VERSION_NAME: String = BuildConfig.VERSION_NAME
    const val VERSION_CODE: Int = BuildConfig.VERSION_CODE

    val isRespectPlatformInstallPolicyAvailable = LEVEL == Level.UNSTABLE
    val isLogEnabled = LEVEL == Level.PREVIEW || LEVEL == Level.UNSTABLE || isDebug
}
