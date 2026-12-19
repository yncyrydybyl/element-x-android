/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.widget

import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilitiesApprover
import org.matrix.rustcomponents.sdk.WidgetCapabilities
import org.matrix.rustcomponents.sdk.WidgetCapabilitiesProvider
import org.matrix.rustcomponents.sdk.WidgetEventFilter
import timber.log.Timber

/**
 * Grants a widget all the capabilities it asks for if the [approver] agrees, none otherwise.
 */
internal class ApproverWidgetCapabilitiesProvider(
    private val approver: MatrixWidgetCapabilitiesApprover,
) : WidgetCapabilitiesProvider {
    override fun acquireCapabilities(capabilities: WidgetCapabilities): WidgetCapabilities {
        val approved = try {
            approver.approve(capabilities.toMatrixWidgetCapabilities())
        } catch (e: Exception) {
            Timber.e(e, "Failed to ask for widget capabilities, granting none")
            false
        }
        return if (approved) capabilities else NO_CAPABILITIES
    }

    private companion object {
        val NO_CAPABILITIES = WidgetCapabilities(
            read = emptyList(),
            send = emptyList(),
            requiresClient = false,
            updateDelayedEvent = false,
            sendDelayedEvent = false,
            downloadFiles = false,
            rtcTransports = false,
        )
    }
}

internal fun WidgetCapabilities.toMatrixWidgetCapabilities() = MatrixWidgetCapabilities(
    read = read.map { it.describe() },
    send = send.map { it.describe() },
    requiresClient = requiresClient,
    sendDelayedEvent = sendDelayedEvent,
    updateDelayedEvent = updateDelayedEvent,
    downloadFiles = downloadFiles,
)

private fun WidgetEventFilter.describe(): String = when (this) {
    is WidgetEventFilter.MessageLikeWithType -> eventType
    is WidgetEventFilter.RoomMessageWithMsgtype -> "m.room.message#$msgtype"
    is WidgetEventFilter.StateWithType -> eventType
    is WidgetEventFilter.StateWithTypeAndStateKey -> "$eventType#$stateKey"
    is WidgetEventFilter.ToDevice -> "to_device:$eventType"
}
