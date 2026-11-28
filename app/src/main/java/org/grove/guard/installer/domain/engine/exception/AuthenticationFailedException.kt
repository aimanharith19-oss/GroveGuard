// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.exception

import org.grove.guard.installer.R
import org.grove.guard.installer.core.exception.InstallerException

class AuthenticationFailedException : InstallerException {
    constructor() : super()

    constructor(message: String?) : super(message)

    override fun getStringResId() = R.string.exception_authentication_failed
}
