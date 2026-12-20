/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.clock

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.android.internal.util.evolution.ThemeUtils
import com.crdroid.themestore.R
import com.crdroid.themestore.ThemeStoreActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ClockColorMode(val value: String) {
    DEFAULT("default"), ACCENT("accent"), CUSTOM("custom");

    companion object {
        fun of(value: String?) = entries.firstOrNull { it.value == value } ?: DEFAULT
    }
}

internal class ClockSettings(context: Context) {

    private val resolver = context.applicationContext.contentResolver

    var style: Int
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE, 0)
            .takeIf { it in CLOCK_FACES.indices } ?: 0
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE, value)

    var colorMode: ClockColorMode
        get() = ClockColorMode.of(
            Settings.Secure.getStringForUser(
                resolver, Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_COLOR_MODE,
                UserHandle.USER_CURRENT,
            )
        )
        set(value) {
            Settings.Secure.putStringForUser(
                resolver, Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_COLOR_MODE, value.value,
                UserHandle.USER_CURRENT,
            )
        }

    var customColor: Int
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_CUSTOM_COLOR, DEFAULT_COLOR)
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_CUSTOM_COLOR, value)

    var opacity: Int
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_OPACITY, DEFAULT_OPACITY)
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_OPACITY, value)

    var size: Int
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_SIZE, DEFAULT_SIZE)
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_SIZE, value)

    var marginTop: Int
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_MARGIN_TOP, DEFAULT_MARGIN_TOP)
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_MARGIN_TOP, value)

    var dynamicSize: Boolean
        get() = getInt(
            Settings.Secure.LOCKSCREEN_USE_DOUBLE_LINE_CLOCK,
            Resources.getSystem().getInteger(
                com.android.internal.R.integer.config_doublelineClockDefault
            ),
        ) != 0
        set(value) = putInt(Settings.Secure.LOCKSCREEN_USE_DOUBLE_LINE_CLOCK, if (value) 1 else 0)

    var aodAnim: Boolean
        get() = getInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_ANIM, 1) != 0
        set(value) = putInt(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_ANIM, if (value) 1 else 0)

    private fun getInt(key: String, default: Int) =
        Settings.Secure.getIntForUser(resolver, key, default, UserHandle.USER_CURRENT)

    private fun putInt(key: String, value: Int) {
        Settings.Secure.putIntForUser(resolver, key, value, UserHandle.USER_CURRENT)
    }

    companion object {
        const val DEFAULT_COLOR = Color.WHITE
        const val DEFAULT_OPACITY = 100
        const val DEFAULT_SIZE = 100
        const val DEFAULT_MARGIN_TOP = 15
    }
}

internal data class ClockFontOption(val packageName: String, val label: String, val typeface: Typeface?)

internal class ClockFontRepository(context: Context) {

    private val context = context.applicationContext
    private val themeUtils = ThemeUtils.getInstance(this.context)

    fun applied(): String =
        themeUtils.getOverlayInfos(CATEGORY).firstOrNull { it.isEnabled }?.packageName
            ?: DEFAULT_PACKAGE

    fun options(): List<ClockFontOption> =
        themeUtils.getOverlayPackagesForCategory(CATEGORY, DEFAULT_PACKAGE).distinct()
            .map { ClockFontOption(it, label(it), typeface(it)) }

    fun apply(oldPackage: String, newPackage: String): Boolean = try {
        themeUtils.setOverlayEnabled(CATEGORY, oldPackage, oldPackage)
        themeUtils.setOverlayEnabled(CATEGORY, newPackage, DEFAULT_PACKAGE)
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to apply clock font $newPackage", e)
        false
    }

    private fun label(pkg: String): String {
        if (pkg == DEFAULT_PACKAGE) return context.getString(R.string.generic_default)
        return try {
            val pm = context.packageManager
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    private fun typeface(pkg: String): Typeface? = try {
        val res = if (pkg == DEFAULT_PACKAGE) Resources.getSystem()
        else context.packageManager.getResourcesForApplication(pkg)
        val id = res.getIdentifier("config_clockFontFamily", "string", pkg)
        if (id == 0) null else Typeface.create(res.getString(id), Typeface.NORMAL)
    } catch (e: Exception) {
        Log.e(TAG, "Typeface load failed for $pkg", e)
        null
    }

    companion object {
        private const val TAG = "ClockFontRepository"
        private const val CATEGORY = "android.theme.customization.lockscreen_clock_font"
        const val DEFAULT_PACKAGE = "android"
    }
}

internal sealed interface ClockDialog {
    data object Font : ClockDialog
    data object ColorMode : ClockDialog
    data object CustomColor : ClockDialog
}

class ClockStyleViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context = application
    private val settings = ClockSettings(application)
    private val fonts = ClockFontRepository(application)

    internal var applied by mutableIntStateOf(settings.style)
        private set
    internal var colorMode by mutableStateOf(settings.colorMode)
        private set
    internal var customColor by mutableIntStateOf(settings.customColor)
        private set
    internal var opacity by mutableIntStateOf(settings.opacity)
        private set
    internal var size by mutableIntStateOf(settings.size)
        private set
    internal var marginTop by mutableIntStateOf(settings.marginTop)
        private set
    internal var dynamicSize by mutableStateOf(settings.dynamicSize)
        private set
    internal var aodAnim by mutableStateOf(settings.aodAnim)
        private set
    internal var fontOptions by mutableStateOf<List<ClockFontOption>>(emptyList())
        private set
    internal var appliedFont by mutableStateOf(ClockFontRepository.DEFAULT_PACKAGE)
        private set
    internal var dialog by mutableStateOf<ClockDialog?>(null)

    internal val appliedFontLabel: String
        get() = fontOptions.firstOrNull { it.packageName == appliedFont }?.label
            ?: app.getString(R.string.generic_default)

    init {
        refresh()
    }

    fun refresh() {
        applied = settings.style
        colorMode = settings.colorMode
        customColor = settings.customColor
        opacity = settings.opacity
        size = settings.size
        marginTop = settings.marginTop
        dynamicSize = settings.dynamicSize
        aodAnim = settings.aodAnim
        viewModelScope.launch {
            val (options, current) = withContext(Dispatchers.IO) { fonts.options() to fonts.applied() }
            fontOptions = options
            appliedFont = current
        }
    }

    internal fun applyStyle(index: Int) {
        if (index !in CLOCK_FACES.indices) return
        if (index != settings.style) settings.style = index
        applied = index
        Toast.makeText(
            app, app.getString(R.string.themestore_clock_applied, CLOCK_FACES[index].name),
            Toast.LENGTH_SHORT,
        ).show()
    }

    internal fun applyFont(pkg: String) {
        val old = appliedFont
        if (pkg == old) return
        appliedFont = pkg
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { fonts.apply(old, pkg) }) {
                appliedFont = old
                Toast.makeText(app, R.string.themestore_font_apply_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun setColorMode(mode: ClockColorMode) {
        settings.colorMode = mode
        colorMode = mode
    }

    internal fun setCustomColor(color: Int) {
        settings.customColor = color
        customColor = color
    }

    internal fun setOpacity(value: Int) {
        settings.opacity = value
        opacity = value
    }

    internal fun setSize(value: Int) {
        settings.size = value
        size = value
    }

    internal fun setMarginTop(value: Int) {
        settings.marginTop = value
        marginTop = value
    }

    internal fun setDynamicSize(enabled: Boolean) {
        settings.dynamicSize = enabled
        dynamicSize = enabled
    }

    internal fun setAodAnim(enabled: Boolean) {
        settings.aodAnim = enabled
        aodAnim = enabled
    }
}

class ClockStyleActivity : ThemeStoreActivity() {

    private val viewModel by lazy { ViewModelProvider(this)[ClockStyleViewModel::class.java] }

    @Composable
    override fun Screen() {
        ClockStyleContent(
            vm = viewModel,
            onBrowse = { startActivity(Intent(this, ClockBrowseActivity::class.java)) },
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }
}
