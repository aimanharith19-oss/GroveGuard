// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.installer.dialog.inner

import androidx.compose.runtime.Composable
import org.grove.guard.installer.ui.page.main.installer.InstallerViewModel
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogParams

@Composable
fun readyDialog(viewModel: InstallerViewModel): DialogParams = DialogParams(
        /*        icon = DialogInnerParams(
                    DialogParamsType.IconWorking.id, workingIcon
                ), title = DialogInnerParams(
                    DialogParamsType.InstallerReady.id,
                ) {
                    Text(stringResource(R.string.installer_ready))
                }, buttons = DialogButtons(
                    DialogParamsType.ButtonsCancel.id
                ) {
                    listOf(
                        DialogButton(stringResource(R.string.cancel)) {
                            viewModel.dispatch(DialogViewAction.Close)
                        }
                    )
                }*/
)
