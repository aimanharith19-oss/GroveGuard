// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.usecase.config

import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.config.DeletedConfigSnapshot
import org.grove.guard.installer.domain.settings.repository.ConfigRepository

class DeleteConfigWithScopesUseCase(private val configRepo: ConfigRepository) {
    suspend operator fun invoke(model: ConfigModel): DeletedConfigSnapshot = configRepo.deleteWithScopes(model)
}
