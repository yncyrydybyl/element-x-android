/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.api.widget

/**
 * The capabilities a widget asks for, in a form that can be shown to the user.
 *
 * @property read the events the widget wants to read, each described as `type`, `type#state_key` or `m.room.message#msgtype`.
 * @property send the events the widget wants to send, described as for [read].
 * @property requiresClient whether the widget wants to be told it is running inside a Matrix client.
 * @property sendDelayedEvent whether the widget wants to send delayed events.
 * @property updateDelayedEvent whether the widget wants to update delayed events.
 * @property downloadFiles whether the widget wants to download media.
 */
data class MatrixWidgetCapabilities(
    val read: List<String>,
    val send: List<String>,
    val requiresClient: Boolean,
    val sendDelayedEvent: Boolean,
    val updateDelayedEvent: Boolean,
    val downloadFiles: Boolean,
) {
    /** Whether nothing at all is asked for, or granted. */
    fun isEmpty() = read.isEmpty() && send.isEmpty() && !requiresClient && !sendDelayedEvent && !updateDelayedEvent && !downloadFiles

    /** A stable fingerprint of these capabilities, to remember the user's decision about them. */
    fun fingerprint(): String = buildList {
        addAll(read.sorted().map { "r:$it" })
        addAll(send.sorted().map { "s:$it" })
        if (requiresClient) add("client")
        if (sendDelayedEvent) add("delayed:send")
        if (updateDelayedEvent) add("delayed:update")
        if (downloadFiles) add("download")
    }.joinToString(separator = "|")

    companion object {
        val NONE = MatrixWidgetCapabilities(
            read = emptyList(),
            send = emptyList(),
            requiresClient = false,
            sendDelayedEvent = false,
            updateDelayedEvent = false,
            downloadFiles = false,
        )
    }
}

/**
 * Decides which of the capabilities a widget asks for it may have.
 *
 * [approve] is called from a background thread and may block while the user decides.
 */
fun interface MatrixWidgetCapabilitiesApprover {
    /**
     * @param requested the capabilities the widget asks for.
     * @return the ones it may have: all of them, some of them, or [MatrixWidgetCapabilities.NONE].
     */
    fun approve(requested: MatrixWidgetCapabilities): MatrixWidgetCapabilities
}
