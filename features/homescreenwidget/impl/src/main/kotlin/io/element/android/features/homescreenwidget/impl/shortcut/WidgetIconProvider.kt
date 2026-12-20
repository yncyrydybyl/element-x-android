/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.homescreenwidget.impl.shortcut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.core.data.tryOrNull
import io.element.android.libraries.di.annotations.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The icon of a Matrix widget, as shown on the home screen and in the recent apps.
 *
 * @property adaptiveBitmap a full bleed bitmap for an adaptive icon.
 * @property bitmap a square bitmap of the icon alone.
 * @property color the main colour of the icon.
 */
data class WidgetIcon(
    val adaptiveBitmap: Bitmap,
    val bitmap: Bitmap,
    val color: Int,
)

/**
 * Makes an icon for a Matrix widget: the icon its web page declares, or a letter on a coloured tile.
 */
@SingleIn(AppScope::class)
@Inject
class WidgetIconProvider(
    @ApplicationContext private val context: Context,
) {
    private val directory: File get() = File(context.filesDir, "widget_icons").apply { mkdirs() }

    suspend fun getIcon(widgetKey: String, widgetName: String, widgetUrl: String): WidgetIcon = withContext(Dispatchers.IO) {
        val source = loadCached(widgetKey) ?: fetchAndCache(widgetKey, widgetUrl)
        compose(source, widgetName, widgetKey)
    }

    private fun loadCached(widgetKey: String): Bitmap? {
        return file(widgetKey, "png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }

    private fun fetchAndCache(widgetKey: String, widgetUrl: String): Bitmap? {
        if (wasRecentlyMissing(widgetKey)) return null
        val bitmap = fetch(widgetUrl)
        if (bitmap != null) save(widgetKey, bitmap) else markMissing(widgetKey)
        return bitmap
    }

    private fun fetch(widgetUrl: String): Bitmap? {
        val pageUrl = WidgetIconLinks.pageUrl(widgetUrl) ?: return null
        val html = tryOrNull { download(pageUrl, MAX_PAGE_BYTES)?.decodeToString() }.orEmpty()
        return WidgetIconLinks.findIconUrls(html, pageUrl)
            .asSequence()
            .mapNotNull { url -> tryOrNull { download(url, MAX_ICON_BYTES) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
            .firstOrNull { it.width >= MIN_ICON_PX && it.height >= MIN_ICON_PX }
            ?.let { if (it.width > ICON_PX) it.scale(ICON_PX, it.height * ICON_PX / it.width) else it }
            .also { if (it == null) Timber.d("No usable icon found for a widget") }
    }

    private fun download(url: String, maxBytes: Int): ByteArray? {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val bytes = input.readNBytesCompat(maxBytes + 1)
                bytes.takeIf { it.size <= maxBytes }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (output.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun save(widgetKey: String, bitmap: Bitmap) {
        file(widgetKey, "png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun wasRecentlyMissing(widgetKey: String): Boolean {
        val missing = file(widgetKey, "none")
        return missing.exists() && System.currentTimeMillis() - missing.lastModified() < RETRY_DELAY_MS
    }

    private fun markMissing(widgetKey: String) {
        tryOrNull { file(widgetKey, "none").writeText("") }
    }

    private fun file(widgetKey: String, extension: String) = File(directory, "${hash(widgetKey)}.$extension")

    private fun compose(source: Bitmap?, widgetName: String, widgetKey: String): WidgetIcon {
        val tileColor = TILE_COLORS[(hash(widgetKey).hashCode() and Int.MAX_VALUE) % TILE_COLORS.size]
        val color = source?.let(::averageColor) ?: tileColor
        val adaptive = createBitmap(ADAPTIVE_PX, ADAPTIVE_PX)
        val plain = createBitmap(ICON_PX, ICON_PX)
        if (source != null) {
            Canvas(adaptive).apply {
                drawColor(Color.WHITE)
                // Keep the picture inside the safe zone that every launcher mask shows
                drawCentered(source, SAFE_PICTURE_PX)
            }
            Canvas(plain).drawCentered(source, ICON_PX)
        } else {
            val letter = widgetName.trim().firstOrNull()?.uppercase() ?: "?"
            Canvas(adaptive).drawLetterTile(letter, tileColor, ADAPTIVE_PX)
            Canvas(plain).drawLetterTile(letter, tileColor, ICON_PX)
        }
        return WidgetIcon(adaptiveBitmap = adaptive, bitmap = plain, color = color)
    }

    private fun Canvas.drawCentered(source: Bitmap, size: Int) {
        val scale = size.toFloat() / maxOf(source.width, source.height)
        val width = (source.width * scale).toInt()
        val height = (source.height * scale).toInt()
        val left = (this.width - width) / 2
        val top = (this.height - height) / 2
        drawBitmap(source, null, Rect(left, top, left + width, top + height), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun Canvas.drawLetterTile(letter: String, color: Int, size: Int) {
        drawColor(color)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = size * LETTER_RATIO
            isFakeBoldText = true
        }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2
        drawText(letter, size / 2f, y, paint)
    }

    private fun averageColor(bitmap: Bitmap): Int {
        val small = bitmap.scale(COLOR_SAMPLE_PX, COLOR_SAMPLE_PX)
        var red = 0L
        var green = 0L
        var blue = 0L
        var count = 0
        for (x in 0 until small.width) {
            for (y in 0 until small.height) {
                val pixel = small.getPixel(x, y)
                if (Color.alpha(pixel) > OPAQUE_ALPHA) {
                    red += Color.red(pixel)
                    green += Color.green(pixel)
                    blue += Color.blue(pixel)
                    count++
                }
            }
        }
        if (count == 0) return Color.DKGRAY
        return Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
    }

    private fun hash(value: String): String {
        return MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(HASH_LENGTH)
    }

    private companion object {
        const val ADAPTIVE_PX = 432
        const val SAFE_PICTURE_PX = 216
        const val ICON_PX = 192
        const val MIN_ICON_PX = 32
        const val COLOR_SAMPLE_PX = 16
        const val OPAQUE_ALPHA = 128
        const val LETTER_RATIO = 0.4f
        const val HASH_LENGTH = 24
        const val TIMEOUT_MS = 10_000
        const val BUFFER_SIZE = 8 * 1024
        const val MAX_PAGE_BYTES = 512 * 1024
        const val MAX_ICON_BYTES = 1024 * 1024
        const val RETRY_DELAY_MS = 24 * 60 * 60 * 1000L
        val TILE_COLORS = listOf(
            0xFF5B2DD8.toInt(),
            0xFF0DB5A6.toInt(),
            0xFFE0533B.toInt(),
            0xFF2D7FD8.toInt(),
            0xFFD8892D.toInt(),
            0xFF2DA84E.toInt(),
            0xFFB52D8E.toInt(),
        )
    }
}
