// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.provider

import org.grove.guard.installer.domain.engine.model.packageinfo.InstalledModuleInfo
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.preferences.RootMode

interface InstalledModuleInfoProvider {
    suspend fun list(config: ConfigModel, rootMode: RootMode): List<InstalledModuleInfo>
}
