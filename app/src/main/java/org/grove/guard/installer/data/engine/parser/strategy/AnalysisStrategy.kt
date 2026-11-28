// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.engine.parser.strategy

import org.grove.guard.installer.data.engine.parser.UnifiedZipFile
import org.grove.guard.installer.domain.engine.model.AnalyseExtraEntity
import org.grove.guard.installer.domain.engine.model.packageinfo.AppEntity
import org.grove.guard.installer.domain.engine.model.source.DataEntity
import org.grove.guard.installer.domain.settings.model.config.ConfigModel

interface AnalysisStrategy {
    suspend fun analyze(
        config: ConfigModel,
        data: DataEntity,
        zipFile: UnifiedZipFile?,
        extra: AnalyseExtraEntity,
    ): List<AppEntity>
}
