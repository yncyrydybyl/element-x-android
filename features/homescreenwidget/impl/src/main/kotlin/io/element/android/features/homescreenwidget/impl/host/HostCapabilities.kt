/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

/**
 * The capabilities the Rust widget driver does not know, which the app grants and serves itself.
 *
 * The driver drops any capability it does not know, so a widget that cannot start without one of these
 * (NeoBoard asks for TURN servers and file uploads) would otherwise always report missing capabilities.
 * [WidgetWebViewBridge] notes what the widget asks for, the approver asks the user about it alongside
 * the rest, and the bridge then reports it as granted and answers the matching requests itself.
 */
class HostCapabilities {
    /** What the widget asked for, among [SUPPORTED]. */
    @Volatile
    var requested: Set<String> = emptySet()

    /** What the user granted, among [requested]. */
    @Volatile
    var granted: Set<String> = emptySet()
        private set

    fun requestedKinds(): Set<WidgetCapabilityKind> = requested.mapNotNull(::kindOf).toSet()

    /** Grants what was requested of the [kinds] the user agreed to. */
    fun grant(kinds: Set<WidgetCapabilityKind>) {
        granted = requested.filter { kindOf(it) in kinds }.toSet()
    }

    /** Added to the fingerprint of the driver's capabilities, so a decision covers these too. */
    fun fingerprintSuffix(): String = requested.sorted().joinToString(separator = "") { "|host:$it" }

    companion object {
        const val TURN_SERVERS = "town.robin.msc3846.turn_servers"
        const val UPLOAD_FILE = "org.matrix.msc4039.upload_file"
        val SUPPORTED = setOf(TURN_SERVERS, UPLOAD_FILE)

        fun kindOf(capability: String): WidgetCapabilityKind? = when (capability) {
            TURN_SERVERS -> WidgetCapabilityKind.TurnServers
            UPLOAD_FILE -> WidgetCapabilityKind.Upload
            else -> null
        }
    }
}
