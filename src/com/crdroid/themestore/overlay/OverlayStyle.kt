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
import android.content.pm.PackageManager
import android.content.res.Resources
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
import com.android.internal.util.evolution.ThemeUtils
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

class OverlayPart(val category: String, val target: String)

class OverlayStyle(
    val id: String,
    val catalog: String,
    val parts: List<OverlayPart>,
    val preview: OverlayPreview,
    val themeEngine: Boolean,
    @StringRes val currentLabel: Int,
    @StringRes val footer: Int,
    // Large overlays are only fetched for a preview once the user downloads them; until then
    // the catalog may list a preview image.
    val fetchPreviews: Boolean = true,
    // Runs after one of the overlays, not the default, has been applied.
    val onApplied: (Context) -> Unit = {},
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

    class Apk(
        val packageName: String,
        val category: String,
        val target: String,
        val versionCode: Long,
        val file: String,
        val size: Long,
        val sha256: String,
    )

    class Image(val file: String, val size: Long, val sha256: String)

    class Entry(val id: String, val name: String, val apks: List<Apk>, val preview: Image?) {
        val packageName get() = apks.first().packageName
        val size get() = apks.sumOf { it.size }
    }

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
                ?.takeIf { entry -> entry.apks.all { seen.add(it.packageName) } }
        }
    }

    private fun parse(o: JSONObject): Entry {
        val id = o.getString("id")
        require(ThemesRepo.SAFE_NAME.matches(id)) { "Bad id $id" }
        val overlays = o.optJSONArray("overlays")
        val apks = if (overlays == null) {
            listOf(parseApk(o, style.parts.first()))
        } else {
            (0 until overlays.length()).map { i ->
                val a = overlays.getJSONObject(i)
                val category = a.getString("category")
                val part = style.parts.firstOrNull { it.category == category }
                requireNotNull(part) { "Bad category $category" }
                require(a.optString("target", part.target) == part.target) { "Bad target" }
                parseApk(a, part)
            }
        }
        require(apks.distinctBy { it.category }.size == apks.size) { "Duplicate category" }
        val order = style.parts.map { it.category }
        val sorted = apks.sortedBy { order.indexOf(it.category) }
        require(sorted.firstOrNull()?.category == order.first()) { "No main overlay" }
        val prefix = sorted.first().packageName.substringBeforeLast('.')
        require(sorted.all { it.packageName.substringBeforeLast('.') == prefix }) {
            "Overlays of $id don't share a package prefix"
        }
        return Entry(id = id, name = o.optString("name").ifEmpty { id }, apks = sorted,
            preview = o.optJSONObject("preview")?.let(::parseImage))
    }

    private fun parseImage(o: JSONObject): Image {
        val file = o.getString("file")
        val size = o.getLong("size")
        val sha256 = o.getString("sha256")
        require(ThemesRepo.isSafeName(file) && file.endsWith(".webp")) { "Bad preview $file" }
        require(size in 1..MAX_PREVIEW_BYTES) { "Bad preview size $size" }
        require(ThemesRepo.SHA256.matches(sha256)) { "Bad preview sha256" }
        return Image(file, size, sha256.lowercase())
    }

    private fun parseApk(o: JSONObject, part: OverlayPart): Apk {
        val pkg = o.getString("package")
        val file = o.getString("file")
        val size = o.getLong("size")
        val sha256 = o.getString("sha256")
        require(PACKAGE.matches(pkg)) { "Bad package $pkg" }
        require(ThemesRepo.isSafeName(file) && file.endsWith(".apk")) { "Bad file $file" }
        require(size in 1..MAX_APK_BYTES) { "Bad size $size" }
        require(ThemesRepo.SHA256.matches(sha256)) { "Bad sha256" }
        return Apk(
            packageName = pkg,
            category = part.category,
            target = part.target,
            versionCode = o.optLong("versionCode", 1L),
            file = file,
            size = size,
            sha256 = sha256.lowercase(),
        )
    }

    fun download(apk: Apk, target: File) =
        ThemesRepo.download(dir + apk.file, apk.size, apk.sha256, target)

    fun download(image: Image, target: File) =
        ThemesRepo.download(dir + image.file, image.size, image.sha256, target)

    private companion object {
        const val TAG = "OverlayCatalog"
        const val SUPPORTED_VERSION = 1
        const val MAX_INDEX_BYTES = 256L * 1024L
        const val MAX_APK_BYTES = 16L * 1024L * 1024L
        const val MAX_PREVIEW_BYTES = 512L * 1024L
        val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}

internal class OverlayRepository(context: Context, private val style: OverlayStyle) {

    private val context = context.applicationContext
    private val catalog = OverlayCatalog(style)
    private val main = style.parts.first()
    val defaultKey: String = main.target
    private val engineKeys = style.parts.map { it.category } +
        if (style.themeEngine) listOf(style.id, "statusbar_" + style.id) else emptyList()
    private val pm = this.context.packageManager
    private val themeUtils = ThemeUtils.getInstance(this.context)
    private val previewDir = File(this.context.cacheDir, style.id + "_previews")
    private val downloadDir = File(this.context.filesDir, style.id + "_downloads")

    // The target as shipped, without any enabled overlay.
    private val baseResources: Resources by lazy {
        if (main.target == TARGET_ANDROID) {
            Resources.getSystem()
        } else {
            val info = pm.getApplicationInfo(main.target, 0)
            info.overlayPaths = null
            info.resourceDirs = null
            pm.getResourcesForApplication(info)
        }
    }

    fun fetchCatalog(): List<OverlayCatalog.Entry> = catalog.fetch()

    fun installed(): List<String> =
        themeUtils.getOverlayPackagesForCategory(main.category, main.target)
            .filter { versionCode(it) != null }

    fun applied(): String {
        if (!style.themeEngine) {
            return themeUtils.getOverlayInfos(main.category, main.target)
                .firstOrNull { it.isEnabled }?.packageName ?: defaultKey
        }
        val themes = readThemeEngine()?.optJSONObject(CATEGORY_THEMES) ?: return defaultKey
        return engineKeys.firstNotNullOfOrNull { key -> themes.optString(key).ifEmpty { null } }
            ?.takeIf { versionCode(it) != null } ?: defaultKey
    }

    // Parts of one pack share the package name up to its last segment.
    private fun packageFor(part: OverlayPart, key: String): String? {
        if (key == defaultKey) return null
        if (part === main) return key
        val prefix = key.substringBeforeLast('.')
        return themeUtils.getOverlayInfos(part.category, part.target)
            .firstOrNull { it.packageName.substringBeforeLast('.') == prefix }?.packageName
    }

    private fun packagesFor(key: String) = style.parts.mapNotNull { packageFor(it, key) }

    fun label(pkg: String): String {
        if (pkg == defaultKey) return context.getString(R.string.generic_default)
        return runCatching {
            pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
        }.getOrDefault(pkg)
    }

    fun versionCode(pkg: String): Long? = runCatching {
        pm.getPackageInfo(pkg, 0).longVersionCode
    }.getOrNull()

    fun isOutdated(entry: OverlayCatalog.Entry): Boolean = entry.apks.any { apk ->
        (versionCode(apk.packageName) ?: -1L) < apk.versionCode
    }

    fun isRemovable(key: String): Boolean = key != defaultKey && packagesFor(key).all { pkg ->
        runCatching {
            pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
        }.getOrDefault(false)
    }

    fun icons(key: String): List<ImageBitmap>? {
        val res = runCatching {
            if (key == defaultKey) baseResources else pm.getResourcesForApplication(key)
        }.getOrNull() ?: return null
        return runCatching { render(source(res, key)) }.getOrNull()
    }

    fun archiveIcons(apk: File): List<ImageBitmap>? = runCatching {
        archiveSource(apk)?.let(::render)
    }.getOrNull()

    fun imageIcons(entry: OverlayCatalog.Entry): List<ImageBitmap>? {
        val image = entry.preview ?: return null
        val file = File(previewDir, image.sha256 + ".webp")
        if (!(file.isFile && file.length() == image.size)) {
            previewDir.mkdirs()
            catalog.download(image, file)
        }
        val bitmap = decodeSampled(file, previewSize()) ?: return null
        return style.preview.still(bitmap, previewSize())?.map { it.asImageBitmap() }
    }

    fun animation(option: OverlayOption): PreviewAnimation? = runCatching {
        val source = if (option.key == defaultKey) {
            source(baseResources, defaultKey)
        } else if (option.installed) {
            source(pm.getResourcesForApplication(option.key), option.key)
        } else {
            option.entry?.let { previewApk(it, fetch = false) }?.let(::archiveSource)
        }
        source?.let(style.preview::animation)
    }.getOrNull()

    private fun archiveSource(apk: File): PreviewSource? {
        val info = pm.getPackageArchiveInfo(apk.path, 0) ?: return null
        val app = info.applicationInfo ?: return null
        app.sourceDir = apk.path
        app.publicSourceDir = apk.path
        return source(pm.getResourcesForApplication(app), info.packageName)
    }

    private fun source(res: Resources, pkg: String) =
        PreviewSource(res, pkg, baseResources, main.target)

    fun previewApk(entry: OverlayCatalog.Entry, fetch: Boolean): File? {
        val apk = entry.apks.first()
        listOf(downloadDir, previewDir).map { apkFile(it, apk) }
            .firstOrNull { it.isComplete(apk) }?.let { return it }
        return if (fetch) fetch(apk, previewDir) else null
    }

    fun isDownloaded(entry: OverlayCatalog.Entry) =
        entry.apks.all { apkFile(downloadDir, it).isComplete(it) }

    fun download(entry: OverlayCatalog.Entry) {
        entry.apks.forEach { apk ->
            val target = apkFile(downloadDir, apk)
            if (target.isComplete(apk)) return@forEach
            val cached = apkFile(previewDir, apk)
            if (cached.isComplete(apk)) {
                downloadDir.mkdirs()
                cached.copyTo(target, overwrite = true)
            } else {
                fetch(apk, downloadDir)
            }
        }
    }

    fun deleteDownload(entry: OverlayCatalog.Entry) {
        entry.apks.forEach { apkFile(downloadDir, it).delete() }
    }

    fun installSources(entry: OverlayCatalog.Entry): List<Pair<OverlayCatalog.Apk, File>> =
        entry.apks.map { apk ->
            apk to (apkFile(downloadDir, apk).takeIf { it.isComplete(apk) }
                ?: fetch(apk, previewDir))
        }

    fun deleteStaleApks(entries: List<OverlayCatalog.Entry>) {
        val keep = entries.flatMap { it.apks }.map { it.sha256 + ".apk" }.toSet() +
            entries.mapNotNull { it.preview?.sha256?.plus(".webp") }
        listOf(previewDir, downloadDir).forEach { dir ->
            dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        }
    }

    private fun fetch(apk: OverlayCatalog.Apk, dir: File): File {
        val target = apkFile(dir, apk)
        if (target.isComplete(apk)) return target
        dir.mkdirs()
        catalog.download(apk, target)
        return target
    }

    private fun apkFile(dir: File, apk: OverlayCatalog.Apk) = File(dir, apk.sha256 + ".apk")

    private fun File.isComplete(apk: OverlayCatalog.Apk) = isFile && length() == apk.size

    suspend fun install(sources: List<Pair<OverlayCatalog.Apk, File>>): Boolean =
        sources.all { (info, file) -> install(file, info) }

    private suspend fun install(apk: File, info: OverlayCatalog.Apk): Boolean {
        val pkg = info.packageName
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(pkg)
        params.installFlags = params.installFlags or PackageManager.INSTALL_DISABLE_VERIFICATION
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
        return ok && awaitOverlay(info)
    }

    suspend fun uninstall(key: String): Boolean {
        val parts = style.parts.mapNotNull { part -> packageFor(part, key)?.let { part to it } }
        return parts.all { (part, pkg) ->
            val ok = awaitStatus(action("UNINSTALLED"), pkg.hashCode()) { sender ->
                pm.packageInstaller.uninstall(pkg, sender)
            }
            if (ok) awaitOverlayGone(part, pkg)
            ok
        }
    }

    fun apply(key: String): Boolean = try {
        style.parts.forEach { part ->
            themeUtils.setOverlayEnabled(part.category, packageFor(part, key) ?: part.target,
                part.target)
        }
        writeThemeEngine(key.takeIf { style.themeEngine && it != defaultKey })
        if (key != defaultKey) style.onApplied(context)
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to apply $key", e)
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
    private suspend fun awaitOverlay(apk: OverlayCatalog.Apk): Boolean {
        repeat(OVERLAY_WAIT_STEPS) {
            val infos = themeUtils.getOverlayInfos(apk.category, apk.target)
            if (infos.any { it.packageName == apk.packageName }) return true
            delay(OVERLAY_WAIT_MS)
        }
        return false
    }

    private suspend fun awaitOverlayGone(part: OverlayPart, pkg: String) {
        repeat(OVERLAY_WAIT_STEPS) {
            val infos = themeUtils.getOverlayInfos(part.category, part.target)
            if (infos.none { it.packageName == pkg }) return
            delay(OVERLAY_WAIT_MS)
        }
    }

    // SystemUI draws signal and Wi-Fi icons through the theme engine, which reads its choice
    // from here. AxThemeStore also records other overlays there; stale entries are dropped.
    private fun readThemeEngine(): JSONObject? {
        val raw = Settings.Secure.getStringForUser(context.contentResolver, THEME_ENGINE_DATA,
            UserHandle.USER_CURRENT)
        if (raw.isNullOrBlank()) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun writeThemeEngine(pkg: String?) {
        val json = readThemeEngine() ?: if (pkg == null) return else JSONObject()
        val themes = json.optJSONObject(CATEGORY_THEMES) ?: JSONObject()
        val stale = engineKeys.filter { themes.has(it) }
        if (stale.isEmpty() && pkg == null) return
        stale.forEach { themes.remove(it) }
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

    private fun render(source: PreviewSource): List<ImageBitmap>? =
        style.preview.render(source, previewSize())?.map { it.asImageBitmap() }

    private fun previewSize() =
        (ICON_DP * style.preview.scale * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "OverlayRepository"
        private const val TARGET_ANDROID = "android"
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

    internal var applied by mutableStateOf(repo.defaultKey)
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
                OverlayOption(
                    key = pkg,
                    label = entry?.name ?: repo.label(pkg),
                    icons = previews.getOrPut(INSTALLED_PREFIX + pkg) { repo.icons(pkg) },
                    installed = true,
                    removable = repo.isRemovable(pkg),
                    entry = entry,
                    updatable = entry != null && repo.isOutdated(entry),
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
        val pending = available.filter {
            it.icons == null && it.key !in previews &&
                (style.fetchPreviews || it.downloaded || it.entry?.preview != null)
        }
        if (pending.isEmpty()) return
        val gate = Semaphore(PREVIEW_PARALLELISM)
        pending.forEach { option ->
            viewModelScope.launch {
                val icons = gate.withPermit {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val entry = option.entry!!
                            val fetch = style.fetchPreviews && entry.preview == null
                            repo.previewApk(entry, fetch)?.let(repo::archiveIcons)
                                ?: repo.imageIcons(entry)
                        }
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
            val sources = runCatching { repo.installSources(entry) }
                .onFailure { Log.w(TAG, "Download of ${entry.id} failed", it) }
                .getOrNull() ?: return R.string.themestore_download_failed
            if (!repo.install(sources)) return R.string.themestore_install_failed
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
                    .onFailure { Log.w(TAG, "Download of ${entry.id} failed", it) }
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
            loadPreviews()
        }
    }

    // Plays installed or downloaded animations.
    internal fun player(option: OverlayOption?): (suspend () -> PreviewAnimation?)? {
        if (option == null || !style.preview.animates) return null
        if (option.key == repo.defaultKey && !style.preview.animatesTarget) return null
        if (!option.installed && !option.downloaded) return null
        return { withContext(Dispatchers.IO) { repo.animation(option) } }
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
                if (option.key == repo.applied()) repo.apply(repo.defaultKey)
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
