// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.usecase.config

import org.grove.guard.installer.domain.settings.model.config.Authorizer
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.config.InstallRequesterMode
import org.grove.guard.installer.domain.settings.provider.SystemEnvProvider
import org.grove.guard.installer.domain.settings.repository.ConfigRepository

class GetConfigDraftUseCase(private val configRepo: ConfigRepository, private val systemEnvProvider: SystemEnvProvider) {
    suspend operator fun invoke(id: Long?, globalAuthorizer: Authorizer): ConfigModel {
        // Ensure device-specific optimal presets (e.g., Xiaomi) are applied for new configs.
        var model = id?.let { configRepo.find(it) } ?: ConfigModel.generateOptimalDefault().copy(name = "")

        if (model.installRequesterMode == InstallRequesterMode.Custom && !model.installRequester.isNullOrEmpty()) {
            val uid = systemEnvProvider.getPackageUid(model.installRequester)
            model = model.copy(callingFromUid = uid)
        }

        return model
    }
}
