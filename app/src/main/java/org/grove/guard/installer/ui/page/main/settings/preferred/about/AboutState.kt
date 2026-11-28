// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.preferred.about

import androidx.compose.ui.graphics.ImageBitmap
import org.grove.guard.installer.domain.settings.model.config.Authorizer

data class AboutState(
    val authorizer: Authorizer = Authorizer.None,
    val hasUpdate: Boolean = false,
    val remoteVersion: String = "",
    val enableFileLogging: Boolean = false,
    val appIcon: ImageBitmap? = null,
)
