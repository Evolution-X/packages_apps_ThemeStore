/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.charging

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.UserHandle
import android.provider.Settings
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayPreview
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel
import com.crdroid.themestore.overlay.PreviewSource

private val STYLE = OverlayStyle(
    id = "charging",
    catalog = "charginganimations",
    parts = listOf(
        OverlayPart("android.theme.customization.charging_animation", "com.android.systemui"),
    ),
    preview = ChargingPreview,
    themeEngine = false,
    currentLabel = R.string.themestore_charging_current,
    footer = R.string.themestore_charging_footer,
    onApplied = ::resetPlugAnimation,
)

// SystemUI plays a drawn plug-in animation picked in Evolver before it looks at the overlays.
private fun resetPlugAnimation(context: Context) {
    Settings.System.putIntForUser(context.contentResolver, "charging_plug_animation", 0,
        UserHandle.USER_CURRENT)
}

class ChargingAnimationsActivity : OverlayStyleActivity() {
    override val viewModelClass = ChargingAnimationsViewModel::class.java
}

class ChargingAnimationsViewModel(application: Application) :
    OverlayStyleViewModel(application, STYLE)

// Stills of the SystemUI custom charging animation: a few ripple frames or the charging circle.
private object ChargingPreview : OverlayPreview {

    private const val MODE_CIRCLE = 1
    private const val FRAME_STILLS = 3
    private const val CORNER = 0.2f
    private const val CIRCLE_SCALE = 800f / 1080f

    override val tinted = false

    override fun render(source: PreviewSource, size: Int): List<Bitmap>? {
        if (source.bool("config_useCustomChargingAnim") != true) return null
        return if (source.integer("config_chargingAnimMode") == MODE_CIRCLE) {
            listOf("", "_low").map { suffix ->
                val bg = source.bitmap("charging_circle_bg$suffix", size) ?: return null
                val ring = source.bitmap("charging_circle_progress$suffix", size) ?: return null
                tile(size) { canvas, bounds ->
                    draw(canvas, bg, bounds)
                    val inset = bounds.width() * (1f - CIRCLE_SCALE) / 2f
                    draw(canvas, ring, RectF(bounds).apply { inset(inset, inset) })
                }
            }
        } else {
            val frames = source.drawableArray("config_chargingAnimFrames")
                ?.takeIf { it.isNotEmpty() } ?: return null
            (1..FRAME_STILLS).map { i ->
                val bitmap = source.bitmap(frames[frames.size * i / (FRAME_STILLS + 1)], size)
                    ?: return null
                tile(size, bitmap.width.toFloat() / bitmap.height) { canvas, bounds ->
                    draw(canvas, bitmap, bounds)
                }
            }
        }
    }

    // A black screen of the given aspect ratio, centered in the square.
    private inline fun tile(
        size: Int,
        aspect: Float = 1f,
        content: (Canvas, RectF) -> Unit,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val width = if (aspect < 1f) size * aspect else size.toFloat()
        val height = if (aspect < 1f) size.toFloat() else size / aspect
        val bounds = RectF(0f, 0f, width, height).apply {
            offset((size - width) / 2f, (size - height) / 2f)
        }
        val radius = minOf(width, height) * CORNER
        canvas.drawRoundRect(bounds, radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        canvas.save()
        canvas.clipRect(bounds)
        content(canvas, bounds)
        canvas.restore()
        return bitmap
    }

    private fun draw(canvas: Canvas, bitmap: Bitmap, bounds: RectF) {
        canvas.drawBitmap(bitmap, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
        bitmap.recycle()
    }
}
