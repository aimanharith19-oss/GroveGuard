// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.core.resParser.model

data class ArscMapEntryEntity(val parent: Int, val valueMap: Map<Int, ArscValueEntity>) : ArscEntry
