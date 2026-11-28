// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.di

import org.grove.guard.installer.data.session.manager.InstallerSessionManagerImpl
import org.grove.guard.installer.data.session.repository.InstallerSessionRepositoryImpl
import org.grove.guard.installer.data.session.resolver.ConfigResolver
import org.grove.guard.installer.data.session.resolver.UnarchiveResolver
import org.grove.guard.installer.data.session.resolver.UninstallResolver
import org.grove.guard.installer.domain.notification.SessionNotifier
import org.grove.guard.installer.domain.session.repository.InstallerSessionManager
import org.grove.guard.installer.domain.session.repository.InstallerSessionRepository
import org.grove.guard.installer.framework.notification.SessionNotifierImpl
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val installerModule = module {
    singleOf(::InstallerSessionManagerImpl) {
        bind<InstallerSessionManager>()
    }

    factoryOf(::SessionNotifierImpl) { bind<SessionNotifier>() }
    factory<InstallerSessionRepository> { (id: String, onClose: () -> Unit) ->
        InstallerSessionRepositoryImpl(
            id = id,
            onClose = onClose,
        )
    }
    factoryOf(::ConfigResolver)
    factoryOf(::UninstallResolver)
    factoryOf(::UnarchiveResolver)
}
