// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package org.grove.guard.installer.domain.engine.exception

import java.io.IOException

internal class SeekableZipException(message: String, cause: Throwable? = null) : IOException(message, cause)
