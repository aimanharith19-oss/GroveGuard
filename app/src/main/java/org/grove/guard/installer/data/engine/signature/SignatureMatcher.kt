// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.data.engine.signature

import org.grove.guard.installer.domain.engine.model.packageinfo.AppEntity
import org.grove.guard.installer.domain.engine.model.packageinfo.InstalledAppInfo
import org.grove.guard.installer.domain.engine.model.packageinfo.PackageSignatureAnalysis
import org.grove.guard.installer.domain.engine.model.packageinfo.SignatureMatchStatus
import org.grove.guard.installer.domain.engine.model.packageinfo.analyzePackageSignatureMatch
import org.grove.guard.installer.domain.engine.model.packageinfo.analyzePackageSignatureSelection
import org.grove.guard.installer.domain.session.model.SelectInstallEntity

/**
 * Signature matcher.
 */
class SignatureMatcher {
    fun match(baseEntity: AppEntity.BaseEntity?, installedInfo: InstalledAppInfo?): SignatureMatchStatus = baseEntity.analyzePackageSignatureMatch(
        installedInfo = installedInfo,
    )

    fun analyzeSelection(
        selectableEntities: List<SelectInstallEntity>,
        installedInfo: InstalledAppInfo?,
    ): PackageSignatureAnalysis = selectableEntities.analyzePackageSignatureSelection(installedInfo)
}
