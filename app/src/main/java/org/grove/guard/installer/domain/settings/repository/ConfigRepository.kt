// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package org.grove.guard.installer.domain.settings.repository

import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.model.config.DeletedConfigSnapshot
import org.grove.guard.installer.domain.settings.util.ConfigOrder
import org.grove.guard.installer.domain.settings.util.OrderType
import kotlinx.coroutines.flow.Flow

// Repository interface in domain layer
interface ConfigRepository {
    suspend fun all(order: ConfigOrder = ConfigOrder.Id(OrderType.Ascending)): List<ConfigModel>

    fun flowAll(order: ConfigOrder = ConfigOrder.Id(OrderType.Ascending)): Flow<List<ConfigModel>>

    suspend fun find(id: Long): ConfigModel?

    fun flowFind(id: Long): Flow<ConfigModel?>

    suspend fun findDefault(): ConfigModel?

    suspend fun update(model: ConfigModel)

    suspend fun insert(model: ConfigModel)

    suspend fun delete(model: ConfigModel)

    suspend fun deleteWithScopes(model: ConfigModel): DeletedConfigSnapshot

    suspend fun restoreDeleted(snapshot: DeletedConfigSnapshot)
}
