/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.host

import com.google.common.truth.Truth.assertThat
import io.element.android.features.homescreenwidget.impl.data.HomeScreenWidgetStore
import io.element.android.libraries.matrix.api.widget.MatrixWidgetCapabilities
import io.element.android.tests.testutils.robolectric.RobolectricTest
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import kotlin.concurrent.thread

class CapabilitiesApprovalsTest : RobolectricTest() {
    private val store = HomeScreenWidgetStore(RuntimeEnvironment.getApplication())
    private val capabilities = MatrixWidgetCapabilities(
        read = listOf("m.room.message#m.text"),
        send = emptyList(),
        requiresClient = false,
        sendDelayedEvent = false,
        updateDelayedEvent = false,
        downloadFiles = false,
    )

    @Test
    fun `nothing is granted in the background until the user approved it`() {
        val approver = StoredCapabilitiesApprover(store, "key")
        assertThat(approver.approve(capabilities).isEmpty()).isTrue()
        store.setGrantedKinds("key", capabilities.fingerprint(), setOf(WidgetCapabilityKind.Messages))
        assertThat(approver.approve(capabilities)).isEqualTo(capabilities)
        // Another request, which the user never saw, is not covered by that answer
        assertThat(approver.approve(capabilities.copy(send = listOf("m.room.message#m.text"))).isEmpty()).isTrue()
    }

    @Test
    fun `asking for no capability needs no approval`() {
        val noCapabilities = capabilities.copy(read = emptyList())
        assertThat(StoredCapabilitiesApprover(store, "key").approve(noCapabilities)).isEqualTo(noCapabilities)
        assertThat(InteractiveCapabilitiesApprover(store, "key").approve(noCapabilities)).isEqualTo(noCapabilities)
    }

    @Test
    fun `the user's answer is remembered`() {
        val approver = InteractiveCapabilitiesApprover(store, "key")
        var result: MatrixWidgetCapabilities? = null
        val sdkThread = thread { result = approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        assertThat(approver.pendingRequest.value?.capabilities).isEqualTo(capabilities)
        approver.answerAll(true)
        sdkThread.join()
        assertThat(result).isEqualTo(capabilities)
        assertThat(approver.pendingRequest.value).isNull()
        // Asked again for the same thing, the user is not bothered
        assertThat(approver.approve(capabilities)).isEqualTo(capabilities)
    }

    @Test
    fun `what the app serves itself is asked about with the rest, and granted through the host capabilities`() {
        val hostCapabilities = HostCapabilities().apply { requested = setOf(HostCapabilities.TURN_SERVERS) }
        val approver = InteractiveCapabilitiesApprover(store, "key", hostCapabilities)
        val sdkThread = thread { approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        assertThat(approver.pendingRequest.value?.groups?.map { it.kind }).contains(WidgetCapabilityKind.TurnServers)
        approver.answerAll(true)
        sdkThread.join()
        assertThat(hostCapabilities.granted).containsExactly(HostCapabilities.TURN_SERVERS)
        // The background refresh, with the same request, gets the same
        val background = HostCapabilities().apply { requested = setOf(HostCapabilities.TURN_SERVERS) }
        StoredCapabilitiesApprover(store, "key", background).approve(capabilities)
        assertThat(background.granted).containsExactly(HostCapabilities.TURN_SERVERS)
    }

    @Test
    fun `an answer from before the groups is asked again, not read as a refusal`() {
        // What an older version of the app wrote: the fingerprint of what was asked, and nothing about the groups
        val fingerprint = capabilities.fingerprint()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("matrix_home_screen_widgets", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("approved_capabilities_key", fingerprint)
            .commit()
        assertThat(store.grantedKinds("key", fingerprint)).isNull()
        val approver = InteractiveCapabilitiesApprover(store, "key")
        val sdkThread = thread { approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        approver.answerAll(true)
        sdkThread.join()
    }

    @Test
    fun `only the ticked kinds are granted`() {
        val asked = MatrixWidgetCapabilities(
            read = listOf("m.room.message#m.text", "net.nordeck.poll"),
            send = listOf("net.nordeck.poll"),
            requiresClient = true,
            sendDelayedEvent = false,
            updateDelayedEvent = false,
            downloadFiles = true,
        )
        val approver = InteractiveCapabilitiesApprover(store, "key")
        var result: MatrixWidgetCapabilities? = null
        val sdkThread = thread { result = approver.approve(asked) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        assertThat(approver.pendingRequest.value?.groups?.map { it.kind })
            .containsExactly(
                WidgetCapabilityKind.Messages,
                WidgetCapabilityKind.OwnData,
                WidgetCapabilityKind.Download,
                WidgetCapabilityKind.ClientInfo,
            )
            .inOrder()
        approver.answer(setOf(WidgetCapabilityKind.OwnData))
        sdkThread.join()
        assertThat(result).isEqualTo(
            asked.copy(read = listOf("net.nordeck.poll"), requiresClient = false, downloadFiles = false)
        )
        // And the same answer is given again without asking
        assertThat(StoredCapabilitiesApprover(store, "key").approve(asked)).isEqualTo(result)
    }

    @Test
    fun `a denial is not remembered`() {
        val approver = InteractiveCapabilitiesApprover(store, "key")
        var result: MatrixWidgetCapabilities? = null
        val sdkThread = thread { result = approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        approver.answerAll(false)
        sdkThread.join()
        assertThat(result?.isEmpty()).isTrue()
        assertThat(store.grantedKinds("key", capabilities.fingerprint())).isNull()
    }
}
