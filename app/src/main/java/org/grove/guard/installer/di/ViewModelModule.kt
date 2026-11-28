// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.di

import org.grove.guard.installer.domain.session.repository.InstallerSessionRepository
import org.grove.guard.installer.ui.page.main.installer.InstallerViewModel
import org.grove.guard.installer.ui.page.main.settings.SettingsSharedViewModel
import org.grove.guard.installer.ui.page.main.settings.config.all.AllViewModel
import org.grove.guard.installer.ui.page.main.settings.config.apply.ApplyViewModel
import org.grove.guard.installer.ui.page.main.settings.config.edit.EditViewModel
import org.grove.guard.installer.ui.page.main.settings.history.HistoryViewModel
import org.grove.guard.installer.ui.page.main.settings.home.HomePageViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.PreferredViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.about.AboutViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.installer.InstallerSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.installer.authorizer.AuthorizerCustViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.installer.dialog.DialogSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.installer.notification.NotificationSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.lab.LabSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.network.NetworkSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.theme.ThemeSettingsViewModel
import org.grove.guard.installer.ui.page.main.settings.preferred.uninstaller.UninstallerSettingsViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val viewModelModule = module {
    viewModelOf(::SettingsSharedViewModel)
    viewModelOf(::HomePageViewModel)
    viewModelOf(::AllViewModel)
    viewModelOf(::HistoryViewModel)
    viewModelOf(::PreferredViewModel)
    viewModelOf(::ThemeSettingsViewModel)
    viewModelOf(::InstallerSettingsViewModel)
    viewModelOf(::AuthorizerCustViewModel)
    viewModelOf(::DialogSettingsViewModel)
    viewModelOf(::NotificationSettingsViewModel)
    viewModelOf(::UninstallerSettingsViewModel)
    viewModelOf(::LabSettingsViewModel)
    viewModelOf(::NetworkSettingsViewModel)
    viewModelOf(::AboutViewModel)

    viewModel { (session: InstallerSessionRepository) ->
        InstallerViewModel(
            session = session,
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    }

    viewModel { (id: Long) ->
        ApplyViewModel(
            id = id,
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    }

    viewModel { (id: Long?) ->
        EditViewModel(
            id = id,
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    }
}
