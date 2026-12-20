/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.data

import dev.zacsweers.metro.Inject
import io.element.android.libraries.core.extensions.mapCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId

/**
 * Lists the widgets of a room.
 */
@Inject
class RoomWidgetsRepository {
    suspend fun getWidgets(client: MatrixClient, roomId: RoomId): Result<List<RoomWidget>> {
        val legacy = client.getRoomStateEventsRaw(roomId, RoomWidget.LEGACY_EVENT_TYPE)
        val current = client.getRoomStateEventsRaw(roomId, RoomWidget.EVENT_TYPE)
        if (legacy.isFailure && current.isFailure) {
            return Result.failure(legacy.exceptionOrNull()!!)
        }
        val widgets = (legacy.getOrDefault(emptyList()) + current.getOrDefault(emptyList()))
            .mapNotNull(RoomWidget::fromStateEvent)
            // Element Call widgets are handled by the call screen, not as standalone widgets
            .filterNot { it.type == "m.call" || it.type == "io.element.call" }
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }
        return Result.success(widgets)
    }

    suspend fun getWidget(client: MatrixClient, roomId: RoomId, widgetId: String): Result<RoomWidget> {
        return getWidgets(client, roomId).mapCatchingExceptions { widgets ->
            widgets.firstOrNull { it.id == widgetId } ?: error("Widget $widgetId is no longer in $roomId")
        }
    }
}
