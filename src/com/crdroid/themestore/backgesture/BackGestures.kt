/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.backgesture

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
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
    id = "backgesture",
    catalog = "backgestures",
    parts = listOf(
        OverlayPart("android.theme.customization.back_gesture", "com.android.systemui"),
    ),
    preview = BackArrowPreview,
    themeEngine = false,
    currentLabel = R.string.themestore_backgesture_current,
    footer = R.string.themestore_backgesture_footer,
)

class BackGesturesActivity : OverlayStyleActivity() {
    override val viewModelClass = BackGesturesViewModel::class.java
}

class BackGesturesViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)

// The SystemUI back panel arrow at its three stages of a swipe.
private object BackArrowPreview : OverlayPreview {

    private const val MODE_FILL = 1
    private const val MODE_CUSTOM_PATH = 2
    private const val BACKGROUND_ALPHA = 64
    private const val DEFAULT_PATH = "M 1,-1 L 0,0 L 1,1"

    private class Stage(
        val width: Float,
        val height: Float,
        val backgroundAlpha: Float,
        val arrowLength: Float,
        val arrowHeight: Float,
    )

    override fun render(source: PreviewSource, size: Int): List<Bitmap>? {
        fun stage(background: String, arrow: String): Stage? {
            val bg = "navigation_edge_${background}_background"
            val arrowPrefix = "navigation_edge_${arrow}_arrow"
            return Stage(
                width = source.dimension("${bg}_width") ?: return null,
                height = source.dimension("${bg}_height") ?: return null,
                backgroundAlpha = source.float("${bg}_alpha") ?: 1f,
                arrowLength = source.dimension("${arrowPrefix}_length") ?: return null,
                arrowHeight = source.dimension("${arrowPrefix}_height") ?: return null,
            )
        }
        val stages = listOf(
            stage("pre_threshold", "pre_threshold") ?: return null,
            stage("active", "active") ?: return null,
            stage("stretch", "stretched") ?: return null,
        )
        val thickness = source.dimension("navigation_edge_arrow_thickness") ?: return null
        val mode = source.integer("config_backGestureArrowMode") ?: 0
        val pathData = source.string("config_backGestureArrowPathData") ?: DEFAULT_PATH
        val scale = size / stages.maxOf { max(it.width, it.height) }
        return stages.map { draw(it, size, scale, thickness * scale, mode, pathData) }
    }

    private fun draw(
        stage: Stage,
        size: Int,
        scale: Float,
        thickness: Float,
        mode: Int,
        pathData: String,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = size / 2f
        val cy = size / 2f
        val w = stage.width * scale
        val h = stage.height * scale
        val radius = minOf(w, h) / 2f
        canvas.drawRoundRect(RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f),
            radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                alpha = (BACKGROUND_ALPHA * stage.backgroundAlpha.coerceIn(0f, 1f)).toInt()
            })

        val dx = stage.arrowLength * scale
        val dy = stage.arrowHeight * scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = thickness
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            style = if (mode == MODE_FILL) Paint.Style.FILL else Paint.Style.STROKE
        }
        val path = when (mode) {
            MODE_FILL -> Path().apply {
                val x = if (dx < thickness) 0f else dx
                addCircle(0f, 0f, thickness, Path.Direction.CW)
                for (i in 1..3) {
                    addCircle(x * i / 3f, dy * i / 3f, thickness, Path.Direction.CW)
                    addCircle(x * i / 3f, -dy * i / 3f, thickness, Path.Direction.CW)
                }
            }
            MODE_CUSTOM_PATH -> runCatching { PathParser.createPathFromPathData(pathData) }
                .getOrNull()?.apply { transform(Matrix().apply { setScale(dx, dy) }) }
                ?: chevron(dx, dy)
            else -> chevron(dx, dy)
        }
        canvas.translate(cx - dx / 2f, cy)
        canvas.drawPath(path, paint)
        return bitmap
    }

    private fun chevron(dx: Float, dy: Float) = Path().apply {
        moveTo(dx, -dy)
        lineTo(0f, 0f)
        lineTo(dx, dy)
    }
}
