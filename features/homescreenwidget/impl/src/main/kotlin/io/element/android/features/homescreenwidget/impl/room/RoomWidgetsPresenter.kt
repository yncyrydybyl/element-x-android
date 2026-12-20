/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import io.element.android.features.homescreenwidget.impl.data.RoomWidgetsRepository
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.room.BaseRoom
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import timber.log.Timber

/**
 * Lists the widgets of the current room, and opens them or adds them to the home screen.
 */
@Inject
class RoomWidgetsPresenter(
    private val room: BaseRoom,
    private val client: MatrixClient,
    private val repository: RoomWidgetsRepository,
    private val actions: RoomWidgetActions,
) : Presenter<RoomWidgetsState> {
    @Composable
    override fun present(): RoomWidgetsState {
        var widgets by remember { mutableStateOf<ImmutableList<RoomWidget>>(persistentListOf()) }
        var isListVisible by remember { mutableStateOf(false) }
        // Incremented to load the widgets again, as nothing tells us when they change
        var reloadRequest by remember { mutableIntStateOf(0) }
        val canAddToHomeScreen = remember { actions.canAddToHomeScreen() }

        LaunchedEffect(reloadRequest) {
            repository.getWidgets(client, room.roomId)
                .onSuccess { widgets = it.toImmutableList() }
                .onFailure { Timber.w(it, "Failed to load the widgets of ${room.roomId}") }
        }

        fun handleEvent(event: RoomWidgetsEvent) {
            when (event) {
                RoomWidgetsEvent.ShowList -> {
                    isListVisible = true
                    reloadRequest++
                }
                RoomWidgetsEvent.HideList -> isListVisible = false
                is RoomWidgetsEvent.Open -> {
                    isListVisible = false
                    actions.open(event.widget.toConfig())
                }
                is RoomWidgetsEvent.AddToHomeScreen -> actions.addToHomeScreen(event.widget.toConfig())
            }
        }

        return RoomWidgetsState(
            widgets = widgets,
            isListVisible = isListVisible,
            canAddToHomeScreen = canAddToHomeScreen,
            eventSink = ::handleEvent,
        )
    }

    private fun RoomWidget.toConfig() = HomeScreenWidgetConfig(
        sessionId = room.sessionId.value,
        roomId = room.roomId.value,
        widgetId = id,
        widgetName = name,
        roomName = room.info().name ?: room.roomId.value,
    )
}
