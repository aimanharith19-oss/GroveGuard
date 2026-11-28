package org.grove.guard.installer;

import org.grove.guard.installer.IPrivilegedService;

interface IShizukuUserService {
    oneway void destroy() = 16777114;

    IPrivilegedService getPrivilegedService() = 1;
}
