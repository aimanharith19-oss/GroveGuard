// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.engine.executor.appinstaller

import android.content.Context
import android.os.IBinder
import org.grove.guard.installer.core.reflection.ReflectionProvider
import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider
import org.grove.guard.installer.domain.privileged.provider.PostInstallTaskProvider
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository

class SystemAppInstallerRepoImpl(
    context: Context,
    reflect: ReflectionProvider,
    capabilityProvider: DeviceCapabilityProvider,
    postInstallTaskProvider: PostInstallTaskProvider,
    appSettingsRepo: AppSettingsRepository,
) : IBinderAppInstallerRepoImpl(context, reflect, capabilityProvider, postInstallTaskProvider, appSettingsRepo) {
    override suspend fun iBinderWrapper(iBinder: IBinder): IBinder = iBinder
}
