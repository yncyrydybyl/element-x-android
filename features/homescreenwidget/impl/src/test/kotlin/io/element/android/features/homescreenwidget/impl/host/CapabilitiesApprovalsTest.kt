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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class CapabilitiesApprovalsTest {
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
        assertThat(approver.approve(capabilities)).isFalse()
        store.setApproved("key", capabilities.fingerprint())
        assertThat(approver.approve(capabilities)).isTrue()
        assertThat(approver.approve(capabilities.copy(send = listOf("m.room.message#m.text")))).isFalse()
    }

    @Test
    fun `asking for no capability needs no approval`() {
        val empty = capabilities.copy(read = emptyList())
        assertThat(StoredCapabilitiesApprover(store, "key").approve(empty)).isTrue()
        assertThat(InteractiveCapabilitiesApprover(store, "key").approve(empty)).isTrue()
    }

    @Test
    fun `the user's approval is remembered`() {
        val approver = InteractiveCapabilitiesApprover(store, "key")
        var result: Boolean? = null
        val sdkThread = thread { result = approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        assertThat(approver.pendingRequest.value?.capabilities).isEqualTo(capabilities)
        approver.answer(true)
        sdkThread.join()
        assertThat(result).isTrue()
        assertThat(approver.pendingRequest.value).isNull()
        // Asked again with the same capabilities, the user is not bothered
        assertThat(approver.approve(capabilities)).isTrue()
    }

    @Test
    fun `a denial is not remembered`() {
        val approver = InteractiveCapabilitiesApprover(store, "key")
        var result: Boolean? = null
        val sdkThread = thread { result = approver.approve(capabilities) }
        while (approver.pendingRequest.value == null) Thread.sleep(10)
        approver.answer(false)
        sdkThread.join()
        assertThat(result).isFalse()
        assertThat(store.isApproved("key", capabilities.fingerprint())).isFalse()
    }
}
