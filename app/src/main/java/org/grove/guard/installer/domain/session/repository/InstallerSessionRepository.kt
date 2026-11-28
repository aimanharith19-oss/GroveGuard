// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.session.repository

import android.app.Activity
import android.content.IntentSender
import org.grove.guard.installer.domain.engine.model.packageinfo.PackageAnalysisResult
import org.grove.guard.installer.domain.engine.model.source.DataEntity
import org.grove.guard.installer.domain.session.model.ConfirmationDetails
import org.grove.guard.installer.domain.session.model.ConfirmationRequestType
import org.grove.guard.installer.domain.session.model.ConfirmationState
import org.grove.guard.installer.domain.session.model.InstallResult
import org.grove.guard.installer.domain.session.model.ProgressEntity
import org.grove.guard.installer.domain.session.model.SelectInstallEntity
import org.grove.guard.installer.domain.session.model.UnarchiveErrorInfo
import org.grove.guard.installer.domain.session.model.UnarchiveInfo
import org.grove.guard.installer.domain.session.model.UninstallInfo
import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import java.io.Closeable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface InstallerSessionRepository : Closeable {
    val id: String
    var error: Throwable
    var config: ConfigModel
    var data: List<DataEntity>
    var sourceUris: List<String>
    var referrerUri: String?
    var analysisResults: List<PackageAnalysisResult>
    val progress: Flow<ProgressEntity>
    val toastEvents: Flow<String>
    val background: Flow<Boolean>
    val closeRequested: StateFlow<Boolean>
    var multiInstallQueue: List<SelectInstallEntity>
    var multiInstallResults: MutableList<InstallResult>
    var currentMultiInstallIndex: Int
    var moduleLog: List<String>
    val uninstallInfo: StateFlow<UninstallInfo?>
    val confirmationDetails: StateFlow<ConfirmationDetails?>
    val confirmationState: StateFlow<ConfirmationState>
    val activePlatformSessionIds: StateFlow<Set<Int>>
    val unarchiveInfo: StateFlow<UnarchiveInfo?>
    val unarchiveErrorInfo: StateFlow<UnarchiveErrorInfo?>

    /**
     * Resolves information for a package to be installed.
     * @param activity The activity to use for resolving.
     */
    fun resolveInstall(activity: Activity)
    fun analyse()

    /**
     * Request Do Package/Module Install
     * @param triggerAuth request or not request user biometric auth
     */
    fun install(triggerAuth: Boolean)
    fun installMultiple(entities: List<SelectInstallEntity>, triggerAuth: Boolean = true)

    /**
     * Resolves information for a package to be uninstalled.
     * @param packageName The package name to uninstall.
     */
    fun resolveUninstall(activity: Activity, packageName: String)
    fun uninstall(packageName: String)

    fun resolveConfirmInstall(
        activity: Activity,
        sessionId: Int,
        requestType: ConfirmationRequestType = ConfirmationRequestType.INSTALL,
        callerUid: Int,
    )

    fun approveConfirmation(sessionId: Int, granted: Boolean)

    fun resolveUnarchive(activity: Activity, packageName: String, intentSender: IntentSender)
    fun startUnarchive()
    fun resolveUnarchiveError(activity: Activity, info: UnarchiveErrorInfo)
    fun openUnarchiveErrorAction()

    fun reboot(reason: String)

    fun background(value: Boolean)
    fun prepareClose()
    fun cancel()
    override fun close()
}
