// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.installer.dialog

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.grove.guard.installer.ui.page.main.installer.InstallerStage
import org.grove.guard.installer.ui.page.main.installer.InstallerViewModel
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.analyseFailedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.analysingDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installChoiceDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installCompletedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installConfirmDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installExtendedMenuDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installExtendedMenuSubMenuDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installFailedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installPrepareDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installSuccessDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installWaitingUnknownSourceDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.installingDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.preparingDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.readyDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.resolveFailedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.resolvingDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.unarchiveErrorDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.unarchiveFailedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.unarchiveReadyDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.unarchivingDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.uninstallFailedDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.uninstallReadyDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.uninstallSuccessDialog
import org.grove.guard.installer.ui.page.main.installer.dialog.inner.uninstallingDialog

// change the content when the id been changed
@SuppressLint("UnusedContentLambdaTargetStateParameter")
fun dialogInnerWidget(params: DialogInnerParams): @Composable (() -> Unit)? = if (params.content == null) {
    null
} else {
    {
        params.content.invoke()
    }
}

@Composable
fun dialogGenerateParams(viewModel: InstallerViewModel): DialogParams {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    return when (val stage = uiState.stage) {
        is InstallerStage.Ready -> readyDialog(viewModel)

        is InstallerStage.Resolving -> resolvingDialog(viewModel)

        is InstallerStage.ResolveFailed -> resolveFailedDialog(viewModel)

        is InstallerStage.Preparing -> preparingDialog(viewModel)

        is InstallerStage.Analysing -> analysingDialog()

        is InstallerStage.AnalyseFailed -> analyseFailedDialog(viewModel)

        is InstallerStage.InstallChoice -> installChoiceDialog(viewModel)

        is InstallerStage.InstallPrepare -> installPrepareDialog(viewModel)

        is InstallerStage.InstallExtendedMenu -> installExtendedMenuDialog(viewModel)

        is InstallerStage.InstallExtendedSubMenu -> installExtendedMenuSubMenuDialog(viewModel)

        is InstallerStage.Installing -> installingDialog(viewModel)

        is InstallerStage.InstallWaitingUnknownSource -> installWaitingUnknownSourceDialog(viewModel)

        is InstallerStage.InstallSuccess -> installSuccessDialog(viewModel)

        is InstallerStage.InstallFailed -> installFailedDialog(viewModel)

        is InstallerStage.InstallCompleted -> installCompletedDialog(viewModel, stage.results)

        is InstallerStage.InstallConfirm -> installConfirmDialog(viewModel)

        is InstallerStage.InstallRetryDowngradeUsingUninstall -> installingDialog(viewModel)

        is InstallerStage.UninstallReady -> uninstallReadyDialog(viewModel)

        is InstallerStage.UninstallSuccess -> uninstallSuccessDialog(viewModel)

        is InstallerStage.UninstallFailed -> uninstallFailedDialog(viewModel)

        is InstallerStage.Uninstalling -> uninstallingDialog(viewModel)

        is InstallerStage.UninstallResolveFailed -> uninstallFailedDialog(viewModel)

        is InstallerStage.UnarchiveReady -> unarchiveReadyDialog(viewModel)

        is InstallerStage.Unarchiving -> unarchivingDialog()

        is InstallerStage.UnarchiveError -> unarchiveErrorDialog(viewModel)

        is InstallerStage.UnarchiveFailed -> unarchiveFailedDialog(viewModel)

        // when is exhaustive, so no need to handle the else case
        else -> readyDialog(viewModel)
    }
}
