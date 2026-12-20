/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.udfps

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayPreview
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel
import com.crdroid.themestore.overlay.PreviewAnimation
import com.crdroid.themestore.overlay.PreviewSource

private const val SYSTEMUI = "com.android.systemui"

private val ICONS = OverlayStyle(
    id = "udfpsicon",
    catalog = "udfpsicons",
    parts = listOf(OverlayPart("android.theme.customization.udfps_icon", SYSTEMUI)),
    preview = UdfpsIconPreview,
    themeEngine = false,
    currentLabel = R.string.themestore_udfps_icon_current,
    footer = R.string.themestore_udfps_icon_footer,
)

private val ANIMATIONS = OverlayStyle(
    id = "udfpsanimation",
    catalog = "udfpsanimations",
    parts = listOf(OverlayPart("android.theme.customization.udfps_animation", SYSTEMUI)),
    preview = UdfpsAnimationPreview,
    themeEngine = false,
    currentLabel = R.string.themestore_udfps_animation_current,
    footer = R.string.themestore_udfps_animation_footer,
    fetchPreviews = false,
)

class UdfpsIconsActivity : OverlayStyleActivity() {
    override val viewModelClass = UdfpsIconsViewModel::class.java
}

class UdfpsIconsViewModel(application: Application) : OverlayStyleViewModel(application, ICONS)

class UdfpsAnimationsActivity : OverlayStyleActivity() {
    override val viewModelClass = UdfpsAnimationsViewModel::class.java
}

class UdfpsAnimationsViewModel(application: Application) :
    OverlayStyleViewModel(application, ANIMATIONS)

// The overlay's icon, or the stock fingerprint when SystemUI only has its placeholder.
private object UdfpsIconPreview : OverlayPreview {

    private const val STOCK_INSET = 0.25f

    override val tinted = false
    override val scale = 2f

    override fun render(source: PreviewSource, size: Int): List<Bitmap>? {
        source.drawable("udfps_icon")?.takeUnless { it is GradientDrawable }?.let { icon ->
            return listOf(sensor(size) { canvas, bounds -> fit(canvas, icon, bounds) })
        }
        val stock = source.drawable("ic_fingerprint")?.mutate() ?: return null
        stock.setTint(Color.WHITE)
        return listOf(sensor(size) { canvas, bounds ->
            bounds.inset((size * STOCK_INSET).toInt(), (size * STOCK_INSET).toInt())
            fit(canvas, stock, bounds)
        })
    }
}

// The brightest frame of the recognizing animation, or SystemUI's own dwell ripple.
private object UdfpsAnimationPreview : OverlayPreview {

    override val tinted = false
    override val scale = 2f
    override val animates = true
    override val animatesTarget = true

    override fun render(source: PreviewSource, size: Int): List<Bitmap>? {
        val animation = animation(source) ?: return null
        val frame = animation.frame(animation.brightestFrame(), size) ?: return null
        return still(frame, size)
    }

    override fun still(image: Bitmap, size: Int): List<Bitmap> =
        listOf(sensor(size) { canvas, bounds ->
            canvas.drawBitmap(image, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
            image.recycle()
        })

    override fun animation(source: PreviewSource): PreviewAnimation? =
        if (source.isTarget) DwellRipple else source.animation("udfps_animation")
}

// The sensor area as the lock screen shows it: a dark disc.
private inline fun sensor(size: Int, content: (Canvas, Rect) -> Unit): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val radius = size / 2f
    canvas.clipPath(Path().apply { addCircle(radius, radius, radius, Path.Direction.CW) })
    canvas.drawColor(Color.BLACK)
    content(canvas, Rect(0, 0, size, size))
    return bitmap
}

private fun fit(canvas: Canvas, drawable: Drawable, bounds: Rect) {
    val width = drawable.intrinsicWidth
    val height = drawable.intrinsicHeight
    if (width > 0 && height > 0 && width != height) {
        val scale = minOf(bounds.width().toFloat() / width, bounds.height().toFloat() / height)
        val w = (width * scale).toInt()
        val h = (height * scale).toInt()
        bounds.set(bounds.centerX() - w / 2, bounds.centerY() - h / 2,
            bounds.centerX() + w / 2, bounds.centerY() + h / 2)
    }
    drawable.bounds = bounds
    drawable.draw(canvas)
}
