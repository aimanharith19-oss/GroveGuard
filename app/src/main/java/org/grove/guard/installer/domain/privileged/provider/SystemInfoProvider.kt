// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.privileged.provider

import android.os.Bundle
import org.grove.guard.installer.domain.settings.model.config.Authorizer

interface SystemInfoProvider {
    suspend fun getUsers(authorizer: Authorizer, customizeAuthorizer: String = ""): Map<Int, String>
    suspend fun getSessionDetails(authorizer: Authorizer, sessionId: Int): Bundle?
}
