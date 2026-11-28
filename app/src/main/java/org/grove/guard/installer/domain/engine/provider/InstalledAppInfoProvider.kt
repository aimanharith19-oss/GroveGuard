// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.provider

import org.grove.guard.installer.domain.engine.model.packageinfo.InstalledAppInfo

interface InstalledAppInfoProvider {
    fun getByPackageName(packageName: String, includeSignature: Boolean = true): InstalledAppInfo?
}
