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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Inject
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.RoomWidget
import io.element.android.features.homescreenwidget.impl.data.RoomWidgetsRepository
import io.element.android.features.homescreenwidget.impl.shortcut.WidgetShortcutTarget
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.room.BaseRoom
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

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
        // Incremented to load the widgets again right away
        var reloadRequest by remember { mutableIntStateOf(0) }
        val canAddToHomeScreen = remember { actions.canAddToHomeScreen() }
        val canAddAppIcon = remember { actions.canAddAppIcon() }
        val coroutineScope = rememberCoroutineScope()

        suspend fun load() {
            repository.getWidgets(client, room.roomId)
                .onSuccess {
                    widgets = it.toImmutableList()
                    actions.syncShortcuts(room.sessionId.value, room.roomId.value, it.map { widget -> widget.toShortcutTarget() })
                }
                .onFailure { Timber.w(it, "Failed to load the widgets of ${room.roomId}") }
        }

        LaunchedEffect(reloadRequest) { load() }

        // A room says nothing when its widgets change, and what it does say, through its info, says nothing of them
        // either. So while the list is being looked at, look again every so often: a widget that someone else adds or
        // takes away turns up without the list having to be closed and opened, and a room nobody is looking at costs
        // nothing at all.
        LaunchedEffect(isListVisible) {
            while (isListVisible) {
                delay(RELOAD_INTERVAL)
                load()
            }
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
                is RoomWidgetsEvent.AddAppIcon -> coroutineScope.launch { actions.addAppIcon(event.widget.toShortcutTarget()) }
            }
        }

        return RoomWidgetsState(
            widgets = widgets,
            isListVisible = isListVisible,
            canAddToHomeScreen = canAddToHomeScreen,
            canAddAppIcon = canAddAppIcon,
            eventSink = ::handleEvent,
        )
    }

    private fun RoomWidget.toShortcutTarget() = WidgetShortcutTarget(config = toConfig(), url = url)

    private fun RoomWidget.toConfig() = HomeScreenWidgetConfig(
        sessionId = room.sessionId.value,
        roomId = room.roomId.value,
        widgetId = id,
        widgetName = name,
        roomName = room.info().name ?: room.roomId.value,
    )

    private companion object {
        val RELOAD_INTERVAL = 10.seconds
    }
}
