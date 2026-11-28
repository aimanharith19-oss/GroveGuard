// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.di

import org.grove.guard.installer.util.cache.AutoCacheSweeper
import org.grove.guard.installer.util.timber.LogController
import org.koin.core.module.dsl.createdAtStart
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val initModule = module {
    singleOf(::LogController) { createdAtStart() }
    singleOf(::AutoCacheSweeper) { createdAtStart() }
}
