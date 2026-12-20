/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RoomStateReaderTest {
    private val types = listOf("im.vector.modular.widgets", "m.widget")

    @Test
    fun `the current widget state of each joined room is picked from a sync response`() {
        val body = """
            {"next_batch":"s1","rooms":{"join":{
              "!a:x":{"state":{"events":[
                {"type":"im.vector.modular.widgets","state_key":"w1","content":{"url":"https://old"}},
                {"type":"im.vector.modular.widgets","state_key":"w2","content":{"url":"https://two"}},
                {"type":"m.room.name","state_key":"","content":{"name":"A"}}
              ]},"timeline":{"events":[
                {"type":"im.vector.modular.widgets","state_key":"w1","content":{"url":"https://new"}},
                {"type":"im.vector.modular.widgets","state_key":"w2","content":{}},
                {"type":"im.vector.modular.widgets","content":{"not":"state"}}
              ]}},
              "!b:x":{"state":{"events":[]},"timeline":{"events":[]}},
              "!c:x":{"state":{"events":[{"type":"m.widget","state_key":"w","content":{"url":"https://c"}}]}}
            }}}
        """.trimIndent()
        val result = RoomStateReader.parseJoinedRoomsState(body, types)
        assertThat(result.keys).containsExactly("!a:x", "!c:x")
        // The timeline is newer than the state; an emptied widget is a removed one
        assertThat(result.getValue("!a:x").single()).contains("https://new")
        assertThat(result.getValue("!c:x").single()).contains("https://c")
    }

    @Test
    fun `a response without rooms gives nothing`() {
        assertThat(RoomStateReader.parseJoinedRoomsState("""{"next_batch":"s1"}""", types)).isEmpty()
    }
}
