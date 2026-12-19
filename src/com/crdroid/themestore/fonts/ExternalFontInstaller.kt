/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.fonts

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.FontFileUtil
import android.graphics.fonts.FontManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.ServiceManager
import android.provider.OpenableColumns
import android.util.Log
import com.android.internal.statusbar.IStatusBarService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.FileChannel

class ExternalFontInstaller(context: Context) {

    companion object {
        private const val TAG = "ExternalFontInstaller"
        private const val CUSTOM_FONT_FILE = "cust_font.ttf"
        private const val TEMP_PREVIEW_FONT = "preview_font.ttf"

        const val MAX_FONT_BYTES = 64L * 1024L * 1024L

        const val CUSTOM_FONT_FAMILY = "sans-serif"

        const val RESULT_EXCEPTION = -20000

        fun rebootDevice() {
            runCatching {
                val binder = ServiceManager.getService("statusbar")
                val statusBarService = IStatusBarService.Stub.asInterface(binder)
                statusBarService.reboot(false, "system_font_change")
            }.onFailure {
                Log.e(TAG, "Failed to reboot device via statusbar service", it)
            }
        }
    }

    class FontFilePreview internal constructor(
        internal val file: File,
        val postScriptName: String,
        val displayName: String?,
        val sizeBytes: Long,
        val typeface: Typeface,
    )

    sealed interface InstallResult {
        data class Success(val postScriptName: String) : InstallResult
        data object Invalid : InstallResult
        data class Failed(val code: Int) : InstallResult
    }

    private val context: Context = context.applicationContext
    private val fontManager: FontManager? = this.context.getSystemService(FontManager::class.java)

    fun customFontName(): String? = runCatching { fontManager?.customFontName }
        .onFailure { Log.e(TAG, "getCustomFontName failed", it) }
        .getOrNull()
        ?.takeIf { it.isNotEmpty() }

    suspend fun inspect(uri: Uri): FontFilePreview? = withContext(Dispatchers.IO) {
        val file = copyUriToCache(uri, TEMP_PREVIEW_FONT) ?: return@withContext null
        previewOf(file, queryDisplayName(uri))
    }

    suspend fun inspectFile(source: File, displayName: String?): FontFilePreview? =
        withContext(Dispatchers.IO) {
            val file = copyFileToCache(source, TEMP_PREVIEW_FONT) ?: return@withContext null
            previewOf(file, displayName)
        }

    private fun previewOf(file: File, displayName: String?): FontFilePreview? {
        val postScriptName = extractPostScriptName(file)
        val typeface = postScriptName?.let {
            runCatching { Typeface.createFromFile(file) }
                .onFailure { e -> Log.e(TAG, "Failed to create preview typeface for $it", e) }
                .getOrNull()
        }
        if (postScriptName == null || typeface == null) {
            file.delete()
            return null
        }
        return FontFilePreview(
            file = file,
            postScriptName = postScriptName,
            displayName = displayName,
            sizeBytes = file.length(),
            typeface = typeface,
        )
    }

    fun discardPreview() = cleanupPreviewFont()

    fun loadInstalledTypeface(): Typeface? {
        val local = listOf(File(context.filesDir, CUSTOM_FONT_FILE), File(context.cacheDir, CUSTOM_FONT_FILE))
            .firstOrNull { it.isFile && it.length() > 0L }
        val file = local ?: customFontName()?.let { systemFontFile(it) }
        return file?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
    }

    suspend fun install(preview: FontFilePreview): InstallResult = withContext(Dispatchers.IO) {
        val source = preview.file
        if (!source.isFile || source.length() > MAX_FONT_BYTES) return@withContext InstallResult.Invalid
        val postScriptName = extractPostScriptName(source) ?: return@withContext InstallResult.Invalid
        val manager = fontManager ?: return@withContext InstallResult.Failed(RESULT_EXCEPTION)

        val code = runCatching {
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                manager.installCustomFont(pfd)
            }
        }.onFailure { Log.e(TAG, "installCustomFont failed", it) }
            .getOrDefault(RESULT_EXCEPTION)
        if (code != FontManager.RESULT_SUCCESS) {
            Log.e(TAG, "installCustomFont returned $code for $postScriptName")
            return@withContext InstallResult.Failed(code)
        }

        runCatching {
            val target = File(context.filesDir, CUSTOM_FONT_FILE)
            val staged = File(context.filesDir, "$CUSTOM_FONT_FILE.tmp")
            source.copyTo(staged, overwrite = true)
            if (!staged.renameTo(target)) {
                staged.delete()
                error("Could not move preview copy")
            }
        }.onFailure { Log.w(TAG, "Could not keep a preview copy of the custom font", it) }
        File(context.cacheDir, CUSTOM_FONT_FILE).delete()
        cleanupPreviewFont()
        InstallResult.Success(postScriptName)
    }

    fun clearCustomFont(): Int {
        val code = runCatching { fontManager?.clearCustomFont() ?: RESULT_EXCEPTION }
            .onFailure { Log.e(TAG, "clearCustomFont failed", it) }
            .getOrDefault(RESULT_EXCEPTION)
        if (code == FontManager.RESULT_SUCCESS) {
            File(context.filesDir, CUSTOM_FONT_FILE).delete()
            File(context.cacheDir, CUSTOM_FONT_FILE).delete()
            cleanupPreviewFont()
        }
        return code
    }

    private fun systemFontFile(postScriptName: String): File? = runCatching {
        val config = fontManager?.fontConfig ?: return@runCatching null
        val named = (config.call("getNamedFamilyLists") as? List<*>).orEmpty()
            .flatMap { (it.call("getFamilies") as? List<*>).orEmpty() }
        val legacy = (config.call("getFontFamilies") as? List<*>).orEmpty()
        (named + legacy).asSequence()
            .flatMap { (it.call("getFontList") as? List<*>).orEmpty().asSequence() }
            .firstOrNull { it.call("getPostScriptName") == postScriptName }
            ?.call("getFile") as? File
    }.getOrNull()?.takeIf { it.isFile }

    private fun Any?.call(method: String): Any? =
        this?.javaClass?.getMethod(method)?.invoke(this)

    private fun copyUriToCache(uri: Uri, fileName: String): File? {
        val cacheFile = File(context.cacheDir, fileName)
        val tempFile = File(context.cacheDir, "$fileName.tmp")
        return try {
            tempFile.delete()
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
            pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).use { input ->
                    FileOutputStream(tempFile, false).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_FONT_BYTES) {
                                throw IllegalArgumentException("Font file exceeds size limit")
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
            }

            if (tempFile.length() <= 0L) {
                tempFile.delete()
                return null
            }
            if (cacheFile.exists() && !cacheFile.delete()) {
                throw IllegalStateException("Could not replace cached font")
            }
            if (!tempFile.renameTo(cacheFile)) {
                throw IllegalStateException("Could not install cached font")
            }
            cacheFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy URI to cache", e)
            tempFile.delete()
            null
        }
    }

    private fun copyFileToCache(source: File, fileName: String): File? {
        val cacheFile = File(context.cacheDir, fileName)
        val tempFile = File(context.cacheDir, "$fileName.tmp")
        return try {
            if (!source.isFile || source.length() <= 0L || source.length() > MAX_FONT_BYTES) {
                return null
            }
            source.copyTo(tempFile, overwrite = true)
            if (cacheFile.exists() && !cacheFile.delete()) {
                throw IllegalStateException("Could not replace cached font")
            }
            if (!tempFile.renameTo(cacheFile)) {
                throw IllegalStateException("Could not install cached font")
            }
            cacheFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to copy $source to cache", e)
            tempFile.delete()
            null
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun extractPostScriptName(fontFile: File): String? = runCatching {
        if (!fontFile.isFile || fontFile.length() <= 0L || fontFile.length() > MAX_FONT_BYTES) {
            return@runCatching null
        }
        FileInputStream(fontFile).use { fis ->
            val size = fis.channel.size()
            if (size <= 0L || size > MAX_FONT_BYTES) return@use null
            val buffer = fis.channel.map(FileChannel.MapMode.READ_ONLY, 0, size)
            FontFileUtil.getPostScriptName(buffer, 0)
        }
    }.onFailure {
        Log.e(TAG, "Failed to inspect font file", it)
    }.getOrNull()

    private fun cleanupPreviewFont() {
        try {
            val previewFile = File(context.cacheDir, TEMP_PREVIEW_FONT)
            if (previewFile.exists()) previewFile.delete()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cleanup preview font", e)
        }
    }
}
