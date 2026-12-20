/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.overlay

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import java.io.File
import kotlin.math.max
import org.xmlpull.v1.XmlPullParser

// Resources of one overlay, falling back to its target's own values.
class PreviewSource internal constructor(
    private val res: Resources,
    private val pkg: String,
    private val base: Resources,
    private val basePkg: String,
) {
    // The target as shipped rather than an overlay.
    val isTarget get() = res === base

    fun drawable(name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        val theme = res.newTheme().apply { applyStyle(android.R.style.Theme_DeviceDefault, true) }
        return res.getDrawable(id, theme)
    }

    fun bitmap(name: String, size: Int): Bitmap? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return decodeSampled(res, id, size)
    }

    // Frames of an animation-list drawable.
    fun animation(name: String): PreviewAnimation? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        val frames = ArrayList<Int>()
        val durations = ArrayList<Int>()
        val parser = res.getXml(id)
        try {
            var type = parser.next()
            while (type != XmlPullParser.START_TAG && type != XmlPullParser.END_DOCUMENT) {
                type = parser.next()
            }
            if (type != XmlPullParser.START_TAG || parser.name != "animation-list") return null
            val depth = parser.depth
            while (true) {
                type = parser.next()
                if (type == XmlPullParser.END_DOCUMENT ||
                    (type == XmlPullParser.END_TAG && parser.depth <= depth)) break
                if (type != XmlPullParser.START_TAG || parser.name != "item") continue
                val frame = parser.getAttributeResourceValue(ANDROID_NS, "drawable", 0)
                if (frame == 0) continue
                frames += frame
                durations += parser.getAttributeIntValue(ANDROID_NS, "duration", 0)
            }
        } finally {
            parser.close()
        }
        return if (frames.isEmpty()) null else ResourceAnimation(res, frames, durations)
    }

    // Names of the drawables an array resource refers to.
    fun drawableArray(name: String): List<String>? {
        val id = res.getIdentifier(name, "array", pkg)
        if (id == 0) return null
        val array = res.obtainTypedArray(id)
        try {
            return (0 until array.length()).mapNotNull { i ->
                array.getResourceId(i, 0).takeIf { it != 0 }?.let { res.getResourceEntryName(it) }
            }
        } finally {
            array.recycle()
        }
    }

    fun string(name: String): String? = lookup(name, "string") { r, id -> r.getString(id) }

    fun integer(name: String): Int? = lookup(name, "integer") { r, id -> r.getInteger(id) }

    fun bool(name: String): Boolean? = lookup(name, "bool") { r, id -> r.getBoolean(id) }

    fun dimension(name: String): Float? = lookup(name, "dimen") { r, id -> r.getDimension(id) }

    fun float(name: String): Float? = lookup(name, "dimen") { r, id -> r.getFloat(id) }

    private fun <T> lookup(name: String, type: String, read: (Resources, Int) -> T): T? {
        res.getIdentifier(name, type, pkg).takeIf { it != 0 }?.let { return read(res, it) }
        base.getIdentifier(name, type, basePkg).takeIf { it != 0 }?.let { return read(base, it) }
        return null
    }
}

interface PreviewAnimation {
    val frameCount: Int

    fun duration(index: Int): Int

    fun frame(index: Int, size: Int): Bitmap?

    // The frame that shows the most, for a still.
    fun brightestFrame(): Int = frameCount / 2
}

private class ResourceAnimation(
    private val res: Resources,
    private val frames: List<Int>,
    private val durations: List<Int>,
) : PreviewAnimation {
    override val frameCount get() = frames.size

    override fun duration(index: Int) = durations[index]

    override fun frame(index: Int, size: Int): Bitmap? = decodeSampled(res, frames[index], size)

    override fun brightestFrame(): Int = frames.indices.maxByOrNull { i ->
        decodeSampled(res, frames[i], SCORE_SIZE)?.let { bitmap ->
            brightness(bitmap).also { bitmap.recycle() }
        } ?: 0L
    } ?: 0
}

// Sum of alpha times the strongest channel, as the catalog generator scores frames.
private fun brightness(bitmap: Bitmap): Long {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels.sumOf { p ->
        val a = p ushr 24
        val c = maxOf(p shr 16 and 0xff, p shr 8 and 0xff, p and 0xff)
        (a * c).toLong()
    } * SCORE_SIZE * SCORE_SIZE / pixels.size.coerceAtLeast(1)
}

interface OverlayPreview {
    // Single-color previews are tinted to the content color.
    val tinted: Boolean get() = true

    // Size of the previews relative to status bar icons.
    val scale: Float get() = 1f

    fun render(source: PreviewSource, size: Int): List<Bitmap>?

    // A preview image the catalog lists, for overlays too large to fetch just to preview.
    fun still(image: Bitmap, size: Int): List<Bitmap>? = null

    // Styles that animate can be played back from the overlay.
    val animates: Boolean get() = false

    fun animation(source: PreviewSource): PreviewAnimation? = null

    // Whether the target as shipped has an animation of its own to play.
    val animatesTarget: Boolean get() = false
}

class DrawablePreview(private val names: List<String>) : OverlayPreview {
    override fun render(source: PreviewSource, size: Int): List<Bitmap>? = names.map { name ->
        val drawable = source.drawable(name) ?: return null
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(it))
        }
    }
}

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private const val SCORE_SIZE = 32

private fun decodeSampled(res: Resources, id: Int, size: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(res, id, opts)
    return BitmapFactory.decodeResource(res, id, sampled(opts, size))
}

internal fun decodeSampled(file: File, size: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, opts)
    return BitmapFactory.decodeFile(file.path, sampled(opts, size))
}

private fun sampled(bounds: BitmapFactory.Options, size: Int): BitmapFactory.Options {
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
    return BitmapFactory.Options().apply { inSampleSize = sample }
}
