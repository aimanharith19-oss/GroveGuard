// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.engine.repository

import org.grove.guard.installer.data.engine.executor.moduleinstaller.LocalModuleInstallerRepoImpl
import org.grove.guard.installer.data.engine.executor.moduleinstaller.ShizukuModuleInstallerRepoImpl
import org.grove.guard.installer.data.engine.parser.ModuleSourceMaterializer
import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider
import org.grove.guard.installer.domain.engine.exception.ModuleInstallException
import org.grove.guard.installer.domain.engine.model.error.ModuleInstallErrorType
import org.grove.guard.installer.domain.engine.model.packageinfo.AppEntity
import org.grove.guard.installer.domain.engine.repository.ModuleInstallerRepository
import org.grove.guard.installer.domain.privileged.exception.PrivilegedException
import org.grove.guard.installer.domain.privileged.model.PrivilegedErrorType
import org.grove.guard.installer.domain.settings.model.config.Authorizer
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.preferences.RootMode
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import timber.log.Timber

class ModuleInstallerRepositoryImpl internal constructor(
    private val deviceCapabilityProvider: DeviceCapabilityProvider,
    private val moduleSourceMaterializer: ModuleSourceMaterializer,
) : ModuleInstallerRepository {
    override fun doInstallWork(
        config: ConfigModel,
        module: AppEntity.ModuleEntity,
        useRoot: Boolean,
        rootMode: RootMode,
    ): Flow<String> {
        // 1. Select the appropriate repository implementation
        val repo = when (config.authorizer) {
            Authorizer.Root,
            Authorizer.Customize,
            -> LocalModuleInstallerRepoImpl()

            // Shizuku MUST use the Remote implementation
            Authorizer.Shizuku -> ShizukuModuleInstallerRepoImpl(deviceCapabilityProvider)

            Authorizer.None -> {
                if (deviceCapabilityProvider.isSystemApp && useRoot) {
                    LocalModuleInstallerRepoImpl()
                } else {
                    null // Signal that no session is available
                }
            }

            else -> null
        }

        // 2. Handle unsupported authorizers immediately
        if (repo == null) {
            return flow {
                throw ModuleInstallException(
                    errorType = ModuleInstallErrorType.INCOMPATIBLE_AUTHORIZER,
                    message = "Module installation is not supported with the '${config.authorizer.name}' authorizer.",
                )
            }
        }

        // 3. Materialize only when this installation flow is collected, after user confirmation.
        return flow {
            var temporaryModuleFile: File? = null
            try {
                val installData = withContext(Dispatchers.IO) {
                    moduleSourceMaterializer.materializeForInstall(module.data)
                }
                if (installData !== module.data) {
                    temporaryModuleFile = File(installData.path)
                }
                emitAll(repo.doInstallWork(config, module.copy(data = installData), useRoot, rootMode))
            } catch (e: IllegalStateException) {
                if (repo is ShizukuModuleInstallerRepoImpl && e.message?.contains("binder") == true) {
                    throw PrivilegedException(
                        errorType = PrivilegedErrorType.SHIZUKU_NOT_WORK,
                        message = "Shizuku service connection lost.",
                        cause = e,
                    )
                } else {
                    throw e
                }
            } finally {
                temporaryModuleFile?.let { file ->
                    if (!file.delete() && file.exists()) {
                        Timber.w("Unable to delete materialized module file: ${file.path}")
                    }
                }
            }
        }
    }
}
