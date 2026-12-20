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
 * Lists the widgets of a room, or of every joined room.
 */
@Inject
class RoomWidgetsRepository {
    suspend fun getWidgets(client: MatrixClient, roomId: RoomId): Result<List<RoomWidget>> {
        val legacy = client.getRoomStateEventsRaw(roomId, RoomWidget.LEGACY_EVENT_TYPE)
        val current = client.getRoomStateEventsRaw(roomId, RoomWidget.EVENT_TYPE)
        if (legacy.isFailure && current.isFailure) {
            return Result.failure(legacy.exceptionOrNull()!!)
        }
        return Result.success(toWidgets(legacy.getOrDefault(emptyList()) + current.getOrDefault(emptyList())))
    }

    /**
     * Lists the widgets of every joined room that has any, filtering the rooms on their widget state events
     * in a single request rather than one per room.
     */
    suspend fun getWidgetsOfJoinedRooms(client: MatrixClient): Result<Map<RoomId, List<RoomWidget>>> {
        return client.getStateEventsOfJoinedRoomsRaw(listOf(RoomWidget.LEGACY_EVENT_TYPE, RoomWidget.EVENT_TYPE))
            .mapCatchingExceptions { byRoom -> byRoom.mapValues { (_, events) -> toWidgets(events) }.filterValues { it.isNotEmpty() } }
    }

    private fun toWidgets(events: List<String>): List<RoomWidget> {
        return events
            .mapNotNull(RoomWidget::fromStateEvent)
            // Element Call widgets are handled by the call screen, not as standalone widgets
            .filterNot { it.type == "m.call" || it.type == "io.element.call" }
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun getWidget(client: MatrixClient, roomId: RoomId, widgetId: String): Result<RoomWidget> {
        return getWidgets(client, roomId).mapCatchingExceptions { widgets ->
            widgets.firstOrNull { it.id == widgetId } ?: error("Widget $widgetId is no longer in $roomId")
        }
    }
}
