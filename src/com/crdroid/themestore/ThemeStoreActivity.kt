/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore

import android.os.Bundle
import androidx.compose.runtime.Composable
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.crdroid.themestore.ui.settingsComposeView

abstract class ThemeStoreActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            settingsComposeView(this).apply {
                setContent { SettingsTheme { Screen() } }
            }
        )
    }

    @Composable
    protected abstract fun Screen()
}
