// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.installer.dialog

private val emptyInnerParams = DialogInnerParams("empty")

data class DialogParams(
    val icon: DialogInnerParams = emptyInnerParams,
    val title: DialogInnerParams = emptyInnerParams,
    val subtitle: DialogInnerParams = emptyInnerParams,
    val text: DialogInnerParams = emptyInnerParams,
    val content: DialogInnerParams = emptyInnerParams,
    val buttons: DialogInnerParams = emptyInnerParams,
)
