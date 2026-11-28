// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.config.all

import org.grove.guard.installer.domain.settings.model.config.ConfigModel
import org.grove.guard.installer.domain.settings.util.ConfigOrder
import org.grove.guard.installer.domain.settings.util.OrderType

data class AllViewState(val data: Data = Data(), val userReadScopeTips: Boolean = false) {
    data class Data(
        val configs: List<ConfigModel> = emptyList(),
        val configOrder: ConfigOrder = ConfigOrder.Id(OrderType.Ascending),
        val progress: Progress = Progress.Loading,
    ) {
        sealed interface Progress {
            data object Loading : Progress
            data object Loaded : Progress
        }
    }
}
