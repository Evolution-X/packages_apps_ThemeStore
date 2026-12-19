/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.clock

import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.crdroid.themestore.R
import com.crdroid.themestore.ThemeStoreActivity
import com.crdroid.themestore.ui.navigationBarInset
import com.crdroid.themestore.ui.toolbarNestedScroll
import com.google.android.material.appbar.AppBarLayout

class ClockBrowseActivity : ThemeStoreActivity() {

    private val viewModel by lazy { ViewModelProvider(this)[ClockStyleViewModel::class.java] }

    // The content is sized for the collapsed toolbar; lift the FAB by what the toolbar hides.
    private var toolbarObscured by mutableIntStateOf(0)
    private val appBarListener = AppBarLayout.OnOffsetChangedListener { bar, offset ->
        toolbarObscured = (bar.totalScrollRange + offset).coerceAtLeast(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<AppBarLayout>(com.android.settingslib.collapsingtoolbar.R.id.app_bar)
            ?.addOnOffsetChangedListener(appBarListener)
    }

    override fun onDestroy() {
        findViewById<AppBarLayout>(com.android.settingslib.collapsingtoolbar.R.id.app_bar)
            ?.removeOnOffsetChangedListener(appBarListener)
        super.onDestroy()
    }

    @Composable
    override fun Screen() {
        ClockBrowseContent(
            applied = viewModel.applied,
            fabOffset = { toolbarObscured },
            onApply = {
                viewModel.applyStyle(it)
                finish()
            },
        )
    }
}

@Composable
private fun ClockBrowseContent(applied: Int, fabOffset: () -> Int, onApply: (Int) -> Unit) {
    val view = LocalView.current
    val wallpaper = rememberLockWallpaper()
    var selected by rememberSaveable { mutableIntStateOf(applied) }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp + navigationBarInset(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .toolbarNestedScroll(),
        ) {
            items(count = CLOCK_FACES.size, key = { it }) { index ->
                ClockCard(
                    face = CLOCK_FACES[index],
                    selected = index == selected,
                    wallpaper = wallpaper,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        selected = index
                    },
                )
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                onApply(selected)
            },
            expanded = selected != applied,
            icon = { Icon(Icons.Rounded.Check, contentDescription = null) },
            text = { Text(stringResource(R.string.generic_apply)) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp + navigationBarInset())
                .offset { IntOffset(0, -fabOffset()) },
        )
    }
}

@Composable
private fun ClockCard(
    face: ClockFace,
    selected: Boolean,
    wallpaper: ImageBitmap?,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clickable(onClick = onClick),
            shape = shape,
            border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Box {
                ClockFacePreview(
                    face = face,
                    wallpaper = wallpaper,
                    wallpaperAlpha = 0.6f,
                    modifier = Modifier.fillMaxSize(),
                )
                if (selected) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(22.dp),
                    )
                }
            }
        }
        Text(
            text = face.name,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        )
    }
}
