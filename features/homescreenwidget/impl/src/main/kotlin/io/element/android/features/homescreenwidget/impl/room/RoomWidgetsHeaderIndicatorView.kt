/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.libraries.designsystem.atomic.atoms.CounterAtom
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton

/**
 * The widget icon with the number of widgets, for the room's top bar. Shows nothing when the room has no widget.
 */
@Composable
fun RoomWidgetsHeaderIndicatorView(
    state: RoomWidgetsState,
    modifier: Modifier = Modifier,
) {
    if (state.widgets.isEmpty()) return
    val description = pluralStringResource(R.plurals.a11y_room_widgets_count, state.widgets.size, state.widgets.size)
    IconButton(
        modifier = modifier,
        onClick = { state.eventSink(RoomWidgetsEvent.ShowList) },
    ) {
        Box {
            Icon(imageVector = CompoundIcons.Extensions(), contentDescription = description)
            CounterAtom(
                count = state.widgets.size,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-6).dp),
                textStyle = ElementTheme.typography.fontBodyXsMedium,
            )
        }
    }
    RoomWidgetsBottomSheet(state)
}

@PreviewsDayNight
@Composable
internal fun RoomWidgetsHeaderIndicatorViewPreview(@PreviewParameter(RoomWidgetsStatePreviewParam::class) state: RoomWidgetsState) = ElementPreview {
    RoomWidgetsHeaderIndicatorView(state = state)
}
