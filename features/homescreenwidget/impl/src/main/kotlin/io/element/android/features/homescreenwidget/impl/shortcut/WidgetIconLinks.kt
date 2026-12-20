/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.shortcut

import io.element.android.libraries.core.data.tryOrNull
import java.net.URI

/**
 * Finds the icons a web page declares, best first.
 */
object WidgetIconLinks {
    private val linkTag = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val attribute = Regex("([a-zA-Z-]+)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
    private const val APPLE_TOUCH_ICON_SIZE = 180
    private const val UNKNOWN_ICON_SIZE = 32

    /**
     * The URL of the page without its query and fragment, which can hold the user's details.
     */
    fun pageUrl(widgetUrl: String): String? = tryOrNull {
        val uri = URI(widgetUrl.substringBefore('#').substringBefore('?').replace("$", "%24"))
        uri.takeIf { it.scheme == "https" || it.scheme == "http" }?.toString()
    }

    fun findIconUrls(html: String, pageUrl: String): List<String> {
        val base = tryOrNull { URI(pageUrl) } ?: return emptyList()
        val declared = linkTag.findAll(html)
            .mapNotNull { match ->
                val attributes = attribute.findAll(match.value).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim('"', '\'') }
                val rel = attributes["rel"]?.lowercase()?.split(' ').orEmpty()
                val href = attributes["href"]?.takeIf { it.isNotBlank() && !it.endsWith(".svg", ignoreCase = true) } ?: return@mapNotNull null
                val score = when {
                    "apple-touch-icon" in rel || "apple-touch-icon-precomposed" in rel -> sizeOf(attributes["sizes"]) ?: APPLE_TOUCH_ICON_SIZE
                    "icon" in rel -> sizeOf(attributes["sizes"]) ?: UNKNOWN_ICON_SIZE
                    else -> return@mapNotNull null
                }
                tryOrNull { base.resolve(href.trim()).toString() }?.let { it to score }
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .toList()
        val favicon = tryOrNull { base.resolve("/favicon.ico").toString() }
        return (declared + listOfNotNull(favicon)).filter { it.startsWith("https://") || it.startsWith("http://") }.distinct()
    }

    private fun sizeOf(sizes: String?): Int? {
        return sizes?.split(' ')?.mapNotNull { size -> size.lowercase().split('x').firstOrNull()?.toIntOrNull() }?.maxOrNull()
    }
}
