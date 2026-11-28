// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.session.repository

import android.net.Uri
import org.grove.guard.installer.domain.engine.model.source.DataEntity
import org.grove.guard.installer.domain.session.model.ProgressEntity
import org.grove.guard.installer.domain.settings.model.config.NetworkSourceMode
import kotlinx.coroutines.flow.MutableSharedFlow

interface NetworkResolver {
    suspend fun resolve(
        uri: Uri,
        cacheDirectory: String,
        mode: NetworkSourceMode,
        progressFlow: MutableSharedFlow<ProgressEntity>,
    ): List<DataEntity>
}
