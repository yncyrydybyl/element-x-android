/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.api

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Renders entry points to the Matrix widgets of the current room. Each opens a list of the widgets,
 * from which a widget can be opened or added to the home screen.
 */
interface RoomWidgetsRenderer {
    /**
     * A small indicator for the room's top bar, or nothing when the room has no widget.
     */
    @Composable
    fun HeaderIndicator(modifier: Modifier)

    /**
     * A row for the room's settings, or nothing when the room has no widget.
     */
    @Composable
    fun SettingsItem(modifier: Modifier)
}
