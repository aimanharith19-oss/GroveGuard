// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.history

import org.grove.guard.installer.domain.history.model.OperationHistoryModel

data class HistoryViewState(
    val records: List<OperationHistoryModel> = emptyList(),
    val isLoading: Boolean = true,
    val isSystemApp: Boolean = false,
    val isHistoryEnabled: Boolean = true,
    val areIndicatorsEnabled: Boolean = true,
)
