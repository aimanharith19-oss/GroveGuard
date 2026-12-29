// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.framework.privileged.core.execution.dispatcher

import org.grove.guard.installer.IPrivilegedService
import org.grove.guard.installer.di.RecyclerNames
import org.grove.guard.installer.domain.settings.model.config.Authorizer
import org.grove.guard.installer.framework.privileged.core.execution.authorization.requireCustomizeAuthorizer
import org.grove.guard.installer.framework.privileged.core.execution.runtime.DefaultPrivilegedService
import org.grove.guard.installer.framework.privileged.core.infrastructure.lifecycle.Recyclable
import org.grove.guard.installer.framework.privileged.core.infrastructure.lifecycle.RecyclerManager
import org.grove.guard.installer.framework.privileged.core.infrastructure.lifecycle.UserService
import org.grove.guard.installer.framework.privileged.core.infrastructure.process.AppProcessTerminal
import org.grove.guard.installer.framework.privileged.core.infrastructure.process.ShellCommand
import org.grove.guard.installer.framework.privileged.core.infrastructure.recycler.ProcessUserServiceRecycler
import org.koin.core.context.GlobalContext
import timber.log.Timber

private const val TAG = "PrivilegedService"

private class DefaultUserService(override val privileged: IPrivilegedService) : UserService {
    override fun close() {}
}

fun useUserService(
    isSystemApp: Boolean,
    authorizer: Authorizer,
    customizeAuthorizer: String = "",
    special: (() -> AppProcessTerminal?)? = null,
    action: (UserService) -> Unit,
) {
    val fallbackPrivileged = if (isSystemApp) {
        DefaultPrivilegedService.system()
    } else {
        DefaultPrivilegedService.userService()
    }

    if (authorizer == Authorizer.None) {
        if (isSystemApp) {
            Timber.tag(TAG).d("Running as System App with None Authorizer. Executing direct calls.")
            action.invoke(DefaultUserService(fallbackPrivileged))
        } else {
            Timber.tag(TAG).w("Authorizer is None but not running as System App. Privileged action skipped.")
        }
        return
    }

    if (authorizer == Authorizer.Dhizuku) {
        Timber.tag(TAG).w("Dhizuku has no remote UserService path for this operation.")
        return
    }

    val recycler = getRecyclableInstance(authorizer, customizeAuthorizer, special)
    processRecycler(authorizer, recycler, fallbackPrivileged, action)
}

private fun processRecycler(
    authorizer: Authorizer,
    recycler: Recyclable<out UserService>?,
    fallbackPrivileged: IPrivilegedService,
    action: (UserService) -> Unit,
) {
    if (recycler != null) {
        Timber.tag(TAG).d("Processing $authorizer with recycler: ${recycler.entity::class.java.simpleName}")
        recycler.use { action.invoke(it.entity) }
    } else {
        Timber.tag(TAG).e("No recycler found for $authorizer. Falling back to DefaultUserService.")
        action.invoke(DefaultUserService(fallbackPrivileged))
    }
}

private fun getRecyclableInstance(
    authorizer: Authorizer,
    customizeAuthorizer: String,
    special: (() -> AppProcessTerminal?)?,
): Recyclable<out UserService>? {
    val specialTerminal = special?.invoke()

    // Retrieve the active Koin instance
    val koin = GlobalContext.get()

    return when (authorizer) {
        Authorizer.None -> null

        Authorizer.Root -> {
            val targetTerminal = specialTerminal ?: AppProcessTerminal.Root

            Timber.tag(TAG).d("Using ProcessUserServiceRecycler with terminal: $targetTerminal")
            koin.get<RecyclerManager<AppProcessTerminal, ProcessUserServiceRecycler>>(
                RecyclerNames.USER_SERVICE,
            ).get(targetTerminal).make()
        }

        Authorizer.Dhizuku -> null

        Authorizer.Customize -> {
            val targetTerminal = AppProcessTerminal.Customize(
                ShellCommand.parse(requireCustomizeAuthorizer(customizeAuthorizer)),
            )
            Timber.tag(TAG).d("Using ProcessUserServiceRecycler with terminal: $targetTerminal")
            koin.get<RecyclerManager<AppProcessTerminal, ProcessUserServiceRecycler>>(
                RecyclerNames.USER_SERVICE,
            ).get(targetTerminal).make()
        }

        else -> specialTerminal?.let {
            Timber.tag(TAG).d("Using ProcessUserServiceRecycler with terminal: $it")
            koin.get<RecyclerManager<AppProcessTerminal, ProcessUserServiceRecycler>>(RecyclerNames.USER_SERVICE).get(it).make()
        }
    }
}
