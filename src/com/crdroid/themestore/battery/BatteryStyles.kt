/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.battery

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.PathParser
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayPreview
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel
import com.crdroid.themestore.overlay.PreviewSource
import kotlin.math.max

private val STYLE = OverlayStyle(
    id = "battery",
    catalog = "batterystyles",
    parts = listOf(
        OverlayPart("android.theme.customization.battery_style", "com.android.systemui"),
    ),
    preview = BatteryPreview,
    themeEngine = false,
    currentLabel = R.string.themestore_battery_current,
    footer = R.string.themestore_battery_footer,
)

class BatteryStylesActivity : OverlayStyleActivity() {
    override val viewModelClass = BatteryStylesViewModel::class.java
}

class BatteryStylesViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)

// A simplified SystemUI ThemedBatteryDrawable, drawn at a few levels and while charging.
private object BatteryPreview : OverlayPreview {

    private val LEVELS = listOf(20, 50, 80)
    private const val CHARGING_LEVEL = 60
    private const val FULL_LEVEL = 95
    private const val BACKGROUND_ALPHA = 85
    private const val PROTECTION_WIDTH = 3f
    private const val PROTECTION_MIN_WIDTH = 6f

    override fun render(source: PreviewSource, size: Int): List<Bitmap>? {
        val width = source.integer("config_batterymeterWidth")?.toFloat() ?: return null
        val height = source.integer("config_batterymeterHeight")?.toFloat() ?: return null
        if (width <= 0f || height <= 0f) return null
        val scale = size / max(width, height)
        val frame = RectF(0f, 0f, width * scale, height * scale)
        frame.offset((size - frame.width()) / 2f, (size - frame.height()) / 2f)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(frame.left, frame.top)
        }
        fun path(name: String): Path? = source.string(name)?.takeIf { it.isNotBlank() }
            ?.let { runCatching { PathParser.createPathFromPathData(it) }.getOrNull() }
            ?.apply { transform(matrix) }

        val perimeter = path("config_batterymeterPerimeterPath") ?: return null
        val fillMask = path("config_batterymeterFillMask") ?: return null
        val spec = Spec(
            perimeter = perimeter,
            fillRect = RectF().also { fillMask.computeBounds(it, true) },
            bolt = path("config_batterymeterBoltPath"),
            frame = frame,
            dualTone = source.bool("config_batterymeterDualTone") ?: false,
            horizontal = source.bool("config_batterymeterHorizontalFill") ?: false,
            reverse = source.bool("config_batterymeterReverseFill") ?: false,
            boltKnockout = source.bool("config_batterymeterBoltKnockout") ?: false,
            protection = max(scale * PROTECTION_WIDTH, PROTECTION_MIN_WIDTH),
        )
        return LEVELS.map { draw(spec, size, it, charging = false) } +
            draw(spec, size, CHARGING_LEVEL, charging = true)
    }

    private class Spec(
        val perimeter: Path,
        val fillRect: RectF,
        val bolt: Path?,
        val frame: RectF,
        val dualTone: Boolean,
        val horizontal: Boolean,
        val reverse: Boolean,
        val boltKnockout: Boolean,
        val protection: Float,
    )

    private fun draw(spec: Spec, size: Int, level: Int, charging: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fraction = if (level >= FULL_LEVEL) 1f else level / 100f
        val levelRect = RectF(spec.fillRect).apply {
            when {
                !spec.horizontal -> top = bottom - height() * fraction
                spec.reverse -> left = right - width() * fraction
                else -> right = left + width() * fraction
            }
        }
        val unified = Path(spec.perimeter)
        if (!spec.dualTone) {
            unified.op(Path().apply { addRect(levelRect, Path.Direction.CCW) }, Path.Op.UNION)
        }
        val bolt = spec.bolt.takeIf { charging }
        if (bolt != null) unified.op(bolt, Path.Op.DIFFERENCE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        if (spec.dualTone) {
            canvas.drawPath(unified, Paint(paint).apply { alpha = BACKGROUND_ALPHA })
            canvas.save()
            val f = spec.frame
            when {
                !spec.horizontal -> canvas.clipRect(f.left, f.bottom - f.height() * fraction,
                    f.right, f.bottom)
                spec.reverse -> canvas.clipRect(f.right - f.width() * fraction, f.top,
                    f.right, f.bottom)
                else -> canvas.clipRect(f.left, f.top, f.left + f.width() * fraction, f.bottom)
            }
            canvas.drawPath(unified, paint)
            canvas.restore()
        } else {
            canvas.drawPath(unified, paint)
        }
        if (bolt != null && !spec.boltKnockout) {
            canvas.drawPath(bolt, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = spec.protection
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            })
            canvas.drawPath(bolt, paint)
        }
        return bitmap
    }
}
