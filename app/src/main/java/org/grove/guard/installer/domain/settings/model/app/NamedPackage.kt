// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.model.app

import kotlinx.serialization.Serializable

@Serializable
data class NamedPackage(val name: String, val packageName: String)
