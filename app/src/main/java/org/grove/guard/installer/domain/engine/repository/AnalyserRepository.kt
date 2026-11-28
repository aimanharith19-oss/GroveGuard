package org.grove.guard.installer.domain.engine.repository

import org.grove.guard.installer.domain.engine.model.AnalyseExtraEntity
import org.grove.guard.installer.domain.engine.model.packageinfo.PackageAnalysisResult
import org.grove.guard.installer.domain.engine.model.source.DataEntity
import org.grove.guard.installer.domain.settings.model.config.ConfigModel

interface AnalyserRepository {
    suspend fun doWork(config: ConfigModel, data: List<DataEntity>, extra: AnalyseExtraEntity): List<PackageAnalysisResult>
}
