/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import android.net.Uri
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.element.android.compound.theme.ElementTheme
import io.element.android.compound.tokens.generated.CompoundIcons
import io.element.android.features.homescreenwidget.impl.R
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import io.element.android.libraries.designsystem.components.list.ListItemContent
import io.element.android.libraries.designsystem.theme.components.Icon
import io.element.android.libraries.designsystem.theme.components.IconButton
import io.element.android.libraries.designsystem.theme.components.IconSource
import io.element.android.libraries.designsystem.theme.components.ListItem
import io.element.android.libraries.designsystem.theme.components.ModalBottomSheet
import io.element.android.libraries.designsystem.theme.components.Text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomWidgetsBottomSheet(
    state: RoomWidgetsState,
) {
    if (!state.isListVisible) return
    ModalBottomSheet(
        onDismissRequest = { state.eventSink(RoomWidgetsEvent.HideList) },
        scrollable = true,
    ) {
        Text(
            text = stringResource(R.string.screen_room_widgets_title),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = ElementTheme.typography.fontHeadingSmMedium,
        )
        state.widgets.forEach { widget ->
            ListItem(
                leadingContent = ListItemContent.Icon(IconSource.Vector(CompoundIcons.Extensions())),
                supportingContent = { Text(widget.host(), maxLines = 1) },
                trailingContent = if (state.canAddToHomeScreen || state.canAddAppIcon) {
                    ListItemContent.Custom {
                        Row {
                            if (state.canAddAppIcon) {
                                IconButton(onClick = { state.eventSink(RoomWidgetsEvent.AddAppIcon(widget)) }) {
                                    Icon(
                                        imageVector = CompoundIcons.Grid(),
                                        contentDescription = stringResource(R.string.screen_room_widgets_add_app_icon),
                                    )
                                }
                            }
                            if (state.canAddToHomeScreen) {
                                IconButton(onClick = { state.eventSink(RoomWidgetsEvent.AddToHomeScreen(widget)) }) {
                                    Icon(
                                        imageVector = CompoundIcons.Home(),
                                        contentDescription = stringResource(R.string.screen_room_widgets_add_to_home_screen),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onClick = { state.eventSink(RoomWidgetsEvent.Open(widget)) },
            ) {
                Text(widget.name, maxLines = 1)
            }
        }
    }
}

private fun RoomWidget.host(): String = Uri.parse(url).host ?: url
