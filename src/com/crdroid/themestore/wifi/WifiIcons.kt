/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.wifi

import android.app.Application
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.DrawablePreview
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel

private val STYLE = OverlayStyle(
    id = "wifi",
    catalog = "wifiicons",
    parts = listOf(OverlayPart("android.theme.customization.wifi_icon", "android")),
    preview = DrawablePreview((0..4).map { "ic_wifi_signal_$it" }),
    themeEngine = true,
    currentLabel = R.string.themestore_wifi_current,
    footer = R.string.themestore_wifi_footer,
)

class WifiIconsActivity : OverlayStyleActivity() {
    override val viewModelClass = WifiIconsViewModel::class.java
}

class WifiIconsViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)
