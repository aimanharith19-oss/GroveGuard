// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.settings.preferred.network

import org.grove.guard.installer.domain.settings.model.config.NetworkSourceMode
import org.grove.guard.installer.domain.settings.model.preferences.GithubUpdateChannel
import org.grove.guard.installer.domain.settings.model.preferences.HttpProfile
import org.grove.guard.installer.domain.settings.model.preferences.NetworkAppNameSource

data class NetworkSettingsState(
    val allowInternetAccess: Boolean = true,
    val networkSourceMode: NetworkSourceMode = NetworkSourceMode.Cache,
    val networkSourceModeWarningAcknowledged: Boolean = false,
    val networkLoadAppIcon: Boolean = false,
    val networkAppNameSource: NetworkAppNameSource = NetworkAppNameSource.ServerFilename,
    val httpProfile: HttpProfile = HttpProfile.ALLOW_SECURE,
    val githubUpdateChannel: GithubUpdateChannel = GithubUpdateChannel.OFFICIAL,
    val customGithubProxyUrl: String = "",
)
