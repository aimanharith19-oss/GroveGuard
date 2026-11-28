package org.grove.guard.installer.framework.privileged.core.execution.runtime

import android.content.Context
import org.grove.guard.installer.IPrivilegedService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

abstract class BasePrivilegedService :
    IPrivilegedService.Stub(),
    KoinComponent {
    protected val context by inject<Context>()
}
