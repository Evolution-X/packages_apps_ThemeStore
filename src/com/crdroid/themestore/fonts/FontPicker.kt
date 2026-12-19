/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.fonts

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.fonts.FontManager
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.crdroid.themestore.R
import com.crdroid.themestore.ThemeStoreActivity
import com.crdroid.themestore.fonts.ExternalFontInstaller.InstallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FontPickerActivity : ThemeStoreActivity() {

    private val viewModel by lazy { ViewModelProvider(this)[FontPickerViewModel::class.java] }

    private val fontFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.inspect(it) } }

    @Composable
    override fun Screen() {
        FontPickerContent(
            vm = viewModel,
            onAddFont = { fontFilePicker.launch(FONT_MIME_TYPES) },
            onBrowseOnline = { startActivity(Intent(this, OnlineFontsActivity::class.java)) },
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private companion object {
        val FONT_MIME_TYPES = arrayOf(
            "font/ttf", "font/otf", "font/sfnt", "font/collection",
            "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt",
            "application/vnd.ms-opentype", "application/octet-stream",
        )
    }
}

internal object CustomFontInstall {
    fun start(
        context: Context,
        preview: ExternalFontInstaller.FontFilePreview,
        rebootNow: Boolean,
        onError: (String) -> Unit,
    ) {
        val app = context.applicationContext
        FontOps.run(FontBusy.Installing(preview.postScriptName)) {
            install(app, preview, rebootNow, onError)
        }
    }

    fun startFromFile(
        context: Context,
        file: File,
        name: String,
        rebootNow: Boolean,
        onError: (String) -> Unit,
    ) {
        val app = context.applicationContext
        FontOps.run(FontBusy.Installing(name)) {
            val preview = ExternalFontInstaller(app).inspectFile(file, name)
            if (preview == null) {
                onError(app.getString(R.string.themestore_font_error_invalid_file))
            } else {
                install(app, preview, rebootNow, onError)
            }
        }
    }

    private suspend fun install(
        app: Context,
        preview: ExternalFontInstaller.FontFilePreview,
        rebootNow: Boolean,
        onError: (String) -> Unit,
    ) {
        val repo = FontRepository(app)
        val installer = ExternalFontInstaller(app)
        val tracker = FontRestartTracker(app)
        when (val result = installer.install(preview)) {
            is InstallResult.Success -> {
                repo.setCustomFontName(result.postScriptName)
                // Recorded before the overlay switch, which recreates this activity.
                tracker.markPending(RestartKind.REBOOT, result.postScriptName)
                // An overlay pointing the UI at another family would hide the custom font.
                val overlayReset = withContext(Dispatchers.IO) { repo.resetOverlayToDefault() }
                if (!overlayReset) FontOps.toast(app, R.string.themestore_font_overlay_reset_failed)
                if (rebootNow) ExternalFontInstaller.rebootDevice()
            }
            InstallResult.Invalid -> FontOps.toast(app, R.string.themestore_font_invalid_file)
            is InstallResult.Failed -> onError(
                if (result.code == ExternalFontInstaller.RESULT_EXCEPTION) {
                    app.getString(R.string.themestore_font_install_failed, result.code)
                } else {
                    FontOps.errorMessage(app, result.code)
                },
            )
        }
    }
}

internal sealed interface FontDialog {
    data class Apply(val option: FontOption, val fromCustom: Boolean) : FontDialog

    class Install(val preview: ExternalFontInstaller.FontFilePreview) : FontDialog

    data class Error(val message: String) : FontDialog
}

class FontPickerViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context = application
    private val repo = FontRepository(application)
    private val installer = ExternalFontInstaller(application)
    private val tracker = FontRestartTracker(application)

    internal var options by mutableStateOf<List<FontOption>>(emptyList())
        private set
    internal var loading by mutableStateOf(true)
        private set
    internal var appliedPackage by mutableStateOf(FontRepository.DEFAULT_PACKAGE)
        private set
    internal var customName by mutableStateOf<String?>(null)
        private set
    internal var customTypeface by mutableStateOf<Typeface?>(null)
        private set
    internal var pending by mutableStateOf<PendingRestart?>(null)
        private set
    internal var dialog by mutableStateOf<FontDialog?>(null)
        private set

    internal val selectedKey: String get() = if (customName != null) CUSTOM_KEY else appliedPackage

    internal val currentLabel: String
        get() = customName
            ?: options.firstOrNull { it.packageName == appliedPackage }?.label
            ?: app.getString(R.string.generic_default)

    internal val currentTypeface: Typeface?
        get() = if (customName != null) customTypeface
        else options.firstOrNull { it.packageName == appliedPackage }?.typeface

    private data class Snapshot(
        val options: List<FontOption>,
        val applied: String,
        val custom: String?,
        val customTypeface: Typeface?,
        val pending: PendingRestart?,
    )

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val s = withContext(Dispatchers.IO) {
                val custom = repo.customFontName()
                Snapshot(
                    options = repo.loadOptions(),
                    applied = repo.appliedPackage(),
                    custom = custom,
                    customTypeface = if (custom != null) installer.loadInstalledTypeface() else null,
                    pending = tracker.pending(),
                )
            }
            options = s.options
            appliedPackage = s.applied
            customName = s.custom
            customTypeface = s.customTypeface
            pending = s.pending
            loading = false
        }
    }

    internal fun onFontClicked(option: FontOption) {
        if (FontOps.busy != null || option.packageName == selectedKey) return
        dialog = FontDialog.Apply(option, fromCustom = customName != null)
    }

    internal fun onRemoveCustom() {
        val default = options.firstOrNull { it.isDefault }
            ?: FontOption(FontRepository.DEFAULT_PACKAGE, app.getString(R.string.generic_default), null)
        dialog = FontDialog.Apply(default, fromCustom = true)
    }

    internal fun apply(option: FontOption, fromCustom: Boolean, restartNow: Boolean) {
        dialog = null
        val kind = if (fromCustom) RestartKind.REBOOT else RestartKind.SYSTEMUI
        FontOps.run(FontBusy.Applying(option.packageName)) {
            val previous = tracker.pending()
            // Recorded first: the overlay change below recreates this activity.
            tracker.markPending(kind, option.label)
            val code = withContext(Dispatchers.IO) {
                repo.applyOverlay(option.packageName, fromCustom)
            }
            if (code != FontManager.RESULT_SUCCESS) {
                tracker.restore(previous)
                dialog = FontDialog.Error(
                    if (code == ExternalFontInstaller.RESULT_EXCEPTION) {
                        app.getString(R.string.themestore_font_apply_failed)
                    } else {
                        FontOps.errorMessage(app, code)
                    },
                )
                return@run
            }
            if (restartNow) {
                when (tracker.pending()?.kind ?: kind) {
                    RestartKind.REBOOT -> ExternalFontInstaller.rebootDevice()
                    RestartKind.SYSTEMUI -> FontOps.restartRequest = RestartKind.SYSTEMUI
                }
            }
        }
    }

    internal fun inspect(uri: Uri) {
        if (FontOps.busy != null) return
        FontOps.run(FontBusy.Reading) {
            val preview = installer.inspect(uri)
            if (preview == null) {
                FontOps.toast(app, R.string.themestore_font_invalid_file)
            } else {
                dialog = FontDialog.Install(preview)
            }
        }
    }

    internal fun cancelInstall() {
        dialog = null
        installer.discardPreview()
    }

    internal fun install(preview: ExternalFontInstaller.FontFilePreview, rebootNow: Boolean) {
        dialog = null
        CustomFontInstall.start(app, preview, rebootNow) { dialog = FontDialog.Error(it) }
    }

    internal fun dismissDialog() {
        if (dialog is FontDialog.Install) cancelInstall() else dialog = null
    }

    internal fun restartNow(activityContext: Context) {
        val kind = pending?.kind ?: return
        tracker.restartNow(kind, activityContext)
        if (kind == RestartKind.SYSTEMUI) pending = null
    }

    internal fun consumeRestartRequest(activityContext: Context) {
        val kind = FontOps.restartRequest ?: return
        FontOps.restartRequest = null
        tracker.restartNow(kind, activityContext)
        pending = null
    }

    internal companion object {
        const val CUSTOM_KEY = "__custom_font__"
    }
}
