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
import timber.log.Timber

/**
 * Grants only what the user already allowed this widget: used where nobody can be asked, such as background refreshes.
 */
class StoredCapabilitiesApprover(
    private val store: HomeScreenWidgetStore,
    private val widgetKey: String,
    override val hostCapabilities: HostCapabilities = HostCapabilities(),
) : WidgetCapabilitiesApprover {
    override fun approve(requested: MatrixWidgetCapabilities): MatrixWidgetCapabilities {
        if (requested.isEmpty() && hostCapabilities.requested.isEmpty()) return requested
        val granted = store.grantedKinds(widgetKey, fingerprintOf(requested)) ?: return MatrixWidgetCapabilities.NONE
        hostCapabilities.grant(granted)
        return requested.restrictedTo(granted)
    }
}

/**
 * Approves what a widget asks of the SDK, and of the app through [hostCapabilities].
 */
sealed interface WidgetCapabilitiesApprover : MatrixWidgetCapabilitiesApprover {
    val hostCapabilities: HostCapabilities

    fun fingerprintOf(requested: MatrixWidgetCapabilities) = requested.fingerprint() + hostCapabilities.fingerprintSuffix()
}

/**
 * Asks the user, through [pendingRequest], which of the capabilities a widget asks for it may have,
 * unless they already answered the same request for the same widget.
 */
class InteractiveCapabilitiesApprover(
    private val store: HomeScreenWidgetStore,
    private val widgetKey: String,
    override val hostCapabilities: HostCapabilities = HostCapabilities(),
) : WidgetCapabilitiesApprover {
    data class Request(
        val capabilities: MatrixWidgetCapabilities,
        val groups: List<WidgetCapabilityGroup>,
        internal val decision: CompletableDeferred<Set<WidgetCapabilityKind>>,
    )

    private val _pendingRequest = MutableStateFlow<Request?>(null)
    val pendingRequest: StateFlow<Request?> = _pendingRequest

    override fun approve(requested: MatrixWidgetCapabilities): MatrixWidgetCapabilities {
        val hostKinds = hostCapabilities.requestedKinds()
        if (requested.isEmpty() && hostKinds.isEmpty()) return requested
        val fingerprint = fingerprintOf(requested)
        store.grantedKinds(widgetKey, fingerprint)?.let { remembered ->
            hostCapabilities.grant(remembered)
            return requested.restrictedTo(remembered)
        }
        val groups = requested.group() + hostKinds.sortedBy { it.ordinal }.map { WidgetCapabilityGroup(it) }
        val request = Request(requested, groups, CompletableDeferred())
        _pendingRequest.value = request
        Timber.d("Asking about %s for %s", request.groups.map { it.kind }, widgetKey)
        // Called on an SDK background thread, which can wait for the user
        val granted = runBlocking { request.decision.await() }
        _pendingRequest.value = null
        Timber.d("Granted %s to %s", granted, widgetKey)
        if (granted.isNotEmpty()) {
            store.setGrantedKinds(widgetKey, fingerprint, granted)
        }
        hostCapabilities.grant(granted)
        return requested.restrictedTo(granted)
    }

    /** Answers the pending request with the kinds the user ticked; an empty set denies everything. */
    fun answer(granted: Set<WidgetCapabilityKind>) {
        _pendingRequest.value?.decision?.complete(granted)
    }

    /** Answers the pending request with everything it asked for, or nothing. */
    fun answerAll(approved: Boolean) {
        val request = _pendingRequest.value ?: return
        answer(if (approved) request.groups.map { it.kind }.toSet() else emptySet())
    }
}
