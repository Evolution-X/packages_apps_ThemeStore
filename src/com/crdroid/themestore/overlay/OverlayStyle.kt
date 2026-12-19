/*
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.crdroid.themestore.overlay

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.android.internal.util.crdroid.ThemeUtils
import com.crdroid.themestore.R
import com.crdroid.themestore.ThemeStoreActivity
import com.crdroid.themestore.util.ThemesRepo
import java.io.File
import java.util.Collections
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class OverlayStyle(
    val id: String,
    val category: String,
    val catalog: String,
    val drawables: List<String>,
    @StringRes val currentLabel: Int,
    @StringRes val footer: Int,
)

abstract class OverlayStyleActivity : ThemeStoreActivity() {

    protected abstract val viewModelClass: Class<out OverlayStyleViewModel>

    private val viewModel by lazy { ViewModelProvider(this)[viewModelClass] }

    @Composable
    override fun Screen() {
        OverlayStyleContent(viewModel)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }
}

internal class OverlayCatalog(private val style: OverlayStyle) {

    private val dir = style.catalog + "/"

    class Entry(
        val id: String,
        val name: String,
        val packageName: String,
        val versionCode: Long,
        val file: String,
        val size: Long,
        val sha256: String,
    )

    fun fetch(): List<Entry> {
        val bytes = ThemesRepo.fetchBytes(dir + style.catalog + ".json", MAX_INDEX_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        if (json.optInt("version", 0) > SUPPORTED_VERSION) {
            Log.w(TAG, "Catalog version ${json.optInt("version")} is newer than this build")
        }
        val array = json.optJSONArray(style.catalog) ?: return emptyList()
        val seen = HashSet<String>()
        return (0 until array.length()).mapNotNull { i ->
            runCatching { parse(array.getJSONObject(i)) }
                .onFailure { Log.w(TAG, "Skipping catalog entry $i", it) }
                .getOrNull()
                ?.takeIf { seen.add(it.packageName) }
        }
    }

    private fun parse(o: JSONObject): Entry {
        val id = o.getString("id")
        val pkg = o.getString("package")
        val file = o.getString("file")
        val size = o.getLong("size")
        val sha256 = o.getString("sha256")
        require(ThemesRepo.SAFE_NAME.matches(id)) { "Bad id $id" }
        require(PACKAGE.matches(pkg)) { "Bad package $pkg" }
        require(ThemesRepo.isSafeName(file) && file.endsWith(".apk")) { "Bad file $file" }
        require(size in 1..MAX_APK_BYTES) { "Bad size $size" }
        require(ThemesRepo.SHA256.matches(sha256)) { "Bad sha256" }
        return Entry(
            id = id,
            name = o.optString("name").ifEmpty { id },
            packageName = pkg,
            versionCode = o.optLong("versionCode", 1L),
            file = file,
            size = size,
            sha256 = sha256.lowercase(),
        )
    }

    fun download(entry: Entry, target: File) =
        ThemesRepo.download(dir + entry.file, entry.size, entry.sha256, target)

    private companion object {
        const val TAG = "OverlayCatalog"
        const val SUPPORTED_VERSION = 1
        const val MAX_INDEX_BYTES = 256L * 1024L
        const val MAX_APK_BYTES = 4L * 1024L * 1024L
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}

internal class OverlayRepository(context: Context, private val style: OverlayStyle) {

    private val context = context.applicationContext
    private val catalog = OverlayCatalog(style)
    private val engineKeys = listOf(style.id, "statusbar_" + style.id, style.category)
    private val pm = this.context.packageManager
    private val themeUtils = ThemeUtils.getInstance(this.context)
    private val previewDir = File(this.context.cacheDir, style.id + "_previews")
    private val downloadDir = File(this.context.filesDir, style.id + "_downloads")

    fun fetchCatalog(): List<OverlayCatalog.Entry> = catalog.fetch()

    fun installed(): List<String> = themeUtils.getOverlayPackagesForCategory(style.category, TARGET)

    fun applied(): String {
        val themes = readThemeEngine()?.optJSONObject(CATEGORY_THEMES) ?: return TARGET
        return engineKeys.firstNotNullOfOrNull { key -> themes.optString(key).ifEmpty { null } }
            ?.takeIf { versionCode(it) != null } ?: TARGET
    }

    fun label(pkg: String): String {
        if (pkg == TARGET) return context.getString(R.string.generic_default)
        return runCatching {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        }.getOrDefault(pkg)
    }

    fun versionCode(pkg: String): Long? = runCatching {
        pm.getPackageInfo(pkg, 0).longVersionCode
    }.getOrNull()

    fun isRemovable(pkg: String): Boolean = pkg != TARGET && runCatching {
        pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
    }.getOrDefault(false)

    fun icons(pkg: String): List<ImageBitmap>? {
        val res = runCatching {
            if (pkg == TARGET) Resources.getSystem() else pm.getResourcesForApplication(pkg)
        }.getOrNull() ?: return null
        return render(res, pkg)
    }

    fun archiveIcons(apk: File): List<ImageBitmap>? = runCatching {
        val info = pm.getPackageArchiveInfo(apk.path, 0) ?: return null
        val app = info.applicationInfo ?: return null
        app.sourceDir = apk.path
        app.publicSourceDir = apk.path
        render(pm.getResourcesForApplication(app), info.packageName)
    }.getOrNull()

    fun previewApk(entry: OverlayCatalog.Entry): File = fetch(entry, previewDir)

    fun isDownloaded(entry: OverlayCatalog.Entry) = apkFile(downloadDir, entry).isComplete(entry)

    fun download(entry: OverlayCatalog.Entry): File {
        val target = apkFile(downloadDir, entry)
        if (target.isComplete(entry)) return target
        val cached = apkFile(previewDir, entry)
        if (!cached.isComplete(entry)) return fetch(entry, downloadDir)
        downloadDir.mkdirs()
        cached.copyTo(target, overwrite = true)
        return target
    }

    fun deleteDownload(entry: OverlayCatalog.Entry) {
        apkFile(downloadDir, entry).delete()
    }

    fun installSource(entry: OverlayCatalog.Entry): File =
        apkFile(downloadDir, entry).takeIf { it.isComplete(entry) } ?: fetch(entry, previewDir)

    fun deleteStaleApks(entries: List<OverlayCatalog.Entry>) {
        val keep = entries.map { it.sha256 + ".apk" }.toSet()
        listOf(previewDir, downloadDir).forEach { dir ->
            dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        }
    }

    private fun fetch(entry: OverlayCatalog.Entry, dir: File): File {
        val target = apkFile(dir, entry)
        if (target.isComplete(entry)) return target
        dir.mkdirs()
        catalog.download(entry, target)
        return target
    }

    private fun apkFile(dir: File, entry: OverlayCatalog.Entry) = File(dir, entry.sha256 + ".apk")

    private fun File.isComplete(entry: OverlayCatalog.Entry) = isFile && length() == entry.size

    suspend fun install(apk: File, pkg: String): Boolean {
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(pkg)
        val sessionId = runCatching { installer.createSession(params) }
            .onFailure { Log.e(TAG, "Can't create install session for $pkg", it) }
            .getOrNull() ?: return false
        val ok = awaitStatus(action("INSTALLED"), sessionId) { sender ->
            installer.openSession(sessionId).use { session ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                session.commit(sender)
            }
        }
        return ok && awaitOverlay(pkg)
    }

    suspend fun uninstall(pkg: String): Boolean =
        awaitStatus(action("UNINSTALLED"), pkg.hashCode()) { sender ->
            pm.packageInstaller.uninstall(pkg, sender)
        }

    fun apply(pkg: String): Boolean = try {
        themeUtils.setOverlayEnabled(style.category, pkg, TARGET)
        writeThemeEngine(pkg.takeIf { it != TARGET })
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to apply $pkg", e)
        false
    }

    private suspend fun awaitStatus(
        action: String,
        requestCode: Int,
        start: (IntentSender) -> Unit,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                    PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) return
                if (status != PackageInstaller.STATUS_SUCCESS) {
                    Log.w(TAG, "$action failed: $status " +
                        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                }
                runCatching { context.unregisterReceiver(this) }
                if (cont.isActive) cont.resume(status == PackageInstaller.STATUS_SUCCESS)
            }
        }
        context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
        try {
            val intent = Intent(action).setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            start(pending.intentSender)
        } catch (e: Exception) {
            Log.e(TAG, "$action failed to start", e)
            runCatching { context.unregisterReceiver(receiver) }
            if (cont.isActive) cont.resume(false)
        }
    }

    // OverlayManager learns about a new package a moment after the install finishes.
    private suspend fun awaitOverlay(pkg: String): Boolean {
        repeat(OVERLAY_WAIT_STEPS) {
            if (themeUtils.getOverlayInfos(style.category, TARGET).any { it.packageName == pkg }) {
                return true
            }
            delay(OVERLAY_WAIT_MS)
        }
        return false
    }

    // SystemUI draws these icons through the theme engine, which reads its choice from here.
    private fun readThemeEngine(): JSONObject? {
        val raw = Settings.Secure.getStringForUser(context.contentResolver, THEME_ENGINE_DATA,
            UserHandle.USER_CURRENT)
        if (raw.isNullOrBlank()) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun writeThemeEngine(pkg: String?) {
        val json = readThemeEngine() ?: JSONObject()
        val themes = json.optJSONObject(CATEGORY_THEMES) ?: JSONObject()
        engineKeys.forEach { themes.remove(it) }
        if (pkg != null) themes.put(style.id, pkg)
        val keys = themes.keys().asSequence().toList()
        val packages = keys.map { themes.optString(it) }.toSet()
        if (packages.size == 1) json.put("systemThemeIcons", packages.first())
        else json.remove("systemThemeIcons")
        json.put("systemThemeIconTargets", JSONArray(keys))
        json.put(CATEGORY_THEMES, themes)
        Settings.Secure.putStringForUser(context.contentResolver, THEME_ENGINE_DATA,
            json.toString(), UserHandle.USER_CURRENT)
    }

    private fun action(event: String) =
        "com.crdroid.themestore.${style.id.uppercase()}_$event"

    private fun render(res: Resources, pkg: String): List<ImageBitmap>? {
        val size = (ICON_DP * context.resources.displayMetrics.density).toInt()
        val theme = res.newTheme().apply { applyStyle(android.R.style.Theme_DeviceDefault, true) }
        return style.drawables.map { name ->
            val id = res.getIdentifier(name, "drawable", pkg)
            if (id == 0) return null
            val drawable = res.getDrawable(id, theme) ?: return null
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bitmap))
            bitmap.asImageBitmap()
        }
    }

    companion object {
        private const val TAG = "OverlayRepository"
        const val TARGET = "android"
        private const val THEME_ENGINE_DATA = "theme_engine_data"
        private const val CATEGORY_THEMES = "categoryThemes"
        private const val OVERLAY_WAIT_STEPS = 20
        private const val OVERLAY_WAIT_MS = 250L
        private const val ICON_DP = 48
    }
}

internal data class OverlayOption(
    val key: String,
    val label: String,
    val icons: List<ImageBitmap>?,
    val installed: Boolean,
    val removable: Boolean,
    val entry: OverlayCatalog.Entry?,
    val updatable: Boolean,
    val downloaded: Boolean,
)

internal sealed interface OverlayBusy {
    val key: String

    data class Applying(override val key: String) : OverlayBusy
    data class Installing(override val key: String) : OverlayBusy
    data class Downloading(override val key: String) : OverlayBusy
    data class Removing(override val key: String) : OverlayBusy
}

internal sealed interface OverlayDialog {
    data class Install(val option: OverlayOption) : OverlayDialog
    data class Remove(val option: OverlayOption) : OverlayDialog
}

abstract class OverlayStyleViewModel(
    application: Application,
    internal val style: OverlayStyle,
) : AndroidViewModel(application) {

    private val app: Context = application
    private val repo = OverlayRepository(application, style)
    private val previews = Collections.synchronizedMap(HashMap<String, List<ImageBitmap>?>())
    private var catalog: List<OverlayCatalog.Entry>? = null

    internal var applied by mutableStateOf(OverlayRepository.TARGET)
        private set
    internal var installed by mutableStateOf<List<OverlayOption>>(emptyList())
        private set
    internal var available by mutableStateOf<List<OverlayOption>>(emptyList())
        private set
    internal var loading by mutableStateOf(true)
        private set
    internal var catalogFailed by mutableStateOf(false)
        private set
    internal var busy by mutableStateOf<OverlayBusy?>(null)
        private set
    internal var dialog by mutableStateOf<OverlayDialog?>(null)
        private set

    internal val current: OverlayOption?
        get() = installed.firstOrNull { it.key == applied }

    fun refresh(reloadCatalog: Boolean = false) {
        viewModelScope.launch {
            rebuild()
            if (catalog == null || reloadCatalog) {
                loading = true
                val fetched = withContext(Dispatchers.IO) {
                    runCatching { repo.fetchCatalog() }
                        .onFailure { Log.w(TAG, "Catalog unavailable", it) }
                        .getOrNull()
                }
                catalogFailed = fetched == null
                if (fetched != null) {
                    catalog = fetched
                    withContext(Dispatchers.IO) { repo.deleteStaleApks(fetched) }
                }
                loading = false
                rebuild()
                loadPreviews()
            }
        }
    }

    private suspend fun rebuild() {
        val entries = catalog.orEmpty()
        val byPackage = entries.associateBy { it.packageName }
        val (current, list, online) = withContext(Dispatchers.IO) {
            val list = repo.installed().map { pkg ->
                val entry = byPackage[pkg]
                val version = repo.versionCode(pkg)
                OverlayOption(
                    key = pkg,
                    label = entry?.name ?: repo.label(pkg),
                    icons = previews.getOrPut(INSTALLED_PREFIX + pkg) { repo.icons(pkg) },
                    installed = true,
                    removable = repo.isRemovable(pkg),
                    entry = entry,
                    updatable = entry != null && version != null && version < entry.versionCode,
                    downloaded = false,
                )
            }
            val installedKeys = list.map { it.key }.toSet()
            val online = entries.filter { it.packageName !in installedKeys }.map { entry ->
                OverlayOption(
                    key = entry.packageName,
                    label = entry.name,
                    icons = previews[entry.packageName],
                    installed = false,
                    removable = false,
                    entry = entry,
                    updatable = false,
                    downloaded = repo.isDownloaded(entry),
                )
            }.sortedByDescending { it.downloaded }
            Triple(repo.applied(), list, online)
        }
        applied = current
        installed = list
        available = online
    }

    private fun loadPreviews() {
        val pending = available.filter { it.icons == null && it.key !in previews }
        if (pending.isEmpty()) return
        val gate = Semaphore(PREVIEW_PARALLELISM)
        pending.forEach { option ->
            viewModelScope.launch {
                val icons = gate.withPermit {
                    withContext(Dispatchers.IO) {
                        runCatching { repo.archiveIcons(repo.previewApk(option.entry!!)) }
                            .onFailure { Log.w(TAG, "Preview of ${option.key} unavailable", it) }
                            .getOrNull()
                    }
                }
                previews[option.key] = icons
                available = available.map { if (it.key == option.key) it.copy(icons = icons) else it }
            }
        }
    }

    internal fun onOptionClicked(option: OverlayOption) {
        if (busy != null || (option.key == applied && !option.updatable)) return
        if (option.installed) {
            install(option, apply = true)
        } else {
            dialog = OverlayDialog.Install(option)
        }
    }

    internal fun confirmRemove(option: OverlayOption) {
        if (busy == null && option.removable) dialog = OverlayDialog.Remove(option)
    }

    internal fun dismissDialog() {
        dialog = null
    }

    internal fun install(option: OverlayOption, apply: Boolean) {
        dialog = null
        if (busy != null) return
        busy = if (apply) OverlayBusy.Applying(option.key) else OverlayBusy.Installing(option.key)
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) { installOption(option, apply) }
            if (error != null) Toast.makeText(app, error, Toast.LENGTH_SHORT).show()
            previews.remove(INSTALLED_PREFIX + option.key)
            busy = null
            rebuild()
        }
    }

    private suspend fun installOption(option: OverlayOption, apply: Boolean): Int? {
        val entry = option.entry
        if (entry != null && (!option.installed || option.updatable)) {
            val apk = runCatching { repo.installSource(entry) }
                .onFailure { Log.w(TAG, "Download of ${entry.file} failed", it) }
                .getOrNull() ?: return R.string.themestore_download_failed
            if (!repo.install(apk, entry.packageName)) return R.string.themestore_install_failed
            repo.deleteDownload(entry)
        }
        if (!apply) return null
        return if (repo.apply(option.key)) null else R.string.themestore_apply_failed
    }

    internal fun download(option: OverlayOption) {
        val entry = option.entry ?: return
        dialog = null
        if (busy != null) return
        busy = OverlayBusy.Downloading(option.key)
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { repo.download(entry) }
                    .onFailure { Log.w(TAG, "Download of ${entry.file} failed", it) }
                    .isSuccess
            }
            if (ok) {
                Toast.makeText(app, app.getString(R.string.themestore_download_done,
                    option.label), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(app, R.string.themestore_download_failed,
                    Toast.LENGTH_SHORT).show()
            }
            busy = null
            rebuild()
        }
    }

    internal fun deleteDownload(option: OverlayOption) {
        val entry = option.entry ?: return
        dialog = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteDownload(entry) }
            Toast.makeText(app, app.getString(R.string.themestore_download_deleted,
                option.label), Toast.LENGTH_SHORT).show()
            rebuild()
        }
    }

    internal fun remove(option: OverlayOption) {
        dialog = null
        if (busy != null) return
        busy = OverlayBusy.Removing(option.key)
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (option.key == repo.applied()) repo.apply(OverlayRepository.TARGET)
                repo.uninstall(option.key)
            }
            if (!ok) {
                Toast.makeText(app, R.string.themestore_remove_failed, Toast.LENGTH_SHORT)
                    .show()
            }
            previews.remove(INSTALLED_PREFIX + option.key)
            busy = null
            rebuild()
        }
    }

    private companion object {
        const val TAG = "OverlayStyleViewModel"
        const val INSTALLED_PREFIX = "installed:"
        const val PREVIEW_PARALLELISM = 4
    }
}
