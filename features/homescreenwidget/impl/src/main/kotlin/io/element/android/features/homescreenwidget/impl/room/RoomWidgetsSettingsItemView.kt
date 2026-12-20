/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.Text

/**
 * The "Widgets" row for the room's settings. Shows nothing when the room has no widget.
 */
@Composable
fun RoomWidgetsSettingsItemView(
    state: RoomWidgetsState,
    modifier: Modifier = Modifier,
) {
    if (state.widgets.isEmpty()) return
    ListItem(
        modifier = modifier,
        leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Extensions())),
        trailingContent = ListItemContent.Text(state.widgets.size.toString()),
        onClick = { state.eventSink(RoomWidgetsEvent.ShowList) },
    ) {
        Text(stringResource(R.string.screen_room_widgets_title))
    }
    RoomWidgetsBottomSheet(state)
}

@PreviewsDayNight
@Composable
internal fun RoomWidgetsSettingsItemViewPreview(@PreviewParameter(RoomWidgetsStatePreviewParam::class) state: RoomWidgetsState) = ElementPreview {
    RoomWidgetsSettingsItemView(state = state)
}
