/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.shortcut

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WidgetIconLinksTest {
    @Test
    fun `pageUrl drops the query and fragment, and rejects other schemes`() {
        assertThat(WidgetIconLinks.pageUrl("https://example.org/app/?user=\$matrix_user_id#/?widgetId=1"))
            .isEqualTo("https://example.org/app/")
        assertThat(WidgetIconLinks.pageUrl("javascript:alert(1)")).isNull()
    }

    @Test
    fun `findIconUrls ranks the declared icons by size, then the favicon`() {
        val html = """
            <html><head>
            <link rel="icon" href="/small.png" sizes="16x16">
            <link href='icons/touch.png' rel='apple-touch-icon'>
            <LINK REL="shortcut icon" HREF="https://cdn.example.org/big.png" SIZES="512x512">
            <link rel="icon" href="/logo.svg">
            <link rel="stylesheet" href="/style.css">
            </head></html>
        """.trimIndent()
        assertThat(WidgetIconLinks.findIconUrls(html, "https://example.org/app/")).containsExactly(
            "https://cdn.example.org/big.png",
            "https://example.org/app/icons/touch.png",
            "https://example.org/small.png",
            "https://example.org/favicon.ico",
        ).inOrder()
    }

    @Test
    fun `findIconUrls falls back to the favicon`() {
        assertThat(WidgetIconLinks.findIconUrls("", "https://example.org/app/")).containsExactly("https://example.org/favicon.ico")
    }

    @Test
    fun `shortcut ids are stable and distinct per widget`() {
        val id = WidgetShortcutManager.shortcutId("@a:b|!r:b|w1")
        assertThat(id).isEqualTo(WidgetShortcutManager.shortcutId("@a:b|!r:b|w1"))
        assertThat(id).isNotEqualTo(WidgetShortcutManager.shortcutId("@a:b|!r:b|w2"))
        assertThat(id).startsWith("matrixwidget-")
    }
}
