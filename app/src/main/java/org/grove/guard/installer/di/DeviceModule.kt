// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.di

import org.grove.guard.installer.data.device.provider.AndroidPermissionChecker
import org.grove.guard.installer.data.device.provider.AppInfoProviderImpl
import org.grove.guard.installer.data.device.provider.DeviceCapabilityProviderImpl
import org.grove.guard.installer.domain.device.provider.AppInfoProvider
import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider
import org.grove.guard.installer.domain.device.provider.PermissionChecker
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.createdAtStart
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val deviceModule = module {
    singleOf(::AndroidPermissionChecker) { bind<PermissionChecker>() }
    singleOf(::AppInfoProviderImpl) { bind<AppInfoProvider>() }
    singleOf(::DeviceCapabilityProviderImpl) {
        bind<DeviceCapabilityProvider>()
        createdAtStart()
    }
}
