// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.repository

import org.grove.guard.installer.domain.settings.model.backup.BackupEnvelope
import org.grove.guard.installer.domain.settings.model.backup.BackupRestorePreview
import org.grove.guard.installer.domain.settings.model.backup.RestoreResult

interface BackupRepository {
    suspend fun exportBackup(): BackupEnvelope

    fun validateBackup(envelope: BackupEnvelope): BackupRestorePreview

    suspend fun restoreBackup(envelope: BackupEnvelope): RestoreResult
}
