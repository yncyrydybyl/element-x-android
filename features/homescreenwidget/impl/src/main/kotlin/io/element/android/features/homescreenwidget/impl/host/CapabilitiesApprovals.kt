/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilitiesApprover
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking

private fun MatrixWidgetCapabilities.isEmpty() = read.isEmpty() && send.isEmpty() && !sendDelayedEvent && !updateDelayedEvent && !downloadFiles

/**
 * Grants only the capabilities the user already approved for this widget: used where nobody can be asked, such as background refreshes.
 */
class StoredCapabilitiesApprover(
    private val store: HomeScreenWidgetStore,
    private val widgetKey: String,
) : MatrixWidgetCapabilitiesApprover {
    override fun approve(requested: MatrixWidgetCapabilities): Boolean {
        return requested.isEmpty() || store.isApproved(widgetKey, requested.fingerprint())
    }
}

/**
 * Asks the user, through [pendingRequest], to approve the capabilities a widget asks for, unless they already approved the same ones.
 */
class InteractiveCapabilitiesApprover(
    private val store: HomeScreenWidgetStore,
    private val widgetKey: String,
) : MatrixWidgetCapabilitiesApprover {
    data class Request(
        val capabilities: MatrixWidgetCapabilities,
        internal val decision: CompletableDeferred<Boolean>,
    )

    private val _pendingRequest = MutableStateFlow<Request?>(null)
    val pendingRequest: StateFlow<Request?> = _pendingRequest

    override fun approve(requested: MatrixWidgetCapabilities): Boolean {
        if (requested.isEmpty() || store.isApproved(widgetKey, requested.fingerprint())) {
            return true
        }
        val request = Request(requested, CompletableDeferred())
        _pendingRequest.value = request
        // Called on an SDK background thread, which can wait for the user
        val approved = runBlocking { request.decision.await() }
        _pendingRequest.value = null
        if (approved) {
            store.setApproved(widgetKey, requested.fingerprint())
        }
        return approved
    }

    fun answer(approved: Boolean) {
        _pendingRequest.value?.decision?.complete(approved)
    }
}
