// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.usecase.backup

import org.grove.guard.installer.domain.settings.model.backup.BackupEnvelope
import org.grove.guard.installer.domain.settings.model.backup.RestoreResult
import org.grove.guard.installer.domain.settings.repository.BackupRepository

class RestoreBackupUseCase(private val repository: BackupRepository) {
    suspend operator fun invoke(envelope: BackupEnvelope): RestoreResult = repository.restoreBackup(envelope)
}
