/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.udfps

import android.graphics.Bitmap
import android.view.animation.PathInterpolator
import com.crdroid.themestore.overlay.PreviewAnimation
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// SystemUI's dwell ripple from DwellRippleShader, shown when no UDFPS animation is applied.
internal object DwellRipple : PreviewAnimation {

    private const val FRAME_MS = 16
    private const val PULSE_MS = 100
    private const val EXPAND_MS = 1900
    private const val FADE_MS = 83
    private const val PULSE_PROGRESS = 0.8f
    private const val DISTORTION = 0.4f

    // In sensor pixels: the ripple grows to 1.5 times the sensor radius.
    private const val SENSOR_RADIUS = 100f
    private const val MAX_RADIUS = SENSOR_RADIUS * 1.5f
    private const val HALF_WIDTH = 260f

    private val expand = PathInterpolator(0f, 0f, 0.2f, 1f)
    private val pulseFrames = PULSE_MS / FRAME_MS
    private val expandFrames = EXPAND_MS / FRAME_MS
    private val fadeFrames = FADE_MS / FRAME_MS

    override val frameCount = pulseFrames + expandFrames + fadeFrames

    override fun duration(index: Int) = FRAME_MS

    override fun brightestFrame() = pulseFrames + expandFrames - 1

    override fun frame(index: Int, size: Int): Bitmap {
        val (progress, time, alpha) = when {
            index < pulseFrames -> {
                val t = (index + 1) * FRAME_MS
                Triple(PULSE_PROGRESS * t / PULSE_MS, t, 1f)
            }
            index < pulseFrames + expandFrames -> {
                val t = (index - pulseFrames + 1) * FRAME_MS
                val p = PULSE_PROGRESS +
                    (1f - PULSE_PROGRESS) * expand.getInterpolation(t.toFloat() / EXPAND_MS)
                Triple(p, t, 1f)
            }
            else -> {
                val f = index - pulseFrames - expandFrames + 1
                Triple(1f, EXPAND_MS, 1f - f.toFloat() / (fadeFrames + 1))
            }
        }
        return draw(size, progress, time * 0.001f, alpha)
    }

    private fun draw(size: Int, progress: Float, time: Float, alpha: Float): Bitmap {
        val inv = 1f - progress
        val radius = (1f - inv * inv * inv) * MAX_RADIUS
        val blur = 1f + (0.7f - 1f) * progress
        val phase1 = time * 3f + 0.367f
        val phase2 = time * 7.2f * 1.531f
        val scale = 2f * HALF_WIDTH / size
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val py = (y + 0.5f) * scale - HALF_WIDTH
            for (x in 0 until size) {
                val px = (x + 0.5f) * scale - HALF_WIDTH
                val a1 = layer(px, py, radius, blur, 34f * DISTORTION, 0.012f, phase1, phase2)
                val a2 = layer(px, py, radius, blur, 49f * DISTORTION, 0.018f, phase1, phase2)
                val a = ((a1 + a2 * (1f - a1)) * alpha * 255f).toInt().coerceIn(0, 255)
                pixels[y * size + x] = (a shl 24) or 0xffffff
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun layer(
        x: Float,
        y: Float,
        radius: Float,
        blur: Float,
        distort: Float,
        frequency: Float,
        phase1: Float,
        phase2: Float,
    ): Float {
        val dx = x + sin(y * frequency + phase1) * distort
        val dy = y + cos(x * frequency * -1.23f + phase2) * distort
        val d = hypot(dx, dy)
        val circle = softCircle(d, radius * 1.2f, blur)
        val half = radius * 0.25f
        val ring = softCircle(d, radius + half, blur) - softCircle(d, radius - half, blur)
        return maxOf(circle, ring) * 0.25f
    }

    private fun softCircle(d: Float, radius: Float, blur: Float): Float {
        if (radius <= 0f) return 0f
        val half = blur * 0.5f
        return 1f - smoothstep(1f - half, 1f + half, d / radius)
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
