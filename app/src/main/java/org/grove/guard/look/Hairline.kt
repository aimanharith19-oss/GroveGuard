/*
 * Bastion — the thin line under a row, the same as ui/Ui.java's Group draws.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.look

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

fun Modifier.hairline(color: Color): Modifier = drawWithContent {
    drawContent()
    val y = size.height - 0.5.dp.toPx()
    val inset = 16.dp.toPx()
    drawLine(color, Offset(inset, y), Offset(size.width - inset, y), 0.7.dp.toPx())
}
