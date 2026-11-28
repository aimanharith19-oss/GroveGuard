// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.di.init

import org.grove.guard.installer.di.coreModule
import org.grove.guard.installer.di.serializationModule

val processModules = listOf(
    serializationModule,
    coreModule,
)
