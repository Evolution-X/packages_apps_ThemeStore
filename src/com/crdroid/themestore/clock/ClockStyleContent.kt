/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.clock

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.crdroid.themestore.R
import com.crdroid.themestore.ui.ActionItem
import com.crdroid.themestore.ui.ActionRow
import com.crdroid.themestore.ui.ChoiceDialog
import com.crdroid.themestore.ui.ColorPickerDialog
import com.crdroid.themestore.ui.FooterPreference
import com.crdroid.themestore.ui.NavigationPreference
import com.crdroid.themestore.ui.Preference
import com.crdroid.themestore.ui.PreferenceGroup
import com.crdroid.themestore.ui.PreferenceScreen
import com.crdroid.themestore.ui.PrimaryAction
import com.crdroid.themestore.ui.SliderPreference
import com.crdroid.themestore.ui.Swatch
import com.crdroid.themestore.ui.SwitchPreference
import java.util.Locale
import kotlinx.coroutines.flow.drop

@Composable
internal fun ClockStyleContent(vm: ClockStyleViewModel, onBrowse: () -> Unit) {
    val view = LocalView.current
    val wallpaper = rememberLockWallpaper()
    val pager = rememberPagerState(initialPage = vm.applied) { CLOCK_FACES.size }

    LaunchedEffect(vm.applied) {
        if (pager.currentPage != vm.applied) pager.scrollToPage(vm.applied)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    val colorModes = listOf(
        stringResource(R.string.generic_default),
        stringResource(R.string.generic_accent_color),
        stringResource(R.string.generic_custom_color),
    )
    val dp = stringResource(R.string.generic_unit_dp)

    PreferenceScreen {
        Surface(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 8.dp)
                .size(width = 220.dp, height = 440.dp),
            shape = RoundedCornerShape(36.dp),
            border = BorderStroke(3.dp, MaterialTheme.colorScheme.outline),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Box {
                if (wallpaper != null) {
                    Image(
                        bitmap = wallpaper,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                ) { page ->
                    ClockFacePreview(
                        face = CLOCK_FACES[page],
                        wallpaper = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .padding(horizontal = 10.dp),
                    )
                }
                FaceLabel(
                    name = CLOCK_FACES[pager.currentPage].name,
                    applied = pager.currentPage == vm.applied,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 24.dp),
                )
            }
        }

        Text(
            text = stringResource(R.string.themestore_clock_swipe_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
        )

        PrimaryAction(
            text = stringResource(R.string.generic_apply),
            icon = Icons.Rounded.Check,
            enabled = pager.currentPage != vm.applied,
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                vm.applyStyle(pager.currentPage)
            },
        )
        Spacer(Modifier.height(8.dp))
        ActionRow(
            listOf(
                ActionItem(
                    text = stringResource(R.string.themestore_clock_browse_all),
                    icon = Icons.Rounded.GridView,
                    onClick = onBrowse,
                )
            )
        )

        PreferenceGroup(title = stringResource(R.string.generic_appearance)) {
            item {
                NavigationPreference(
                    title = stringResource(R.string.themestore_clock_font_title),
                    summary = vm.appliedFontLabel,
                    icon = Icons.Rounded.FontDownload,
                    onClick = { vm.dialog = ClockDialog.Font },
                )
            }
            item {
                NavigationPreference(
                    title = stringResource(R.string.themestore_clock_color_mode_title),
                    summary = colorModes[vm.colorMode.ordinal],
                    icon = Icons.Rounded.Palette,
                    onClick = { vm.dialog = ClockDialog.ColorMode },
                )
            }
            if (vm.colorMode == ClockColorMode.CUSTOM) {
                item {
                    Preference(
                        title = stringResource(R.string.generic_custom_color),
                        summary = String.format(Locale.US, "#%06X", vm.customColor and 0xFFFFFF),
                        onClick = { vm.dialog = ClockDialog.CustomColor },
                        trailing = { Swatch(vm.customColor, selected = false, size = 32) },
                    )
                }
            }
            item {
                SliderPreference(
                    title = stringResource(R.string.themestore_clock_opacity_title),
                    summary = stringResource(R.string.themestore_clock_opacity_summary),
                    value = vm.opacity,
                    range = 10..100,
                    valueLabel = { "$it%" },
                    defaultValue = ClockSettings.DEFAULT_OPACITY,
                    onValueChange = vm::setOpacity,
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.generic_advanced)) {
            item {
                SliderPreference(
                    title = stringResource(R.string.themestore_clock_size_title),
                    summary = stringResource(R.string.themestore_clock_size_summary),
                    value = vm.size,
                    range = 50..150,
                    valueLabel = { "$it%" },
                    defaultValue = ClockSettings.DEFAULT_SIZE,
                    onValueChange = vm::setSize,
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.themestore_clock_dynamic_size_title),
                    summary = stringResource(R.string.themestore_clock_dynamic_size_summary),
                    checked = vm.dynamicSize,
                    onCheckedChange = vm::setDynamicSize,
                )
            }
            item {
                SliderPreference(
                    title = stringResource(R.string.themestore_clock_margin_top_title),
                    summary = stringResource(R.string.themestore_clock_margin_top_summary),
                    value = vm.marginTop,
                    range = 0..100,
                    valueLabel = { "$it $dp" },
                    defaultValue = ClockSettings.DEFAULT_MARGIN_TOP,
                    onValueChange = vm::setMarginTop,
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.themestore_clock_aod_anim_title),
                    summary = stringResource(R.string.themestore_clock_aod_anim_summary),
                    checked = vm.aodAnim,
                    onCheckedChange = vm::setAodAnim,
                )
            }
        }

        FooterPreference(stringResource(R.string.themestore_clock_footer))
    }

    when (vm.dialog) {
        ClockDialog.Font -> ChoiceDialog(
            title = stringResource(R.string.themestore_clock_font_title),
            options = vm.fontOptions.map { it.label },
            optionFonts = vm.fontOptions.map { opt -> opt.typeface?.let { FontFamily(it) } },
            selected = vm.fontOptions.indexOfFirst { it.packageName == vm.appliedFont },
            onPick = { vm.applyFont(vm.fontOptions[it].packageName) },
            onDismiss = { vm.dialog = null },
        )
        ClockDialog.ColorMode -> ChoiceDialog(
            title = stringResource(R.string.themestore_clock_color_mode_title),
            options = colorModes,
            selected = vm.colorMode.ordinal,
            onPick = { vm.setColorMode(ClockColorMode.entries[it]) },
            onDismiss = { vm.dialog = null },
        )
        ClockDialog.CustomColor -> ColorPickerDialog(
            initialColor = vm.customColor,
            defaultColor = ClockSettings.DEFAULT_COLOR,
            onPick = vm::setCustomColor,
            onDismiss = { vm.dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun FaceLabel(name: String, applied: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.45f),
        contentColor = Color.White,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (applied) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        }
    }
}
