/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import android.util.Base64
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.core.extensions.mapCatchingExceptions
import io.element.android.libraries.matrix.api.MatrixClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Answers the widget API requests behind [HostCapabilities], which the Rust widget driver does not know,
 * and reports those capabilities to the widget as granted when the user granted them.
 *
 * [client] is the session the widget runs in, or null where nothing may be served.
 */
class HostWidgetActions(
    private val client: MatrixClient?,
    val capabilities: HostCapabilities,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val ownRequestIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var scope: CoroutineScope? = null
    private var postToWidget: suspend (String) -> Unit = {}
    private var turnServersJob: Job? = null

    /**
     * Starts serving requests in [scope]; [post] hands a message to the widget.
     */
    fun attach(scope: CoroutineScope, post: suspend (String) -> Unit) {
        this.scope = scope
        this.postToWidget = post
    }

    fun detach() {
        turnServersJob?.cancel()
        scope = null
    }

    /**
     * Looks at a message from the widget before the driver gets it.
     *
     * @return true if the app answered it, so the driver must not see it.
     */
    fun onFromWidget(message: String): Boolean {
        val request = tryOrNull { json.parseToJsonElement(message).jsonObject } ?: return false
        val api = request.string("api")
        val action = request.string("action")
        if (request["response"] != null) {
            if (api != TO_WIDGET) return false
            // An answer to a request of the app's own: the driver never sent it
            if (ownRequestIds.remove(request.string("requestId"))) return true
            if (action == ACTION_CAPABILITIES) noteRequested(request)
            return false
        }
        if (api != FROM_WIDGET) return false
        when (action) {
            ACTION_WATCH_TURN_SERVERS -> ifGranted(request, HostCapabilities.TURN_SERVERS) { client ->
                respond(request, JsonObject(emptyMap()))
                watchTurnServers(client, request.string("widgetId"))
            }
            ACTION_UNWATCH_TURN_SERVERS -> {
                turnServersJob?.cancel()
                launch { respond(request, JsonObject(emptyMap())) }
            }
            ACTION_GET_MEDIA_CONFIG -> ifGranted(request, HostCapabilities.UPLOAD_FILE) { client ->
                val maxSize = client.getMaxFileUploadSize().getOrNull()
                respond(request, buildJsonObject { maxSize?.let { put("m.upload.size", it) } })
            }
            ACTION_UPLOAD_FILE -> ifGranted(request, HostCapabilities.UPLOAD_FILE) { client -> upload(client, request) }
            else -> return false
        }
        return true
    }

    /**
     * Adds what the app grants itself to the capabilities the driver reports to the widget.
     */
    fun onToWidget(message: String): String {
        val granted = capabilities.granted
        if (granted.isEmpty() || !message.contains(ACTION_NOTIFY_CAPABILITIES)) return message
        val notification = tryOrNull { json.parseToJsonElement(message).jsonObject } ?: return message
        if (notification.string("api") != TO_WIDGET || notification.string("action") != ACTION_NOTIFY_CAPABILITIES) return message
        val data = notification["data"] as? JsonObject ?: return message
        val newData = JsonObject(
            data + mapOf(
                "requested" to data.withAdded("requested", capabilities.requested),
                "approved" to data.withAdded("approved", granted),
            )
        )
        return JsonObject(notification + ("data" to newData)).toString()
    }

    private fun noteRequested(response: JsonObject) {
        val asked = (response["response"] as? JsonObject)?.get("capabilities") as? JsonArray ?: return
        capabilities.requested = asked.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it in HostCapabilities.SUPPORTED }.toSet()
        if (capabilities.requested.isNotEmpty()) Timber.tag(LOG_TAG).d("the app serves %s itself", capabilities.requested)
    }

    private fun ifGranted(request: JsonObject, capability: String, block: suspend (MatrixClient) -> Unit) {
        launch {
            val client = client
            if (client != null && capability in capabilities.granted) {
                block(client)
            } else {
                respondError(request, "The widget may not use $capability")
            }
        }
    }

    private fun watchTurnServers(client: MatrixClient, widgetId: String?) {
        turnServersJob?.cancel()
        turnServersJob = launch {
            while (isActive) {
                val servers = withContext(Dispatchers.IO) { client.getTurnServersRaw() }
                    .mapCatchingExceptions { json.parseToJsonElement(it).jsonObject }
                    .onFailure { Timber.tag(LOG_TAG).w(it, "No TURN servers for the widget") }
                    .getOrNull()
                    ?: return@launch
                val requestId = UUID.randomUUID().toString()
                ownRequestIds += requestId
                val update = buildJsonObject {
                    put("api", TO_WIDGET)
                    put("widgetId", widgetId)
                    put("requestId", requestId)
                    put("action", ACTION_UPDATE_TURN_SERVERS)
                    put(
                        "data",
                        buildJsonObject {
                            servers["uris"]?.let { put("uris", it) }
                            servers["username"]?.let { put("username", it) }
                            servers["password"]?.let { put("password", it) }
                        }
                    )
                }
                postToWidget(update.toString())
                val ttlSeconds = (servers["ttl"] as? JsonPrimitive)?.longOrNull ?: DEFAULT_TURN_TTL_SECONDS
                delay((ttlSeconds * TURN_REFRESH_RATIO).toLong().coerceAtLeast(MIN_TURN_REFRESH_SECONDS) * 1000)
            }
        }
    }

    private suspend fun upload(client: MatrixClient, request: JsonObject) {
        // The page holding the widget turns the file into base64, as only text crosses into the app
        val file = (request["data"] as? JsonObject)?.get("file") as? JsonObject
        val base64 = file?.string("elementXBase64")
        if (base64 == null) {
            respondError(request, "No file to upload")
            return
        }
        val mimeType = file.string("type")?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val result = withContext(Dispatchers.IO) {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            client.uploadMedia(mimeType, bytes)
        }
        result.fold(
            onSuccess = { contentUri -> respond(request, buildJsonObject { put("content_uri", contentUri) }) },
            onFailure = {
                Timber.tag(LOG_TAG).e(it, "A widget upload failed")
                respondError(request, "The upload failed")
            },
        )
    }

    private suspend fun respond(request: JsonObject, response: JsonObject) {
        postToWidget(JsonObject(request + ("response" to response)).toString())
    }

    private suspend fun respondError(request: JsonObject, message: String) {
        respond(request, buildJsonObject { put("error", buildJsonObject { put("message", message) }) })
    }

    private fun launch(block: suspend CoroutineScope.() -> Unit): Job? = scope?.launch(block = block)

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.withAdded(key: String, added: Set<String>): JsonElement {
        val existing = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return JsonArray((existing + added).distinct().map(::JsonPrimitive))
    }

    private companion object {
        const val LOG_TAG = WidgetWebViewBridge.LOG_TAG
        const val TO_WIDGET = "toWidget"
        const val FROM_WIDGET = "fromWidget"
        const val ACTION_CAPABILITIES = "capabilities"
        const val ACTION_NOTIFY_CAPABILITIES = "notify_capabilities"
        const val ACTION_WATCH_TURN_SERVERS = "watch_turn_servers"
        const val ACTION_UNWATCH_TURN_SERVERS = "unwatch_turn_servers"
        const val ACTION_UPDATE_TURN_SERVERS = "update_turn_servers"
        const val ACTION_GET_MEDIA_CONFIG = "org.matrix.msc4039.get_media_config"
        const val ACTION_UPLOAD_FILE = "org.matrix.msc4039.upload_file"
        const val DEFAULT_TURN_TTL_SECONDS = 3600L
        const val MIN_TURN_REFRESH_SECONDS = 60L
        const val TURN_REFRESH_RATIO = 0.9
    }
}
