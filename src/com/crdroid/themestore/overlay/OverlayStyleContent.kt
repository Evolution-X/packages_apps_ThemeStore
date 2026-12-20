/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.crdroid.themestore.overlay

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.crdroid.themestore.R
import com.crdroid.themestore.ui.ActionItem
import com.crdroid.themestore.ui.ActionRow
import com.crdroid.themestore.ui.AnimatedSection
import com.crdroid.themestore.ui.BusyBanner
import com.crdroid.themestore.ui.ConfirmDialog
import com.crdroid.themestore.ui.FooterPreference
import com.crdroid.themestore.ui.LoadingBox
import com.crdroid.themestore.ui.PreferenceScreen
import com.crdroid.themestore.ui.PreferenceShapes
import com.crdroid.themestore.ui.SectionLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LocalTintPreviews = staticCompositionLocalOf { true }
private val LocalPreviewScale = staticCompositionLocalOf { 1f }

private const val MIN_FRAME_MS = 16L
private const val MIN_PLAY_MS = 5000L

@Composable
internal fun OverlayStyleContent(vm: OverlayStyleViewModel) {
    CompositionLocalProvider(
        LocalTintPreviews provides vm.style.preview.tinted,
        LocalPreviewScale provides vm.style.preview.scale,
    ) {
        OverlayStyleScreen(vm)
    }
}

@Composable
private fun OverlayStyleScreen(vm: OverlayStyleViewModel) {
    val busy = vm.busy
    val busyLabel = (vm.installed + vm.available).firstOrNull { it.key == busy?.key }?.label

    OverlayDialogs(vm)

    PreferenceScreen {
        val current = vm.current
        CurrentStyleCard(
            title = stringResource(vm.style.currentLabel),
            label = current?.label ?: stringResource(R.string.generic_default),
            icons = current?.icons,
            play = vm.player(current),
        )

        AnimatedSection(visible = busy != null && busyLabel != null) {
            BusyBanner(
                text = stringResource(
                    when (busy) {
                        is OverlayBusy.Downloading -> R.string.themestore_downloading
                        is OverlayBusy.Installing -> R.string.themestore_installing
                        is OverlayBusy.Removing -> R.string.themestore_removing
                        else -> R.string.themestore_applying
                    },
                    busyLabel.orEmpty(),
                ),
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        if (current != null && current.removable) {
            Spacer(Modifier.height(8.dp))
            ActionRow(
                listOf(
                    ActionItem(
                        text = stringResource(R.string.generic_remove),
                        icon = Icons.Rounded.DeleteOutline,
                        enabled = busy == null,
                        onClick = { vm.confirmRemove(current) },
                    ),
                ),
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel(stringResource(R.string.themestore_on_device_section))
        StyleGrid(
            options = vm.installed,
            applied = vm.applied,
            busyKey = busy?.key,
            enabled = busy == null,
            onClick = vm::onOptionClicked,
            onLongClick = vm::confirmRemove,
        )

        Spacer(Modifier.height(24.dp))
        SectionLabel(stringResource(R.string.themestore_available_section))
        when {
            vm.loading && vm.available.isEmpty() -> LoadingBox(Modifier.padding(vertical = 48.dp))
            vm.catalogFailed -> CatalogErrorCard(
                enabled = busy == null,
                onRetry = { vm.refresh(reloadCatalog = true) },
            )
            vm.available.isEmpty() -> Text(
                text = stringResource(R.string.themestore_all_installed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            else -> StyleGrid(
                options = vm.available,
                applied = vm.applied,
                busyKey = busy?.key,
                enabled = busy == null,
                onClick = vm::onOptionClicked,
                onLongClick = {},
            )
        }

        // The text is shared with crDroid, but the styles come from our repository.
        FooterPreference(text = stringResource(vm.style.footer).replace("crDroid", "Evolution X"))
    }
}

@Composable
private fun OverlayDialogs(vm: OverlayStyleViewModel) {
    when (val dialog = vm.dialog) {
        null -> Unit
        is OverlayDialog.Install -> {
            val option = dialog.option
            val entry = option.entry ?: return
            val context = LocalContext.current
            val size = remember(entry) { Formatter.formatShortFileSize(context, entry.size) }
            OverlayActionDialog(
                title = option.label,
                details = stringResource(
                    if (option.downloaded) R.string.themestore_downloaded_size
                    else R.string.themestore_download_size,
                    size,
                ),
                icons = option.icons,
                play = vm.player(option),
                message = stringResource(R.string.themestore_install_message),
                primaryText = stringResource(R.string.themestore_install_apply),
                onPrimary = { vm.install(option, apply = true) },
                secondaryText = stringResource(
                    if (option.downloaded) R.string.themestore_install_only
                    else R.string.themestore_download_only,
                ),
                onSecondary = {
                    if (option.downloaded) vm.install(option, apply = false) else vm.download(option)
                },
                tertiaryText = if (option.downloaded) {
                    stringResource(R.string.generic_delete_download)
                } else {
                    null
                },
                onTertiary = { vm.deleteDownload(option) },
                onDismiss = vm::dismissDialog,
            )
        }
        is OverlayDialog.Remove -> ConfirmDialog(
            title = stringResource(R.string.themestore_remove_title, dialog.option.label),
            message = stringResource(R.string.themestore_remove_message),
            confirmText = stringResource(R.string.generic_remove),
            onConfirm = { vm.remove(dialog.option) },
            onDismiss = vm::dismissDialog,
            destructive = true,
        )
    }
}

@Composable
private fun OverlayActionDialog(
    title: String,
    details: String,
    icons: List<ImageBitmap>?,
    play: (suspend () -> PreviewAnimation?)?,
    message: String,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    tertiaryText: String?,
    onTertiary: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (icons != null) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                            PreviewStrip(icons, iconSize = 36.dp, spacing = 12.dp, play = play)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onPrimary,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PreferenceShapes.pill,
                ) { Text(primaryText) }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = onSecondary,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PreferenceShapes.pill,
                ) { Text(secondaryText) }
                if (tertiaryText != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        shape = PreferenceShapes.pill,
                    ) { Text(tertiaryText) }
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun CurrentStyleCard(
    title: String,
    label: String,
    icons: List<ImageBitmap>?,
    play: (suspend () -> PreviewAnimation?)?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PreferenceShapes.single,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            PreviewStrip(icons, iconSize = 36.dp, spacing = 12.dp, play = play)
        }
    }
}

@Composable
private fun StyleGrid(
    options: List<OverlayOption>,
    applied: String,
    busyKey: String?,
    enabled: Boolean,
    onClick: (OverlayOption) -> Unit,
    onLongClick: (OverlayOption) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 840.dp -> 4
            maxWidth >= 560.dp -> 3
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { option ->
                        StyleCard(
                            option = option,
                            selected = option.key == applied,
                            working = option.key == busyKey,
                            enabled = enabled,
                            onClick = { onClick(option) },
                            onLongClick = { onLongClick(option) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun StyleCard(
    option: OverlayOption,
    selected: Boolean,
    working: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val highlighted = selected || working
    val container by animateColorAsState(
        targetValue = if (highlighted) scheme.primaryContainer else scheme.surfaceBright,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "overlay_card_container",
    )
    val content = if (highlighted) scheme.onPrimaryContainer else scheme.onSurface
    val badge = when {
        option.updatable -> stringResource(R.string.themestore_update_available)
        option.downloaded -> stringResource(R.string.generic_downloaded)
        !option.installed && option.entry != null ->
            Formatter.formatShortFileSize(LocalContext.current, option.entry.size)
        else -> null
    }
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = modifier
            .heightIn(min = 120.dp)
            .clip(shape)
            .combinedClickable(
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { this.selected = selected },
        shape = shape,
        color = container,
        contentColor = content,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) {
                    if (option.icons != null) {
                        IconStrip(option.icons, iconSize = 20.dp, spacing = 4.dp)
                    } else if (!option.installed) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            tint = LocalContentColor.current.copy(alpha = 0.72f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                when {
                    working -> LoadingIndicator(Modifier.size(28.dp))
                    selected -> Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.generic_selected),
                        tint = scheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f, fill = true).heightIn(min = 12.dp))
            Text(
                text = option.label,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badge != null) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IconStrip(icons: List<ImageBitmap>?, iconSize: Dp, spacing: Dp) {
    val tint = LocalContentColor.current.takeIf { LocalTintPreviews.current }
    val size = iconSize * LocalPreviewScale.current
    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
        if (icons == null) {
            Spacer(Modifier.size(size))
            return@Row
        }
        icons.forEach { icon ->
            Image(
                bitmap = icon,
                contentDescription = null,
                colorFilter = tint?.let { ColorFilter.tint(it) },
                modifier = Modifier.size(size),
            )
        }
    }
}

// A single still that loops its animation for a few seconds when tapped; a second tap stops it.
@Composable
private fun PreviewStrip(
    icons: List<ImageBitmap>?,
    iconSize: Dp,
    spacing: Dp,
    play: (suspend () -> PreviewAnimation?)?,
) {
    val still = icons?.singleOrNull()
    if (play == null || still == null) {
        IconStrip(icons, iconSize, spacing)
        return
    }
    val size = iconSize * LocalPreviewScale.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val scope = rememberCoroutineScope()
    var frame by remember(still) { mutableStateOf<ImageBitmap?>(null) }
    var job by remember(still) { mutableStateOf<Job?>(null) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black)
            .clickable(onClickLabel = stringResource(R.string.themestore_play_animation)) {
                job?.takeIf { it.isActive }?.let {
                    it.cancel()
                    return@clickable
                }
                job = scope.launch {
                    try {
                        val animation = play() ?: return@launch
                        if (animation.frameCount == 0) return@launch
                        val end = SystemClock.uptimeMillis() + MIN_PLAY_MS
                        do {
                            repeat(animation.frameCount) { i ->
                                val start = SystemClock.uptimeMillis()
                                withContext(Dispatchers.IO) { animation.frame(i, px) }
                                    ?.let { frame = it.asImageBitmap() }
                                val elapsed = SystemClock.uptimeMillis() - start
                                delay(maxOf(animation.duration(i).toLong(), MIN_FRAME_MS) - elapsed)
                            }
                        } while (SystemClock.uptimeMillis() < end)
                    } finally {
                        frame = null
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = frame ?: still,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )
        if (frame == null) {
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(size / 3),
            )
        }
    }
}

@Composable
private fun CatalogErrorCard(enabled: Boolean, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PreferenceShapes.single,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.themestore_catalog_error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry, enabled = enabled) {
                Text(stringResource(R.string.generic_retry))
            }
        }
    }
}
