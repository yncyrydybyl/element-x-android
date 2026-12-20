/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.matrix.test.FakeMatrixClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HostWidgetActionsTest {
    private val capabilitiesResponse = """
        {"api":"toWidget","widgetId":"w","requestId":"1","action":"capabilities","data":{},
         "response":{"capabilities":["org.matrix.msc2762.receive.state_event:m.room.name","town.robin.msc3846.turn_servers",
         "org.matrix.msc4039.upload_file"]}}
    """.trimIndent()
    private val notification = """
        {"api":"toWidget","widgetId":"w","requestId":"2","action":"notify_capabilities",
         "data":{"requested":["org.matrix.msc2762.receive.state_event:m.room.name"],
         "approved":["org.matrix.msc2762.receive.state_event:m.room.name"]}}
    """.trimIndent()

    @Test
    fun `the capabilities the app serves are noted, and the response still goes to the driver`() {
        val actions = HostWidgetActions(FakeMatrixClient(), HostCapabilities())
        assertThat(actions.onFromWidget(capabilitiesResponse)).isFalse()
        assertThat(actions.capabilities.requested).containsExactly(HostCapabilities.TURN_SERVERS, HostCapabilities.UPLOAD_FILE)
        assertThat(actions.capabilities.requestedKinds()).containsExactly(WidgetCapabilityKind.TurnServers, WidgetCapabilityKind.Upload)
    }

    @Test
    fun `only what the user granted is added to the capabilities reported to the widget`() {
        val actions = HostWidgetActions(FakeMatrixClient(), HostCapabilities())
        actions.onFromWidget(capabilitiesResponse)
        assertThat(actions.onToWidget(notification)).isEqualTo(notification)
        actions.capabilities.grant(setOf(WidgetCapabilityKind.TurnServers))
        val data = Json.parseToJsonElement(actions.onToWidget(notification)).jsonObject["data"]!!.jsonObject
        assertThat(data["approved"]!!.jsonArray.map { it.jsonPrimitive.content })
            .containsExactly("org.matrix.msc2762.receive.state_event:m.room.name", HostCapabilities.TURN_SERVERS)
        assertThat(data["requested"]!!.jsonArray.map { it.jsonPrimitive.content }).contains(HostCapabilities.UPLOAD_FILE)
    }

    @Test
    fun `requests for capabilities that were not granted are refused by the app, not the driver`() = runTest {
        val actions = HostWidgetActions(FakeMatrixClient(), HostCapabilities())
        val posted = mutableListOf<String>()
        actions.attach(this) { posted += it }
        actions.onFromWidget(capabilitiesResponse)
        val upload = """{"api":"fromWidget","widgetId":"w","requestId":"3","action":"org.matrix.msc4039.upload_file","data":{}}"""
        assertThat(actions.onFromWidget(upload)).isTrue()
        runCurrent()
        val response = Json.parseToJsonElement(posted.single()).jsonObject["response"]!!.jsonObject
        assertThat(response["error"]).isNotNull()
        actions.detach()
    }

    @Test
    fun `the media config is answered once uploads are granted`() = runTest {
        val actions = HostWidgetActions(FakeMatrixClient(getMaxUploadSizeResult = { Result.success(MAX_SIZE) }), HostCapabilities())
        val posted = mutableListOf<String>()
        actions.attach(this) { posted += it }
        actions.onFromWidget(capabilitiesResponse)
        actions.capabilities.grant(setOf(WidgetCapabilityKind.Upload))
        val config = """{"api":"fromWidget","widgetId":"w","requestId":"4","action":"org.matrix.msc4039.get_media_config","data":{}}"""
        assertThat(actions.onFromWidget(config)).isTrue()
        runCurrent()
        val message = Json.parseToJsonElement(posted.single()).jsonObject
        assertThat(message["requestId"]!!.jsonPrimitive.content).isEqualTo("4")
        assertThat(message["response"]!!.jsonObject["m.upload.size"]!!.jsonPrimitive.content).isEqualTo(MAX_SIZE.toString())
        actions.detach()
    }

    @Test
    fun `other requests go to the driver`() {
        val actions = HostWidgetActions(FakeMatrixClient(), HostCapabilities())
        assertThat(actions.onFromWidget("""{"api":"fromWidget","requestId":"5","action":"send_event","data":{}}""")).isFalse()
        assertThat(actions.onFromWidget("not json")).isFalse()
    }

    private companion object {
        const val MAX_SIZE = 1024L
    }
}
