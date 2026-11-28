// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.session.model

import android.app.PendingIntent
import org.grove.guard.installer.domain.archive.model.UnarchiveStatus

data class UnarchiveErrorInfo(
    val status: UnarchiveStatus,
    val requiredBytes: Long,
    val pendingIntent: PendingIntent?,
    val installerPackageName: String?,
    val installerLabel: CharSequence?,
)
