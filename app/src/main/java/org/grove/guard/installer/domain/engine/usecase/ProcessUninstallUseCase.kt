// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.usecase

import org.grove.guard.installer.domain.engine.provider.InstalledAppInfoProvider
import org.grove.guard.installer.domain.engine.repository.AppInstallerRepository
import org.grove.guard.installer.domain.history.model.InstallMethod
import org.grove.guard.installer.domain.history.model.OperationHistoryModel
import org.grove.guard.installer.domain.history.model.OperationStatus
import org.grove.guard.installer.domain.history.model.OperationType
import org.grove.guard.installer.domain.history.model.VersionChange
import org.grove.guard.installer.domain.history.usecase.RecordOperationHistoryUseCase
import org.grove.guard.installer.domain.history.usecase.historyErrorSummary
import org.grove.guard.installer.domain.history.usecase.historyErrorType
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import timber.log.Timber

/**
 * UseCase for executing the uninstallation of a package.
 */
class ProcessUninstallUseCase(
    private val appInstaller: AppInstallerRepository,
    private val installedAppInfoProvider: InstalledAppInfoProvider,
    private val recordOperationHistory: RecordOperationHistoryUseCase,
) {
    /**
     * Executes the uninstallation work.
     */
    suspend operator fun invoke(config: ConfigModel, packageName: String, userId: Int) {
        val installed = installedAppInfoProvider.getByPackageName(packageName)
        val result = runCatching {
            appInstaller.doUninstallWork(config, packageName, userId)
        }

        runCatching {
            recordOperationHistory(
                OperationHistoryModel(
                    operationType = OperationType.UNINSTALL,
                    status = if (result.isSuccess) OperationStatus.SUCCESS else OperationStatus.FAILED,
                    packageName = packageName,
                    appLabel = installed?.label,
                    isFreshInstall = null,
                    versionChange = VersionChange.UNKNOWN,
                    oldVersionName = installed?.versionName,
                    oldVersionCode = installed?.versionCode,
                    newVersionName = null,
                    newVersionCode = null,
                    initiatorPackageName = config.initiatorPackageName,
                    installMethod = InstallMethod.PACKAGE_MANAGER,
                    authorizer = config.authorizer,
                    installMode = config.installMode,
                    errorSummary = result.exceptionOrNull()?.historyErrorSummary(),
                    errorType = result.exceptionOrNull()?.historyErrorType(),
                ),
            )
        }.onFailure { e ->
            Timber.e(e, "Failed to record uninstall history for $packageName")
        }

        result.onFailure { throw it }
    }
}
