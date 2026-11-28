// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.exception

import org.grove.guard.installer.core.exception.InstallerException
import org.grove.guard.installer.domain.engine.model.error.UninstallErrorType

/**
 * Unified exception for all uninstallation failures.
 */
class UninstallException(val errorType: UninstallErrorType, message: String) : InstallerException(message) {
    override fun getStringResId(): Int = errorType.stringResId
}
