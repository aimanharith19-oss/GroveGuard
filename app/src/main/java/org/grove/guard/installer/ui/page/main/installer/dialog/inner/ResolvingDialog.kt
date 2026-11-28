// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.grove.guard.installer.ui.page.main.installer.dialog.inner

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.grove.guard.installer.R
import org.grove.guard.installer.ui.page.main.installer.InstallerViewAction
import org.grove.guard.installer.ui.page.main.installer.InstallerViewModel
import org.grove.guard.installer.ui.page.main.installer.components.workingIcon
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogButton
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogInnerParams
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogParams
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogParamsType
import org.grove.guard.installer.ui.page.main.installer.dialog.dialogButtons

@Composable
fun resolvingDialog(viewModel: InstallerViewModel) = DialogParams(
    icon = DialogInnerParams(
        DialogParamsType.IconWorking.id,
        workingIcon,
    ),
    title = DialogInnerParams(
        DialogParamsType.InstallerResolving.id,
    ) {
        Text(stringResource(R.string.installer_resolving))
    },
    buttons = dialogButtons(
        DialogParamsType.ButtonsCancel.id,
    ) {
        listOf(
            DialogButton(stringResource(R.string.cancel)) {
                viewModel.dispatch(InstallerViewAction.Close)
            },
        )
    },
)
