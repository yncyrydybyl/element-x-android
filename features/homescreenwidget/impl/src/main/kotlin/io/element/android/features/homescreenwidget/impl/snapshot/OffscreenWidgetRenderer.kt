/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.snapshot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.webkit.WebView
import androidx.core.graphics.createBitmap
import io.element.android.features.homescreenwidget.impl.host.LoadedMatrixWidget
import io.element.android.features.homescreenwidget.impl.host.WidgetWebViewBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Loads a Matrix widget in a WebView that is never shown, lets it settle, and draws it into a bitmap.
 */
class OffscreenWidgetRenderer(
    private val context: Context,
) {
    suspend fun render(widget: LoadedMatrixWidget, widthPx: Int, heightPx: Int): Bitmap? = withContext(Dispatchers.Main) {
        val webView = WebView(context)
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        webView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        webView.layout(0, 0, widthPx, heightPx)
        val pageLoaded = CompletableDeferred<Boolean>()
        try {
            coroutineScope {
                val bridge = WidgetWebViewBridge(
                    webView = webView,
                    driver = widget.driver,
                    hostActions = widget.hostActions,
                    onPageLoaded = { pageLoaded.complete(true) },
                    onError = { pageLoaded.complete(false) },
                )
                bridge.start(this, widget.url)
                try {
                    val loaded = withTimeoutOrNull(LOAD_TIMEOUT_MS) { pageLoaded.await() } ?: false
                    if (!loaded) {
                        Timber.w("Widget page did not load in time")
                        return@coroutineScope null
                    }
                    // Give the widget time to fetch its data through the widget API and draw it
                    delay(SETTLE_DELAY_MS)
                    createBitmap(widthPx, heightPx)
                        .apply { webView.draw(Canvas(this)) }
                        // Some WebView versions draw nothing when not on screen: keep the previous picture rather than a blank one
                        .takeUnless { it.isBlank() }
                        .also { if (it == null) Timber.w("Off screen render of the widget is blank") }
                } finally {
                    bridge.stop()
                }
            }
        } finally {
            webView.destroy()
        }
    }

    private fun Bitmap.isBlank(): Boolean {
        val first = getPixel(0, 0)
        val stepX = (width / SAMPLES).coerceAtLeast(1)
        val stepY = (height / SAMPLES).coerceAtLeast(1)
        for (x in 0 until width step stepX) {
            for (y in 0 until height step stepY) {
                if (getPixel(x, y) != first) return false
            }
        }
        return true
    }

    private companion object {
        const val SAMPLES = 24
        const val LOAD_TIMEOUT_MS = 30_000L
        const val SETTLE_DELAY_MS = 5_000L
    }
}
