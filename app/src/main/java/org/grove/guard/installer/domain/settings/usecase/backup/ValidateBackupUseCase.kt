// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.usecase.backup

import org.grove.guard.installer.domain.settings.model.backup.BackupEnvelope
import org.grove.guard.installer.domain.settings.model.backup.BackupRestorePreview
import org.grove.guard.installer.domain.settings.repository.BackupRepository

class ValidateBackupUseCase(private val repository: BackupRepository) {
    operator fun invoke(envelope: BackupEnvelope): BackupRestorePreview = repository.validateBackup(envelope)
}
