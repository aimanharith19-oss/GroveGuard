package org.grove.guard.installer.framework.privileged.core.infrastructure.lifecycle

import org.grove.guard.installer.IPrivilegedService
import java.io.Closeable

interface UserService : Closeable {
    val privileged: IPrivilegedService
}
