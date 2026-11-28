// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.ui.page.main.installer

import androidx.compose.runtime.Composable
import org.grove.guard.installer.domain.session.repository.InstallerSessionRepository
import org.grove.guard.installer.ui.page.main.installer.dialog.DialogPage

@Composable
fun InstallerPage(session: InstallerSessionRepository) {
    DialogPage(session = session)
}
