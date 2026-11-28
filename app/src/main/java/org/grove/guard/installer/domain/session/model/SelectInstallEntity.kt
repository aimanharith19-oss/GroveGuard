// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.session.model

import org.grove.guard.installer.domain.engine.model.packageinfo.AppEntity

data class SelectInstallEntity(val app: AppEntity, val selected: Boolean)
