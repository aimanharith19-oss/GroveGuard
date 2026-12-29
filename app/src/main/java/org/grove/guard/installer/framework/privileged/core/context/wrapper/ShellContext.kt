// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.framework.privileged.core.context.wrapper

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build

/** Speaks to Android as the shell (used inside the root helper process). */
class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getOpPackageName() = "com.android.shell"

    override fun getAttributionSource(): AttributionSource {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val builder = AttributionSource.Builder(android.os.Process.myUid())
                .setPackageName("com.android.shell")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                builder.setPid(android.os.Process.INVALID_PID)
            }

            return builder.build()
        }
        return super.getAttributionSource()
    }
}
