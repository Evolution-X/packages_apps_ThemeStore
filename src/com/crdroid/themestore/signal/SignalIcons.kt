/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.signal

import android.app.Application
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.DrawablePreview
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel

private val STYLE = OverlayStyle(
    id = "signal",
    catalog = "signalicons",
    parts = listOf(OverlayPart("android.theme.customization.signal_icon", "android")),
    preview = DrawablePreview((0..4).map { "ic_signal_cellular_${it}_4_bar" }),
    themeEngine = true,
    currentLabel = R.string.themestore_signal_current,
    footer = R.string.themestore_signal_footer,
)

class SignalIconsActivity : OverlayStyleActivity() {
    override val viewModelClass = SignalIconsViewModel::class.java
}

class SignalIconsViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)
