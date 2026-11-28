// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.settings.provider

import android.content.ComponentName
import android.content.Context
import org.grove.guard.installer.core.app.ActivityContracts
import org.grove.guard.installer.domain.privileged.provider.AppOpsProvider
import org.grove.guard.installer.domain.settings.model.config.Authorizer
import org.grove.guard.installer.domain.settings.provider.PrivilegedProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PrivilegedProviderImpl(private val context: Context, private val appOpsProvider: AppOpsProvider) : PrivilegedProvider {
    override suspend fun setAdbVerify(authorizer: Authorizer, customizeAuthorizer: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            appOpsProvider.setAdbVerifyEnabled(authorizer, customizeAuthorizer, enabled)
        }
    }

    override suspend fun setDefaultInstaller(authorizer: Authorizer, customizeAuthorizer: String, lock: Boolean) {
        withContext(Dispatchers.IO) {
            val component = ComponentName(context.packageName, ActivityContracts.INSTALLER_ACTIVITY)
            appOpsProvider.setDefaultInstaller(authorizer, customizeAuthorizer, component, lock)
        }
    }
}
