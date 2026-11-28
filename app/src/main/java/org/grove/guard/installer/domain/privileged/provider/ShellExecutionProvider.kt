// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.privileged.provider

import org.grove.guard.installer.domain.settings.model.config.ConfigModel

interface ShellExecutionProvider {
    suspend fun executeCommandArray(config: ConfigModel, command: Array<String>): String
}
