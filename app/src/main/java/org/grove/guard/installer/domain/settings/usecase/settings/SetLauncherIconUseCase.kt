// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.usecase.settings

import org.grove.guard.installer.domain.settings.provider.SystemEnvProvider
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository
import org.grove.guard.installer.domain.settings.repository.BooleanSetting

class SetLauncherIconUseCase(
    private val appSettingsRepo: AppSettingsRepository,
    private val systemEnvProvider: SystemEnvProvider,
) {
    suspend operator fun invoke(show: Boolean) {
        appSettingsRepo.putBoolean(BooleanSetting.ShowLauncherIcon, show)
        systemEnvProvider.setLauncherAliasEnabled(show)
    }
}
