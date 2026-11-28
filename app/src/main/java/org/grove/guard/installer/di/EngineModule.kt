// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.di

import org.grove.guard.installer.data.engine.parser.ApkParser
import org.grove.guard.installer.data.engine.parser.CommonsZipFileProvider
import org.grove.guard.installer.data.engine.parser.FileTypeDetector
import org.grove.guard.installer.data.engine.parser.ModuleSourceMaterializer
import org.grove.guard.installer.data.engine.parser.PackagePreprocessor
import org.grove.guard.installer.data.engine.parser.SeekableZipReader
import org.grove.guard.installer.data.engine.parser.UnifiedContainerAnalyser
import org.grove.guard.installer.data.engine.parser.UnifiedZipFileProvider
import org.grove.guard.installer.data.engine.parser.XposedModuleParser
import org.grove.guard.installer.data.engine.parser.strategy.ApkmStrategy
import org.grove.guard.installer.data.engine.parser.strategy.ApksStrategy
import org.grove.guard.installer.data.engine.parser.strategy.ModuleStrategy
import org.grove.guard.installer.data.engine.parser.strategy.MultiApkZipStrategy
import org.grove.guard.installer.data.engine.parser.strategy.SingleApkStrategy
import org.grove.guard.installer.data.engine.parser.strategy.XApkStrategy
import org.grove.guard.installer.data.engine.policy.PlatformInstallPolicyChecker
import org.grove.guard.installer.data.engine.policy.UnknownSourcePermissionChecker
import org.grove.guard.installer.data.engine.provider.InstalledAppInfoProviderImpl
import org.grove.guard.installer.data.engine.provider.InstalledModuleInfoProviderImpl
import org.grove.guard.installer.data.engine.repository.AnalyserRepositoryImpl
import org.grove.guard.installer.data.engine.repository.AppIconRepositoryImpl
import org.grove.guard.installer.data.engine.repository.AppInstallerRepositoryImpl
import org.grove.guard.installer.data.engine.repository.ModuleInstallerRepositoryImpl
import org.grove.guard.installer.data.engine.signature.ApkSourceStampReader
import org.grove.guard.installer.data.engine.signature.CertificateFormatter
import org.grove.guard.installer.data.engine.signature.InstalledPackageSignatureReader
import org.grove.guard.installer.data.engine.signature.LightweightApkSignatureReader
import org.grove.guard.installer.data.engine.signature.PackageSignatureAnalyzer
import org.grove.guard.installer.data.engine.signature.PendingApkSignatureAnalyzer
import org.grove.guard.installer.data.engine.signature.SignatureMatcher
import org.grove.guard.installer.domain.engine.provider.InstalledAppInfoProvider
import org.grove.guard.installer.domain.engine.provider.InstalledModuleInfoProvider
import org.grove.guard.installer.domain.engine.provider.InstalledPackageSignatureProvider
import org.grove.guard.installer.domain.engine.repository.AnalyserRepository
import org.grove.guard.installer.domain.engine.repository.AppIconRepository
import org.grove.guard.installer.domain.engine.repository.AppInstallerRepository
import org.grove.guard.installer.domain.engine.repository.ModuleInstallerRepository
import org.grove.guard.installer.domain.engine.usecase.AnalyzeInstallStateUseCase
import org.grove.guard.installer.domain.engine.usecase.AnalyzePackageUseCase
import org.grove.guard.installer.domain.engine.usecase.ApproveSessionUseCase
import org.grove.guard.installer.domain.engine.usecase.ClearAppIconCacheUseCase
import org.grove.guard.installer.domain.engine.usecase.GetAppIconColorUseCase
import org.grove.guard.installer.domain.engine.usecase.GetAppIconUseCase
import org.grove.guard.installer.domain.engine.usecase.GetAppLabelUseCase
import org.grove.guard.installer.domain.engine.usecase.GetSessionConfirmationDetailsUseCase
import org.grove.guard.installer.domain.engine.usecase.ProcessInstallationUseCase
import org.grove.guard.installer.domain.engine.usecase.ProcessUninstallUseCase
import org.grove.guard.installer.domain.engine.usecase.SelectOptimalSplitsUseCase
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val engineModule = module {
    singleOf(::CommonsZipFileProvider)

    // Signature analysis
    singleOf(::CertificateFormatter)
    singleOf(::ApkSourceStampReader)
    singleOf(::LightweightApkSignatureReader)
    singleOf(::PendingApkSignatureAnalyzer)
    singleOf(::InstalledPackageSignatureReader) { bind<InstalledPackageSignatureProvider>() }
    singleOf(::SignatureMatcher)
    singleOf(::PackageSignatureAnalyzer)

    // Parser
    singleOf(::XposedModuleParser)
    singleOf(::ApkParser)
    // Parser Tools
    singleOf(::SeekableZipReader)
    singleOf(::UnifiedZipFileProvider)
    singleOf(::FileTypeDetector)
    singleOf(::ModuleSourceMaterializer)
    // Strategies
    singleOf(::SingleApkStrategy)
    singleOf(::MultiApkZipStrategy)
    singleOf(::ApksStrategy)
    singleOf(::XApkStrategy)
    singleOf(::ApkmStrategy)
    singleOf(::ModuleStrategy)
    // Unified Analyzer
    singleOf(::UnifiedContainerAnalyser)
    singleOf(::PackagePreprocessor)
    singleOf(::InstalledAppInfoProviderImpl) { bind<InstalledAppInfoProvider>() }
    singleOf(::InstalledModuleInfoProviderImpl) { bind<InstalledModuleInfoProvider>() }
    singleOf(::UnknownSourcePermissionChecker)
    singleOf(::PlatformInstallPolicyChecker)

    // Repositories
    singleOf(::AppIconRepositoryImpl) { bind<AppIconRepository>() }
    singleOf(::AnalyserRepositoryImpl) { bind<AnalyserRepository>() }
    singleOf(::AppInstallerRepositoryImpl) { bind<AppInstallerRepository>() }
    singleOf(::ModuleInstallerRepositoryImpl) { bind<ModuleInstallerRepository>() }

    // UseCases
    factoryOf(::AnalyzeInstallStateUseCase)
    factoryOf(::AnalyzePackageUseCase)
    factoryOf(::ApproveSessionUseCase)
    factoryOf(::GetSessionConfirmationDetailsUseCase)
    factoryOf(::ProcessInstallationUseCase)
    factoryOf(::ProcessUninstallUseCase)
    factoryOf(::SelectOptimalSplitsUseCase)
    factoryOf(::GetAppIconUseCase)
    factoryOf(::GetAppIconColorUseCase)
    factoryOf(::ClearAppIconCacheUseCase)
    factoryOf(::GetAppLabelUseCase)
}
