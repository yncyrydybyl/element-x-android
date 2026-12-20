/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities

/**
 * The kinds of thing a widget can ask to do. A widget asks in raw event types, which say nothing to
 * the person deciding, so each type is put under the kind it belongs to and the user answers per kind.
 */
enum class WidgetCapabilityKind {
    Messages,
    Members,
    RoomDetails,
    Widgets,
    Calls,
    ToDevice,
    OwnData,
    Download,
    Upload,
    TurnServers,
    DelayedEvents,
    ClientInfo,
}

/**
 * One thing a widget asks to do, and the raw capabilities it stands for.
 */
data class WidgetCapabilityGroup(
    val kind: WidgetCapabilityKind,
    val read: List<String> = emptyList(),
    val send: List<String> = emptyList(),
) {
    /** The event types behind this group, without state keys or message types, for the ones worth naming. */
    val eventTypes: List<String>
        get() = (read + send)
            .map { it.removePrefix(TO_DEVICE_PREFIX).substringBefore('#') }
            .distinct()
            .sorted()
}

private const val TO_DEVICE_PREFIX = "to_device:"

/**
 * Sorts what a widget asks for into the kinds a person can answer, in a stable order.
 */
fun MatrixWidgetCapabilities.group(): List<WidgetCapabilityGroup> {
    val read = read.groupBy { kindOf(it) }
    val send = send.groupBy { kindOf(it) }
    val eventKinds = (read.keys + send.keys).sortedBy { it.ordinal }.map { kind ->
        WidgetCapabilityGroup(kind = kind, read = read[kind].orEmpty(), send = send[kind].orEmpty())
    }
    return buildList {
        addAll(eventKinds)
        if (downloadFiles) add(WidgetCapabilityGroup(WidgetCapabilityKind.Download))
        if (sendDelayedEvent || updateDelayedEvent) add(WidgetCapabilityGroup(WidgetCapabilityKind.DelayedEvents))
        if (requiresClient) add(WidgetCapabilityGroup(WidgetCapabilityKind.ClientInfo))
    }
}

/**
 * Turns the kinds the user agreed to back into capabilities for the SDK, keeping only what [requested] asked for.
 */
fun MatrixWidgetCapabilities.restrictedTo(granted: Set<WidgetCapabilityKind>): MatrixWidgetCapabilities {
    return MatrixWidgetCapabilities(
        read = read.filter { kindOf(it) in granted },
        send = send.filter { kindOf(it) in granted },
        requiresClient = requiresClient && WidgetCapabilityKind.ClientInfo in granted,
        sendDelayedEvent = sendDelayedEvent && WidgetCapabilityKind.DelayedEvents in granted,
        updateDelayedEvent = updateDelayedEvent && WidgetCapabilityKind.DelayedEvents in granted,
        downloadFiles = downloadFiles && WidgetCapabilityKind.Download in granted,
    )
}

private fun kindOf(entry: String): WidgetCapabilityKind {
    if (entry.startsWith(TO_DEVICE_PREFIX)) return WidgetCapabilityKind.ToDevice
    val type = entry.substringBefore('#')
    return when {
        type in MESSAGE_TYPES -> WidgetCapabilityKind.Messages
        type in MEMBER_TYPES -> WidgetCapabilityKind.Members
        type in WIDGET_TYPES -> WidgetCapabilityKind.Widgets
        CALL_PREFIXES.any { type.startsWith(it) } -> WidgetCapabilityKind.Calls
        type.startsWith("m.room.") || type.startsWith("m.space.") -> WidgetCapabilityKind.RoomDetails
        else -> WidgetCapabilityKind.OwnData
    }
}

private val MESSAGE_TYPES = setOf("m.room.message", "m.room.encrypted", "m.reaction", "m.room.redaction", "m.sticker")
private val MEMBER_TYPES = setOf("m.room.member", "m.room.third_party_invite")
private val WIDGET_TYPES = setOf("im.vector.modular.widgets", "m.widget", "io.element.widgets.layout")
private val CALL_PREFIXES = listOf("m.call", "org.matrix.msc3401.call", "io.element.call", "org.matrix.msc4143.rtc")
