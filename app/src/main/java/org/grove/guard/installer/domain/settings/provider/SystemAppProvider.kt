// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.provider

import org.grove.guard.installer.domain.settings.model.app.InstalledAppTarget

interface SystemAppProvider {
    suspend fun getInstalledApps(): List<InstalledAppTarget>
}
