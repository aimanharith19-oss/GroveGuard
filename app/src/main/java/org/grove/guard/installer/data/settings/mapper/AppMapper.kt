// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.settings.mapper

import org.grove.guard.installer.data.settings.local.room.entity.AppEntity
import org.grove.guard.installer.domain.settings.model.app.AppModel

// Extension function to map Entity to Domain Model
fun AppEntity.toDomainModel(): AppModel = AppModel(
    id = this.id,
    packageName = this.packageName,
    configId = this.configId,
    createdAt = this.createdAt,
    modifiedAt = this.modifiedAt,
)

// Extension function to map Domain Model to Entity
fun AppModel.toEntity(): AppEntity = AppEntity(
    id = this.id,
    packageName = this.packageName,
    configId = this.configId,
    createdAt = this.createdAt,
    modifiedAt = this.modifiedAt,
)
