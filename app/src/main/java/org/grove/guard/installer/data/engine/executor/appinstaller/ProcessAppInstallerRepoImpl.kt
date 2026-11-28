// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.data.engine.executor.appinstaller

import android.content.Context
import android.content.pm.PackageInfo
import android.os.IBinder
import org.grove.guard.installer.core.reflection.ReflectionProvider
import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider
import org.grove.guard.installer.domain.engine.model.install.InstallEntity
import org.grove.guard.installer.domain.engine.model.install.InstallMetadata
import org.grove.guard.installer.domain.engine.model.install.InstallPhase
import org.grove.guard.installer.domain.engine.model.install.InstallWriteProgress
import org.grove.guard.installer.domain.privileged.provider.PostInstallTaskProvider
import org.grove.guard.installer.domain.settings.model.config.Authorizer
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.repository.AppSettingsRepository
import org.grove.guard.installer.framework.privileged.core.execution.authorization.requireCustomizeAuthorizer
import org.grove.guard.installer.framework.privileged.core.infrastructure.process.AppProcessTerminal
import org.grove.guard.installer.framework.privileged.core.infrastructure.process.SHELL_SH
import org.grove.guard.installer.framework.privileged.core.infrastructure.process.ShellCommand
import org.grove.guard.installer.framework.privileged.core.infrastructure.recycler.ProcessHookRecycler
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf

class ProcessAppInstallerRepoImpl(
    context: Context,
    reflect: ReflectionProvider,
    capabilityProvider: DeviceCapabilityProvider,
    postInstallTaskProvider: PostInstallTaskProvider,
    appSettingsRepo: AppSettingsRepository,
) : IBinderAppInstallerRepoImpl(context, reflect, capabilityProvider, postInstallTaskProvider, appSettingsRepo) {
    private var localService: ProcessHookRecycler.HookedUserService? = null

    override suspend fun doInstallWork(
        config: ConfigModel,
        entities: List<InstallEntity>,
        metadata: InstallMetadata,
        respectPlatformInstallPolicy: Boolean,
        blacklist: List<String>,
        sharedUserIdBlacklist: List<String>,
        sharedUserIdExemption: List<String>,
        onProgress: suspend (InstallWriteProgress) -> Unit,
        onPhaseChanged: suspend (InstallPhase) -> Unit,
    ) = runWithProcess(config) {
        super.doInstallWork(
            config,
            entities,
            metadata,
            respectPlatformInstallPolicy,
            blacklist,
            sharedUserIdBlacklist,
            sharedUserIdExemption,
            onProgress,
            onPhaseChanged,
        )
    }

    override suspend fun getUninstallPackageInfo(config: ConfigModel, packageName: String, userId: Int, flags: Long): PackageInfo = runWithProcess(config) {
        super.getUninstallPackageInfo(config, packageName, userId, flags)
    }

    override suspend fun doUninstallWork(config: ConfigModel, packageName: String, userId: Int) = runWithProcess(config) {
        super.doUninstallWork(config, packageName, userId)
    }

    override suspend fun approveSession(config: ConfigModel, sessionId: Int, granted: Boolean) = runWithProcess(config) {
        super.approveSession(config, sessionId, granted)
    }

    override suspend fun iBinderWrapper(iBinder: IBinder): IBinder {
        val service = localService
            ?: throw IllegalStateException(
                "Service is null in iBinderWrapper. " +
                    "Make sure doInstallWork/doUninstallWork calls are properly scoped.",
            )

        return service.binderWrapper(iBinder)
    }

    override suspend fun doFinishWork(config: ConfigModel, entities: List<InstallEntity>, result: Result<Unit>) {
        super.doFinishWork(config, entities, result)
    }

    private suspend fun <T> runWithProcess(
        config: ConfigModel,
        rootTerminal: AppProcessTerminal = AppProcessTerminal.Root,
        block: suspend () -> T,
    ): T {
        val terminal = when (config.authorizer) {
            Authorizer.Root -> rootTerminal

            Authorizer.Customize -> AppProcessTerminal.Customize(
                ShellCommand.parse(requireCustomizeAuthorizer(config.customizeAuthorizer)),
            )

            else -> AppProcessTerminal.Customize(ShellCommand.of(SHELL_SH))
        }

        val handle = GlobalContext.get().get<ProcessHookRecycler> { parametersOf(terminal) }.make()

        return try {
            localService = handle.entity
            block()
        } finally {
            localService = null
            handle.recycle()
        }
    }
}
