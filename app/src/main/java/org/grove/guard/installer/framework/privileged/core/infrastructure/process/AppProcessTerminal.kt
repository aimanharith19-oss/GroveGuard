// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.framework.privileged.core.infrastructure.process

sealed interface AppProcessTerminal {
    data object Root : AppProcessTerminal
    data object RootSystem : AppProcessTerminal
    data class Customize(val command: ShellCommand) : AppProcessTerminal
}
