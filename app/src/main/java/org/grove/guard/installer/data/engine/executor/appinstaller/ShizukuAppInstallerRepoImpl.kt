// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.data.engine.executor.appinstaller

import android.content.Context
import android.os.IBinder
import org.grove.guard.installer.core.reflection.ReflectionProvider
import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider
import org.grove.guard.installer.domain.privileged.provider.PostInstallTaskProvider
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository
import org.grove.guard.installer.framework.privileged.core.execution.authorization.requireShizukuPermissionGranted
import rikka.shizuku.ShizukuBinderWrapper

open class ShizukuAppInstallerRepoImpl(
    context: Context,
    reflect: ReflectionProvider,
    capabilityProvider: DeviceCapabilityProvider,
    postInstallTaskProvider: PostInstallTaskProvider,
    appSettingsRepo: AppSettingsRepository,
) : IBinderAppInstallerRepoImpl(context, reflect, capabilityProvider, postInstallTaskProvider, appSettingsRepo) {
    override suspend fun iBinderWrapper(iBinder: IBinder): IBinder = requireShizukuPermissionGranted { ShizukuBinderWrapper(iBinder) }
}
