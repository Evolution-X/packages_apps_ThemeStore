/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.wifi

import android.app.Application
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel

private val STYLE = OverlayStyle(
    id = "wifi",
    category = "android.theme.customization.wifi_icon",
    catalog = "wifiicons",
    drawables = (0..4).map { "ic_wifi_signal_$it" },
    currentLabel = R.string.themestore_wifi_current,
    footer = R.string.themestore_wifi_footer,
)

class WifiIconsActivity : OverlayStyleActivity() {
    override val viewModelClass = WifiIconsViewModel::class.java
}

class WifiIconsViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)
