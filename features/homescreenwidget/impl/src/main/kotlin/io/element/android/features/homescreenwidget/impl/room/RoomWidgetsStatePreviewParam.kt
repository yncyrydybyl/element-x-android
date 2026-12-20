/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import kotlinx.collections.immutable.persistentListOf

internal class RoomWidgetsStatePreviewParam : PreviewParameterProvider<RoomWidgetsState> {
    private val widgets = persistentListOf(
        RoomWidget(id = "dashboard", name = "Team dashboard", type = "m.custom", url = "https://dash.example.org", data = emptyMap(), waitForIframeLoad = true),
        RoomWidget(
            id = "notes",
            name = "Meeting notes",
            type = "m.etherpad",
            url = "https://pad.example.org/p/notes",
            data = emptyMap(),
            waitForIframeLoad = true
        ),
    )
    override val values = sequenceOf(
        RoomWidgetsState(widgets = widgets, isListVisible = false, canAddToHomeScreen = true, canAddAppIcon = true, eventSink = {}),
        RoomWidgetsState(widgets = widgets, isListVisible = true, canAddToHomeScreen = true, canAddAppIcon = true, eventSink = {}),
        RoomWidgetsState(widgets = widgets, isListVisible = true, canAddToHomeScreen = false, canAddAppIcon = false, eventSink = {}),
    )
}
