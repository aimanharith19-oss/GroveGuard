// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.preferred.uninstaller

import org.grove.guard.installer.domain.settings.model.config.Authorizer

data class UninstallerSettingsState(
    val authorizer: Authorizer = Authorizer.None,
    val uninstallFlags: Int = 0,
    val uninstallerRequireBiometricAuth: Boolean = false,
)
