/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl

import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.matrix.rustcomponents.sdk.Session
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Reads the current state of a room straight from the homeserver, for the state the Rust SDK does not expose, such as widgets.
 */
internal object RoomStateReader {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * @param sessionProvider gives the session to use. It is asked again after an expired token, because the
     * SDK rotates tokens on its own: a snapshot taken before the call can already be rejected by the homeserver.
     */
    suspend fun read(sessionProvider: () -> Session, roomId: String, eventType: String): List<String> {
        return try {
            readOnce(sessionProvider(), roomId, eventType)
        } catch (expired: ExpiredTokenException) {
            Timber.w("The token was rejected while reading the state of %s, trying again with a fresh one", roomId)
            // Give the SDK, which rotates the token on its own, a moment to publish the new one
            delay(TOKEN_REFRESH_DELAY_MS)
            readOnce(sessionProvider(), roomId, eventType)
        }
    }

    private const val TOKEN_REFRESH_DELAY_MS = 500L

    private class ExpiredTokenException : Exception()

    private fun readOnce(session: Session, roomId: String, eventType: String): List<String> {
        val encodedRoomId = URLEncoder.encode(roomId, Charsets.UTF_8.name())
        val url = URL("${session.homeserverUrl.trimEnd('/')}/_matrix/client/v3/rooms/$encodedRoomId/state")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer ${session.accessToken}")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw ExpiredTokenException()
            }
            if (code !in 200..299) {
                error("Failed to read the state of $roomId: HTTP $code")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return json.parseToJsonElement(body)
                .let { it as? JsonArray }
                .orEmpty()
                .filterIsInstance<JsonObject>()
                .filter { event -> event["type"]?.jsonPrimitive?.content == eventType }
                // A state event with empty content is a deleted one
                .filter { event -> (event["content"] as? JsonObject)?.isNotEmpty() == true }
                .map { it.toString() }
        } finally {
            connection.disconnect()
        }
    }
}
