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
 * Grants a widget the capabilities the [approver] agrees to, and nothing else.
 */
internal class ApproverWidgetCapabilitiesProvider(
    private val approver: MatrixWidgetCapabilitiesApprover,
) : WidgetCapabilitiesProvider {
    override fun acquireCapabilities(capabilities: WidgetCapabilities): WidgetCapabilities {
        val approved = try {
            approver.approve(capabilities.toMatrixWidgetCapabilities())
        } catch (e: Exception) {
            Timber.e(e, "Failed to ask for widget capabilities, granting none")
            MatrixWidgetCapabilities.NONE
        }
        if (approved.isEmpty()) return NO_CAPABILITIES
        return WidgetCapabilities(
            read = capabilities.read.filter { it.describe() in approved.read },
            send = capabilities.send.filter { it.describe() in approved.send },
            requiresClient = capabilities.requiresClient && approved.requiresClient,
            updateDelayedEvent = capabilities.updateDelayedEvent && approved.updateDelayedEvent,
            sendDelayedEvent = capabilities.sendDelayedEvent && approved.sendDelayedEvent,
            downloadFiles = capabilities.downloadFiles && approved.downloadFiles,
            rtcTransports = capabilities.rtcTransports,
        )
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
