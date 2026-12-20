/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.room

import com.google.common.truth.Truth.assertThat
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetConfig
import io.element.android.features.homescreenwidget.impl.data.RoomWidgetsRepository
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.test.A_ROOM_ID
import io.element.android.libraries.matrix.test.A_ROOM_NAME
import io.element.android.libraries.matrix.test.A_SESSION_ID
import io.element.android.libraries.matrix.test.FakeMatrixClient
import io.element.android.libraries.matrix.test.room.FakeBaseRoom
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.test
import kotlinx.coroutines.test.runTest
import org.junit.Test

class RoomWidgetsPresenterTest : RobolectricTest() {
    private val dashboardEvent = """
        {"type":"im.vector.modular.widgets","state_key":"dashboard",
         "content":{"id":"dashboard","type":"m.custom","name":"Team dashboard","url":"https://dash.example.org"}}
    """.trimIndent()
    private val callEvent = """
        {"type":"im.vector.modular.widgets","state_key":"call",
         "content":{"id":"call","type":"m.call","name":"Call","url":"https://call.example.org"}}
    """.trimIndent()

    @Test
    fun `present - the widgets of the room are listed, without call widgets`() = runTest {
        val presenter = createPresenter(legacyEvents = listOf(dashboardEvent, callEvent))
        presenter.test {
            assertThat(awaitItem().widgets).isEmpty()
            val state = awaitItem()
            assertThat(state.widgets.map { it.id }).containsExactly("dashboard")
            assertThat(state.isListVisible).isFalse()
            assertThat(state.canAddToHomeScreen).isTrue()
        }
    }

    @Test
    fun `present - the list can be shown, and opening a widget hides it`() = runTest {
        val actions = FakeRoomWidgetActions()
        val presenter = createPresenter(legacyEvents = listOf(dashboardEvent), actions = actions)
        presenter.test {
            skipItems(1)
            val loaded = awaitItem()
            loaded.eventSink(RoomWidgetsEvent.ShowList)
            assertThat(awaitItem().isListVisible).isTrue()
            // Showing the list also reloads the widgets
            assertThat(awaitItem().isListVisible).isTrue()
            loaded.eventSink(RoomWidgetsEvent.Open(loaded.widgets.single()))
            assertThat(awaitItem().isListVisible).isFalse()
            assertThat(actions.opened).containsExactly(
                HomeScreenWidgetConfig(
                    sessionId = A_SESSION_ID.value,
                    roomId = A_ROOM_ID.value,
                    widgetId = "dashboard",
                    widgetName = "Team dashboard",
                    roomName = A_ROOM_NAME,
                )
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `present - a widget can be added to the home screen`() = runTest {
        val actions = FakeRoomWidgetActions()
        val presenter = createPresenter(legacyEvents = listOf(dashboardEvent), actions = actions)
        presenter.test {
            skipItems(1)
            val loaded = awaitItem()
            loaded.eventSink(RoomWidgetsEvent.AddToHomeScreen(loaded.widgets.single()))
            assertThat(actions.addedToHomeScreen.map { it.widgetId }).containsExactly("dashboard")
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun createPresenter(
        legacyEvents: List<String>,
        actions: RoomWidgetActions = FakeRoomWidgetActions(),
    ) = RoomWidgetsPresenter(
        room = FakeBaseRoom(),
        client = FakeMatrixClient(
            getRoomStateEventsRawLambda = { _: RoomId, eventType: String ->
                Result.success(if (eventType == "im.vector.modular.widgets") legacyEvents else emptyList())
            },
        ),
        repository = RoomWidgetsRepository(),
        actions = actions,
    )
}

private class FakeRoomWidgetActions : RoomWidgetActions {
    val opened = mutableListOf<HomeScreenWidgetConfig>()
    val addedToHomeScreen = mutableListOf<HomeScreenWidgetConfig>()
    override fun open(config: HomeScreenWidgetConfig) {
        opened += config
    }

    override fun canAddToHomeScreen() = true

    override fun addToHomeScreen(config: HomeScreenWidgetConfig) {
        addedToHomeScreen += config
    }
}
