// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.framework.privileged.core.execution.authorization

import org.grove.guard.installer.domain.privileged.exception.PrivilegedException
import org.grove.guard.installer.domain.privileged.model.PrivilegedErrorType

fun requireCustomizeAuthorizer(customizeAuthorizer: String): String {
    if (customizeAuthorizer.isBlank()) {
        throw PrivilegedException(
            errorType = PrivilegedErrorType.CUSTOM_AUTHORIZER_EMPTY,
            message = "Custom authorizer is empty.",
        )
    }
    return customizeAuthorizer
}
