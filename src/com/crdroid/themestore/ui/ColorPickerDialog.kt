/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.crdroid.themestore.R
import java.util.Locale

private val STATIC_PRESETS = intArrayOf(
    0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFF44336.toInt(), 0xFFFF9800.toInt(),
    0xFFFFEB3B.toInt(), 0xFF4CAF50.toInt(), 0xFF00BCD4.toInt(), 0xFF2196F3.toInt(),
    0xFF9C27B0.toInt(), 0xFFE91E63.toInt(),
)

private val HUE_COLORS = List(7) { Color(AndroidColor.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }

private fun Int.toHex(): String = String.format(Locale.US, "#%06X", this and 0xFFFFFF)

private fun parseHex(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6) return null
    return hex.toLongOrNull(16)?.let { (it or 0xFF000000).toInt() }
}

@Composable
fun ColorPickerDialog(
    initialColor: Int,
    defaultColor: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val presets = remember {
        val system = listOf(
            android.R.color.system_accent1_500,
            android.R.color.system_accent2_500,
            android.R.color.system_accent3_500,
        ).mapNotNull { runCatching { context.getColor(it) }.getOrNull() }
        (system + STATIC_PRESETS.toList()).map { it or 0xFF000000.toInt() }.distinct()
    }
    val start = remember { FloatArray(3).also { AndroidColor.colorToHSV(initialColor, it) } }
    var hue by rememberSaveable { mutableFloatStateOf(start[0]) }
    var sat by rememberSaveable { mutableFloatStateOf(start[1]) }
    var value by rememberSaveable { mutableFloatStateOf(start[2]) }
    val color = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    var hex by rememberSaveable { mutableStateOf(color.toHex()) }
    val hexValid = parseHex(hex) != null

    fun setColor(newColor: Int) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(newColor, hsv)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]
        hex = newColor.toHex()
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.themestore_color_picker_title),
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SaturationValuePanel(hue, sat, value) { s, v ->
                    sat = s; value = v
                    hex = AndroidColor.HSVToColor(floatArrayOf(hue, s, v)).toHex()
                }
                HueBar(hue) {
                    hue = it
                    hex = AndroidColor.HSVToColor(floatArrayOf(it, sat, value)).toHex()
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Swatch(initialColor, selected = false, size = 40)
                    Swatch(color, selected = false, size = 40)
                    SettingsTextField(
                        value = hex,
                        onValueChange = { text ->
                            hex = text
                            parseHex(text)?.let { parsed ->
                                val hsv = FloatArray(3)
                                AndroidColor.colorToHSV(parsed, hsv)
                                hue = hsv[0]; sat = hsv[1]; value = hsv[2]
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.themestore_color_picker_hex_rgb),
                        isError = !hexValid,
                        supportingText = if (hexValid) null
                        else stringResource(R.string.themestore_color_picker_hex_invalid),
                    )
                }
                SectionLabel(stringResource(R.string.themestore_color_picker_presets))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(presets) { preset ->
                        Swatch(
                            color = preset,
                            selected = (preset and 0xFFFFFF) == (color and 0xFFFFFF),
                            size = 40,
                            onClick = { setColor(preset) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onPick(color) },
                enabled = hexValid,
            ) { Text(stringResource(R.string.generic_select)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { setColor(defaultColor) }) {
                    Text(stringResource(R.string.themestore_color_picker_reset))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun SaturationValuePanel(
    hue: Float,
    sat: Float,
    value: Float,
    onChange: (Float, Float) -> Unit,
) {
    val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    val change by rememberUpdatedState(onChange)
    fun pick(offset: Offset, width: Float, height: Float) = change(
        (offset.x / width).coerceIn(0f, 1f),
        1f - (offset.y / height).coerceIn(0f, 1f),
    )
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.6f)
            .clip(RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                detectTapGestures { pick(it, size.width.toFloat(), size.height.toFloat()) }
            }
            .pointerInput(Unit) {
                detectDragGestures { pointer, _ ->
                    pick(pointer.position, size.width.toFloat(), size.height.toFloat())
                }
            },
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val center = Offset(sat * size.width, (1f - value) * size.height)
        drawCircle(Color.White, radius = 10.dp.toPx(), center = center, style = Stroke(3.dp.toPx()))
    }
}

@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    fun pick(x: Float, width: Float) = change((x / width).coerceIn(0f, 1f) * 360f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures { pick(it.x, size.width.toFloat()) }
            }
            .pointerInput(Unit) {
                detectDragGestures { pointer, _ -> pick(pointer.position.x, size.width.toFloat()) }
            },
    ) {
        drawRect(Brush.horizontalGradient(HUE_COLORS))
        val x = (hue / 360f) * size.width
        drawCircle(
            Color.White,
            radius = size.height / 2f - 2.dp.toPx(),
            center = Offset(x.coerceIn(size.height / 2f, size.width - size.height / 2f), size.height / 2f),
            style = Stroke(3.dp.toPx()),
        )
    }
}

@Composable
fun Swatch(
    color: Int,
    selected: Boolean,
    size: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val fill = Color(color)
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = if (fill.luminance() > 0.5f) Color.Black else Color.White,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
