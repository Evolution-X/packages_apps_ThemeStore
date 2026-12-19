/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.clock

import android.app.WallpaperManager
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.LayoutRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.crdroid.themestore.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

data class ClockFace(@LayoutRes val layout: Int, val name: String)

// Index is the LOCK_SCREEN_CUSTOM_CLOCK_STYLE value, so order matches SystemUI.
val CLOCK_FACES = listOf(
    ClockFace(R.layout.keyguard_clock_default, "Default Clock"),
    ClockFace(R.layout.keyguard_clock_oos, "OnePlus Clock"),
    ClockFace(R.layout.keyguard_clock_oos2, "OnePlus Clock 2"),
    ClockFace(R.layout.keyguard_clock_center, "Center Clock"),
    ClockFace(R.layout.keyguard_clock_simple, "Simple Clock"),
    ClockFace(R.layout.keyguard_clock_miui, "MIUI Clock"),
    ClockFace(R.layout.keyguard_clock_ide, "IDE Clock"),
    ClockFace(R.layout.keyguard_clock_moto, "Moto Clock"),
    ClockFace(R.layout.keyguard_clock_stylish, "Stylish Clock"),
    ClockFace(R.layout.keyguard_clock_stylish2, "Stylish Clock 2"),
    ClockFace(R.layout.keyguard_clock_stylish3, "Stylish Clock 3"),
    ClockFace(R.layout.keyguard_clock_stylish4, "Stylish Clock 4"),
    ClockFace(R.layout.keyguard_clock_stylish5, "Stylish Clock 5"),
    ClockFace(R.layout.keyguard_clock_stylish6, "Stylish Clock 6"),
    ClockFace(R.layout.keyguard_clock_stylish7, "Stylish Clock 7"),
    ClockFace(R.layout.keyguard_clock_stylish8, "Stylish Clock 8"),
    ClockFace(R.layout.keyguard_clock_stylish9, "Stylish Clock 9"),
    ClockFace(R.layout.keyguard_clock_stylish10, "Stylish Clock 10"),
    ClockFace(R.layout.keyguard_clock_word, "Text Clock"),
    ClockFace(R.layout.keyguard_clock_life, "LifeStyle Clock"),
    ClockFace(R.layout.keyguard_clock_a9, "Android 9 Vibe"),
    ClockFace(R.layout.keyguard_clock_nos1, "NothingOS 1 Clock"),
    ClockFace(R.layout.keyguard_clock_nos2, "NothingOS 2 Clock"),
    ClockFace(R.layout.keyguard_clock_num, "Stacked Clock"),
    ClockFace(R.layout.keyguard_clock_accent, "X Factor"),
    ClockFace(R.layout.keyguard_clock_analog, "Simple Analog"),
    ClockFace(R.layout.keyguard_clock_block, "Block"),
    ClockFace(R.layout.keyguard_clock_bubble, "Bubble"),
    ClockFace(R.layout.keyguard_clock_label, "Label Clock"),
    ClockFace(R.layout.keyguard_clock_ios, "iOS Clock"),
    ClockFace(R.layout.keyguard_clock_taden, "Taden Clock"),
    ClockFace(R.layout.keyguard_clock_mont, "Mont Clock"),
    ClockFace(R.layout.keyguard_clock_encode, "Encode Clock"),
    ClockFace(R.layout.keyguard_clock_nos3, "NOS Clock 3"),
    ClockFace(R.layout.keyguard_anci_clock_outline, "Anci Outline"),
    ClockFace(R.layout.keyguard_anci_clock_ovalium, "Anci Ovalium"),
    ClockFace(R.layout.keyguard_anci_clock_rectangle, "Anci Rectangle"),
    ClockFace(R.layout.keyguard_anci_clock_wallet, "Anci Wallet"),
    ClockFace(R.layout.keyguard_anci_clockdate_clavicula, "Anci Clavicula"),
    ClockFace(R.layout.keyguard_anci_clockdate_kln, "Anci KLN"),
    ClockFace(R.layout.keyguard_anci_clockdate_miring, "Anci Miring"),
    ClockFace(R.layout.keyguard_anci_clockdate_scapula, "Anci Scapula"),
    ClockFace(R.layout.keyguard_anci_clockdate_sternum, "Anci Sternum"),
    ClockFace(R.layout.keyguard_sparkCircle, "Spark Circle"),
    ClockFace(R.layout.keyguard_sparkList, "Spark List"),
    ClockFace(R.layout.keyguard_clock_miui2, "HyperOS Clock"),
    ClockFace(R.layout.keyguard_clock_ios2, "iOS 2"),
    ClockFace(R.layout.keyguard_clock_ios3, "iOS 3"),
    ClockFace(R.layout.keyguard_clock_ios4, "iOS 4"),
    ClockFace(R.layout.keyguard_clock_ios5, "iOS 5"),
    ClockFace(R.layout.keyguard_clock_ios6, "iOS 6"),
    ClockFace(R.layout.keyguard_clock_ios7, "iOS 7"),
    ClockFace(R.layout.keyguard_clock_ios8, "iOS 8"),
    ClockFace(R.layout.keyguard_clock_ios9, "iOS 9"),
    ClockFace(R.layout.keyguard_clock_ios10, "iOS 10"),
    ClockFace(R.layout.keyguard_clock_ios11, "iOS 11"),
    ClockFace(R.layout.keyguard_clock_ios12, "iOS 12"),
    ClockFace(R.layout.keyguard_clock_ios13, "iOS 13"),
    ClockFace(R.layout.keyguard_clock_ios14, "iOS 14"),
    ClockFace(R.layout.keyguard_clock_big1, "Big 1"),
    ClockFace(R.layout.keyguard_clock_big2, "Big 2"),
    ClockFace(R.layout.keyguard_clock_big3, "Big 3"),
    ClockFace(R.layout.keyguard_clock_big4, "Big 4"),
    ClockFace(R.layout.keyguard_clock_sweet, "Sweet"),
    ClockFace(R.layout.keyguard_clock_pixel, "Pixel"),
    ClockFace(R.layout.keyguard_clock_samurai, "Samurai"),
    ClockFace(R.layout.keyguard_clock_gateway, "Gateway"),
    ClockFace(R.layout.keyguard_clock_tall, "Tall clock"),
)

@Composable
fun rememberLockWallpaper(): ImageBitmap? {
    val context = LocalContext.current
    val wallpaper by produceState<ImageBitmap?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val wm = WallpaperManager.getInstance(context)
                (wm.getDrawable(WallpaperManager.FLAG_LOCK) ?: wm.drawable)
                    ?.toBitmap(360, 720)
                    ?.asImageBitmap()
            }.getOrNull()
        }
    }
    return wallpaper
}

@Composable
fun ClockFacePreview(
    face: ClockFace,
    wallpaper: ImageBitmap?,
    modifier: Modifier = Modifier,
    wallpaperAlpha: Float = 1f,
) {
    Box(modifier) {
        if (wallpaper != null) {
            Image(
                bitmap = wallpaper,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = wallpaperAlpha,
            )
        }
        AndroidView(
            factory = { ctx -> ClockPreviewFrame(ctx) },
            update = { it.show(face.layout) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// Lays a face out at the width it is designed for and scales it down to fit.
private class ClockPreviewFrame(context: Context) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val faceWidthPx = (FACE_WIDTH_DP * density).roundToInt()
    private val faceTopPx = FACE_TOP_DP * density
    private var shownLayout = 0

    init {
        clipChildren = true
        isClickable = false
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun show(@LayoutRes layout: Int) {
        if (layout == shownLayout) return
        shownLayout = layout
        removeAllViews()
        LayoutInflater.from(context).inflate(layout, this, true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val childWidth = MeasureSpec.makeMeasureSpec(faceWidthPx, MeasureSpec.EXACTLY)
        val childHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (i in 0 until childCount) getChildAt(i).measure(childWidth, childHeight)
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val scale = if (width > 0) min(1f, width.toFloat() / faceWidthPx) else 1f
        val childLeft = (width - faceWidthPx) / 2
        val childTop = (faceTopPx * scale).roundToInt()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.layout(childLeft, childTop, childLeft + child.measuredWidth,
                childTop + child.measuredHeight)
            child.pivotX = child.measuredWidth / 2f
            child.pivotY = 0f
            child.scaleX = scale
            child.scaleY = scale
        }
    }

    private companion object {
        const val FACE_WIDTH_DP = 170
        const val FACE_TOP_DP = 30f
    }
}
