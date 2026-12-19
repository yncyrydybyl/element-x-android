/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomWidgetTest {
    @Test
    fun `a legacy widget state event is parsed`() {
        val widget = RoomWidget.fromStateEvent(
            """
            {
              "type": "im.vector.modular.widgets",
              "state_key": "dashboard",
              "content": {
                "id": "dashboard",
                "type": "m.custom",
                "name": "Team dashboard",
                "url": "https://dash.example.org/?room=${'$'}matrix_room_id&board=${'$'}board",
                "data": { "board": "eng team", "count": 3 },
                "waitForIframeLoad": false
              }
            }
            """.trimIndent()
        )
        assertThat(widget).isEqualTo(
            RoomWidget(
                id = "dashboard",
                name = "Team dashboard",
                type = "m.custom",
                url = "https://dash.example.org/?room=${'$'}matrix_room_id&board=${'$'}board",
                data = mapOf("board" to "eng team", "count" to "3"),
                waitForIframeLoad = false,
            )
        )
    }

    @Test
    fun `the name falls back to the title, then the type`() {
        val withTitle = RoomWidget.fromStateEvent(
            """{"state_key":"a","content":{"type":"m.etherpad","url":"https://pad.example.org","data":{"title":"Notes"}}}"""
        )
        val withType = RoomWidget.fromStateEvent("""{"state_key":"b","content":{"type":"m.etherpad","url":"https://pad.example.org"}}""")
        assertThat(withTitle?.name).isEqualTo("Notes")
        assertThat(withTitle?.id).isEqualTo("a")
        assertThat(withType?.name).isEqualTo("m.etherpad")
        assertThat(withType?.waitForIframeLoad).isTrue()
    }

    @Test
    fun `deleted or unusable widgets are ignored`() {
        assertThat(RoomWidget.fromStateEvent("""{"state_key":"a","content":{}}""")).isNull()
        assertThat(RoomWidget.fromStateEvent("""{"state_key":"a","content":{"url":"javascript:alert(1)"}}""")).isNull()
        assertThat(RoomWidget.fromStateEvent("not json")).isNull()
    }

    @Test
    fun `the SDK url fills in data placeholders, adds widget API parameters and keeps SDK placeholders`() {
        val widget = RoomWidget(
            id = "dashboard",
            name = "Team dashboard",
            type = "m.custom",
            url = "https://dash.example.org/view?room=${'$'}matrix_room_id&board=${'$'}board&b=${'$'}board_id",
            data = mapOf("board" to "eng team", "board_id" to "42"),
            waitForIframeLoad = true,
        )
        assertThat(widget.rawUrlForSdk()).isEqualTo(
            "https://dash.example.org/view?room=${'$'}matrix_room_id&board=eng%20team&b=42&widgetId=dashboard&parentUrl=https%3A%2F%2Fdash.example.org"
        )
    }

    @Test
    fun `the SDK url keeps widget API parameters already present`() {
        val widget = RoomWidget(
            id = "w",
            name = "w",
            type = "m.custom",
            url = "https://example.org/?widgetId=${'$'}matrix_widget_id&parentUrl=https%3A%2F%2Fapp.element.io",
            data = emptyMap(),
            waitForIframeLoad = true,
        )
        assertThat(widget.rawUrlForSdk()).isEqualTo("https://example.org/?widgetId=${'$'}matrix_widget_id&parentUrl=https%3A%2F%2Fapp.element.io")
    }
}
