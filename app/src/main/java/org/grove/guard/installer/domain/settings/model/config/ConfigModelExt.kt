package org.grove.guard.installer.domain.settings.model.config

import org.grove.guard.installer.domain.device.provider.DeviceCapabilityProvider

fun ConfigModel.isPrivileged(deviceCapabilityProvider: DeviceCapabilityProvider) = when (authorizer) {
    Authorizer.Root, Authorizer.Shizuku -> true
    Authorizer.None -> deviceCapabilityProvider.isSystemApp
    else -> false
}

val ConfigModel.isCustomizeAuthorizer: Boolean
    get() = authorizer == Authorizer.Customize
