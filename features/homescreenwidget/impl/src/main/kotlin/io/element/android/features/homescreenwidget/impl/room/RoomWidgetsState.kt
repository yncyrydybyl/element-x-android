/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import kotlinx.collections.immutable.ImmutableList

data class RoomWidgetsState(
    val widgets: ImmutableList<RoomWidget>,
    val isListVisible: Boolean,
    val canAddToHomeScreen: Boolean,
    val canAddAppIcon: Boolean,
    val eventSink: (RoomWidgetsEvent) -> Unit,
)

sealed interface RoomWidgetsEvent {
    data object ShowList : RoomWidgetsEvent
    data object HideList : RoomWidgetsEvent
    data class Open(val widget: RoomWidget) : RoomWidgetsEvent
    data class AddToHomeScreen(val widget: RoomWidget) : RoomWidgetsEvent
    data class AddAppIcon(val widget: RoomWidget) : RoomWidgetsEvent
}
