// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.di.init

import org.grove.guard.installer.di.coreModule
import org.grove.guard.installer.di.deviceModule
import org.grove.guard.installer.di.engineModule
import org.grove.guard.installer.di.initModule
import org.grove.guard.installer.di.installerModule
import org.grove.guard.installer.di.networkModule
import org.grove.guard.installer.di.packageUpdateModule
import org.grove.guard.installer.di.privilegedModule
import org.grove.guard.installer.di.serializationModule
import org.grove.guard.installer.di.settingsModule
import org.grove.guard.installer.di.updateModule
import org.grove.guard.installer.di.viewModelModule

val appModules = listOf(
    viewModelModule,
    serializationModule,
    installerModule,
    coreModule,
    packageUpdateModule,
    settingsModule,
    engineModule,
    networkModule,
    updateModule,
    deviceModule,
    initModule,
    privilegedModule,
)
