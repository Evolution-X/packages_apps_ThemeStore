/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.iconpacks

import android.app.Application
import com.crdroid.themestore.R
import com.crdroid.themestore.overlay.DrawablePreview
import com.crdroid.themestore.overlay.OverlayPart
import com.crdroid.themestore.overlay.OverlayStyle
import com.crdroid.themestore.overlay.OverlayStyleActivity
import com.crdroid.themestore.overlay.OverlayStyleViewModel

private val STYLE = OverlayStyle(
    id = "iconpack",
    catalog = "iconpacks",
    parts = listOf(
        OverlayPart("android.theme.customization.icon_pack.android", "android"),
        OverlayPart("android.theme.customization.icon_pack.systemui", "com.android.systemui"),
    ),
    preview = DrawablePreview(
        listOf("ic_qs_bluetooth", "ic_qs_airplane", "ic_qs_flashlight", "ic_qs_dnd",
            "ic_qs_auto_rotate")
    ),
    themeEngine = false,
    currentLabel = R.string.themestore_iconpack_current,
    footer = R.string.themestore_iconpack_footer,
)

class IconPacksActivity : OverlayStyleActivity() {
    override val viewModelClass = IconPacksViewModel::class.java
}

class IconPacksViewModel(application: Application) : OverlayStyleViewModel(application, STYLE)
