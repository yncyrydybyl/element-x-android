/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.data

import android.net.Uri
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * A widget added to a room, as described by its `im.vector.modular.widgets` or `m.widget` state event.
 *
 * @property id the widget id, unique in the room.
 * @property name a name to show to the user.
 * @property type the widget type, for instance `m.custom`, `m.etherpad` or `m.jitsi`.
 * @property url the URL template of the widget, which may contain `$placeholders`.
 * @property data the widget's data, used to fill in placeholders of [url].
 * @property waitForIframeLoad whether the client starts the widget API once the page has loaded, rather than waiting for the widget to say so.
 */
data class RoomWidget(
    val id: String,
    val name: String,
    val type: String,
    val url: String,
    val data: Map<String, String>,
    val waitForIframeLoad: Boolean,
) {
    /**
     * The URL to hand to the Rust SDK: placeholders backed by [data] are filled in, and the widget API parameters are added if missing.
     * The SDK fills in the standard `$matrix_*` placeholders itself.
     */
    fun rawUrlForSdk(): String {
        var result = url
        // Replace longer keys first, so `$foo_bar` is not broken by `$foo`
        data.entries.sortedByDescending { it.key.length }.forEach { (key, value) ->
            if (!key.startsWith("matrix_") && !key.startsWith("org.matrix")) {
                result = result.replace("$$key", Uri.encode(value))
            }
        }
        val uri = Uri.parse(result)
        val builder = uri.buildUpon()
        if (uri.getQueryParameter("widgetId") == null) {
            builder.appendQueryParameter("widgetId", id)
        }
        if (uri.getQueryParameter("parentUrl") == null) {
            // The WebView hosts the widget at the top level, so the "parent" the widget talks to is its own origin.
            builder.appendQueryParameter("parentUrl", "${uri.scheme}://${uri.encodedAuthority}")
        }
        // Uri.Builder encodes `$`, which would break the placeholders left for the SDK
        return builder.build().toString().replace("%24", "$")
    }

    companion object {
        const val LEGACY_EVENT_TYPE = "im.vector.modular.widgets"
        const val EVENT_TYPE = "m.widget"

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Parses a raw state event, returning null if it does not describe a usable widget.
         */
        fun fromStateEvent(rawEvent: String): RoomWidget? {
            val event = runCatchingExceptions { json.parseToJsonElement(rawEvent) as? JsonObject }.getOrNull() ?: return null
            val content = event["content"] as? JsonObject ?: return null
            val stateKey = event.string("state_key")
            val id = content.string("id") ?: stateKey ?: return null
            val url = content.string("url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return null
            val type = content.string("type").orEmpty()
            val data = (content["data"] as? JsonObject)
                ?.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.contentOrNull?.let { key to it } }
                ?.toMap()
                .orEmpty()
            val name = content.string("name")?.takeIf { it.isNotBlank() }
                ?: data["title"]?.takeIf { it.isNotBlank() }
                ?: type.takeIf { it.isNotBlank() }
                ?: id
            val waitForIframeLoad = (content["waitForIframeLoad"] as? JsonPrimitive)?.booleanOrNull ?: true
            return RoomWidget(
                id = id,
                name = name,
                type = type,
                url = url,
                data = data,
                waitForIframeLoad = waitForIframeLoad,
            )
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.contentOrNull
    }
}
