// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import org.grove.guard.installer.data.settings.local.datastore.AppDataStore
import org.grove.guard.installer.data.settings.local.room.DatabaseInitializer
import org.grove.guard.installer.data.settings.local.room.InstallerRoom
import org.grove.guard.installer.data.settings.provider.PrivilegedProviderImpl
import org.grove.guard.installer.data.settings.provider.SystemAppProviderImpl
import org.grove.guard.installer.data.settings.provider.SystemEnvProviderImpl
import org.grove.guard.installer.data.settings.provider.ThemeStateProviderImpl
import org.grove.guard.installer.data.settings.repository.AppRepositoryImpl
import org.grove.guard.installer.data.settings.repository.AppSettingsRepositoryImpl
import org.grove.guard.installer.data.settings.repository.BackupRepositoryImpl
import org.grove.guard.installer.data.settings.repository.ConfigRepositoryImpl
import org.grove.guard.installer.data.settings.repository.OperationHistoryRepositoryImpl
import org.grove.guard.installer.domain.history.repository.OperationHistoryRepository
import org.grove.guard.installer.domain.history.usecase.RecordOperationHistoryUseCase
import org.grove.guard.installer.domain.settings.provider.PrivilegedProvider
import org.grove.guard.installer.domain.settings.provider.SystemAppProvider
import org.grove.guard.installer.domain.settings.provider.SystemEnvProvider
import org.grove.guard.installer.domain.settings.provider.ThemeStateProvider
import org.grove.guard.installer.domain.settings.repository.AppRepository
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository
import org.grove.guard.installer.domain.settings.repository.BackupRepository
import org.grove.guard.installer.domain.settings.repository.ConfigRepository
import org.grove.guard.installer.domain.settings.usecase.backup.ExportBackupUseCase
import org.grove.guard.installer.domain.settings.usecase.backup.ParseBackupUseCase
import org.grove.guard.installer.domain.settings.usecase.backup.PrepareBackupRestoreUseCase
import org.grove.guard.installer.domain.settings.usecase.backup.RestoreBackupUseCase
import org.grove.guard.installer.domain.settings.usecase.backup.ValidateBackupUseCase
import org.grove.guard.installer.domain.settings.usecase.config.DeleteConfigWithScopesUseCase
import org.grove.guard.installer.domain.settings.usecase.config.GetConfigDraftUseCase
import org.grove.guard.installer.domain.settings.usecase.config.GetResolvedConfigUseCase
import org.grove.guard.installer.domain.settings.usecase.config.RestoreDeletedConfigSnapshotUseCase
import org.grove.guard.installer.domain.settings.usecase.config.SaveConfigUseCase
import org.grove.guard.installer.domain.settings.usecase.config.ToggleAppTargetConfigUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.GetPackageUidUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.ManagePackageListUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.ManageSharedUidListUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.SetLauncherIconUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.ToggleUninstallFlagUseCase
import org.grove.guard.installer.domain.settings.usecase.settings.UpdateSettingUseCase
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

val settingsModule = module {
    // Room
    single { InstallerRoom.createInstance() }

    single { get<InstallerRoom>().appDao }
    single { get<InstallerRoom>().configDao }
    single { get<InstallerRoom>().operationHistoryDao }

    singleOf(::AppRepositoryImpl) { bind<AppRepository>() }
    singleOf(::ConfigRepositoryImpl) { bind<ConfigRepository>() }
    singleOf(::OperationHistoryRepositoryImpl) { bind<OperationHistoryRepository>() }
    singleOf(::BackupRepositoryImpl) { bind<BackupRepository>() }

    single(createdAtStart = true) {
        DatabaseInitializer(
            configRepository = get(),
            appScope = get(named("AppScope")),
        )
    }

    // DataStore
    single<DataStore<Preferences>> {
        PreferenceDataStoreFactory.create(
            migrations = listOf(
                SharedPreferencesMigration(androidContext(), "app"),
            ),
        ) {
            androidContext().preferencesDataStoreFile("app_settings")
        }
    }

    singleOf(::AppDataStore)

    single<AppSettingsRepository> {
        AppSettingsRepositoryImpl(
            appDataStore = get(),
            capabilityProvider = get(),
            appScope = get(named("AppScope")),
        )
    }

    // Providers
    singleOf(::SystemEnvProviderImpl) { bind<SystemEnvProvider>() }
    singleOf(::SystemAppProviderImpl) { bind<SystemAppProvider>() }
    singleOf(::PrivilegedProviderImpl) { bind<PrivilegedProvider>() }
    single<ThemeStateProvider> {
        ThemeStateProviderImpl(
            appSettingsRepo = get<AppSettingsRepository>(),
            appScope = get(named("AppScope")),
        )
    }

    // UseCases
    factoryOf(::GetResolvedConfigUseCase)
    factoryOf(::GetConfigDraftUseCase)
    factoryOf(::SaveConfigUseCase)
    factoryOf(::DeleteConfigWithScopesUseCase)
    factoryOf(::RestoreDeletedConfigSnapshotUseCase)
    factoryOf(::ExportBackupUseCase)
    factoryOf(::ParseBackupUseCase)
    factoryOf(::ValidateBackupUseCase)
    factoryOf(::PrepareBackupRestoreUseCase)
    factoryOf(::RestoreBackupUseCase)
    factoryOf(::UpdateSettingUseCase)
    factoryOf(::ToggleUninstallFlagUseCase)
    factoryOf(::SetLauncherIconUseCase)
    factoryOf(::ToggleAppTargetConfigUseCase)
    factoryOf(::ManagePackageListUseCase)
    factoryOf(::ManageSharedUidListUseCase)
    factoryOf(::GetPackageUidUseCase)
    factoryOf(::RecordOperationHistoryUseCase)
}
