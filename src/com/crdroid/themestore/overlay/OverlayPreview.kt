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
import kotlin.math.max

// Resources of one overlay, falling back to its target's own values.
class PreviewSource internal constructor(
    private val res: Resources,
    private val pkg: String,
    private val base: Resources,
    private val basePkg: String,
) {
    fun drawable(name: String): Drawable? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        val theme = res.newTheme().apply { applyStyle(android.R.style.Theme_DeviceDefault, true) }
        return res.getDrawable(id, theme)
    }

    fun bitmap(name: String, size: Int): Bitmap? {
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(res, id, opts)
        var sample = 1
        while (max(opts.outWidth, opts.outHeight) / (sample * 2) >= size) sample *= 2
        return BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply {
            inSampleSize = sample
        })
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

interface OverlayPreview {
    // Single-color previews are tinted to the content color.
    val tinted: Boolean get() = true

    fun render(source: PreviewSource, size: Int): List<Bitmap>?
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
