// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.session.exception

import org.grove.guard.installer.core.exception.InstallerException
import org.grove.guard.installer.domain.session.model.ResolveErrorType

/**
 * Unified exception for all resolve-phase failures.
 */
class ResolveException(val errorType: ResolveErrorType, message: String? = null, cause: Throwable? = null) : InstallerException(message, cause) {
    override fun getStringResId() = errorType.stringResId
}
