package com.toddvibeslop.tjinformationaggregation

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import top.yukonga.miuix.kmp.extra.SuperSwitch
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import top.yukonga.miuix.kmp.basic.Text
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val project = "Todd1107/TJ-Information-Aggregation"
private const val maxBytes = 160L * 1024 * 1024
private const val certificate = "4906a73275d278221ff26b627d1cf430469820ce70f8a17198b4eebeab490299"

internal fun installedVersion(context: Context) =
    requireNotNull(context.packageManager.getPackageInfo(context.packageName, 0).versionName)

internal fun versionParts(tag: String): List<Int>? {
    if (!tag.matches(Regex("alpha-[0-9]{1,6}[.][0-9]{1,6}[.][0-9]{1,6}"))) return null
    return tag.removePrefix("alpha-").split('.').map { it.toInt() }
}

internal fun newer(tag: String, current: String): Boolean {
    val parts = versionParts(tag) ?: return false
    val old = versionParts(current) ?: return false
    return parts.indices.firstOrNull { parts[it] != old[it] }?.let { parts[it] > old[it] } ?: false
}

internal data class Release(val tag: String, val sha: String, val size: Long, val notes: String) {
    val url get() = "https://github.com/$project/releases/download/$tag/JuJi-$tag.apk"
}

private fun <T> fetch(url: String, consume: (java.io.InputStream) -> T): T {
    var target = URL(url)
    repeat(5) {
        check(target.protocol == "https" && target.userInfo == null && target.port in listOf(-1, 443) &&
            target.host in setOf("api.github.com", "github.com",
            "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
        val http = target.openConnection() as HttpsURLConnection
        try {
            http.instanceFollowRedirects = false
            http.connectTimeout = 12000
            http.readTimeout = 30000
            http.setRequestProperty("User-Agent", "JuJi-Android")
            when (http.responseCode) {
                200 -> return http.inputStream.use(consume)
                301, 302, 303, 307, 308 -> target = URL(target, http.getHeaderField("Location"))
                else -> error("HTTP")
            }
        } finally { http.disconnect() }
    }
    error("Redirect")
}

private fun checkUpdates(current: String): Release? {
    val releases = fetch("https://api.github.com/repos/$project/releases?per_page=20") {
        JSONArray(it.bufferedReader().readText())
    }
    return selectUpdate(current, releases)
}

internal fun selectUpdate(current: String, releases: JSONArray): Release? {
    var best: Release? = null
    for (index in 0 until releases.length()) {
        val release = releases.optJSONObject(index) ?: continue
        val tag = release.optString("tag_name")
        if (release.optBoolean("draft") || !newer(tag, best?.tag ?: current)) continue
        val assets = release.optJSONArray("assets") ?: continue
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name") != "JuJi-$tag.apk") continue
            val digest = asset.optString("digest")
            val size = asset.optLong("size")
            if (!digest.matches(Regex("sha256:[a-f0-9]{64}")) || size !in 1..maxBytes) continue
            best = Release(tag, digest.substringAfter(':'), size,
                release.optString("body").substringBefore("APK SHA-256").trim().take(1200))
        }
    }
    return best
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

private fun verify(context: Context, release: Release, apk: File) {
    check(apk.length() == release.size && release.size in 1..maxBytes)
    val digest = MessageDigest.getInstance("SHA-256")
    apk.inputStream().use { input ->
        val bytes = ByteArray(65536)
        while (true) {
            val n = input.read(bytes)
            if (n < 0) break
            digest.update(bytes, 0, n)
        }
    }
    check(digest.digest().hex() == release.sha)
    val pm = context.packageManager
    val info = requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES))
    check(info.packageName == context.packageName && info.versionName == release.tag)
    check(info.longVersionCode > pm.getPackageInfo(context.packageName, 0).longVersionCode)
    val signer = requireNotNull(info.signingInfo).apkContentsSigners.single()
    check(digest.digest(signer.toByteArray()).hex() == certificate)
}

private suspend fun download(context: Context, release: Release, progress: (Int) -> Unit): File {
    val dir = File(context.cacheDir, "updates").apply { mkdirs() }
    val file = File(dir, "${release.tag}.apk")
    if (file.exists() && runCatching { verify(context, release, file) }.isSuccess) return file
    check(release.size in 1..maxBytes)
    val part = File.createTempFile("juji", ".apk", dir)
    val job = currentCoroutineContext()
    try {
        fetch(release.url) { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(65536)
                var total = 0L
                while (true) {
                    job.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    check(total <= release.size)
                    out.write(buf, 0, n)
                    progress((total * 100 / release.size).toInt())
                }
            }
        }
        verify(context, release, part)
        check(part.renameTo(file))
        return file
    } finally { part.delete() }
}

private const val hourMs = 3_600_000L

internal fun updateDue(now: Long, last: Long, failed: Boolean): Boolean =
    last <= 0 || now < last || now - last >= if (failed) hourMs else 24 * hourMs

// One activity-scoped check for both the foreground trigger and the manual update page.
internal class UpdateMonitor(app: Application) : AndroidViewModel(app) {
    private val prefs by lazy { app.getSharedPreferences("github_updates", Context.MODE_PRIVATE) }
    val version = installedVersion(app)
    var automatic by mutableStateOf(true)
        private set
    var checking by mutableStateOf(false)
        private set
    var release by mutableStateOf<Release?>(null)
        private set
    var available by mutableStateOf<String?>(null)
        private set
    var unread by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    private var lastSuccess = 0L

    init {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { prefs.getString("latest", null) }
            automatic = prefs.getBoolean("automatic", true)
            if (lastSuccess == 0L) showTag(saved)
        }
    }

    private fun showTag(tag: String?) {
        available = tag?.takeIf { newer(it, version) }
        unread = automatic && available != null && available != prefs.getString("seen", null)
    }

    fun toggleAutoCheck(value: Boolean) {
        automatic = value
        prefs.edit().putBoolean("automatic", value).apply()
        showTag(available)
    }

    fun seen(tag: String) {
        prefs.edit().putString("seen", tag).apply()
        unread = false
    }

    fun check(manual: Boolean, force: Boolean = false) {
        if (checking) return
        val now = System.currentTimeMillis()
        if (!manual && (!automatic || !updateDue(now, prefs.getLong("checked", 0L),
                prefs.getBoolean("failed", false)))) return
        if (manual && !force && !error && now - lastSuccess in 0L..60_000L) return
        checking = true
        error = false
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { checkUpdates(version) }
                lastSuccess = System.currentTimeMillis()
                prefs.edit().putLong("checked", lastSuccess).putBoolean("failed", false)
                    .putString("latest", latest?.tag).apply()
                release = latest
                showTag(latest?.tag)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
                prefs.edit().putLong("checked", System.currentTimeMillis()).putBoolean("failed", true).apply()
            } finally {
                checking = false
            }
        }
    }
}

@Composable
internal fun AutoCheckUpdates() {
    val monitor: UpdateMonitor = viewModel()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, monitor) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(4_000)
            monitor.check(manual = false)
        }
    }
}

@Composable
internal fun UpdatePage(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val monitor: UpdateMonitor = viewModel()
    val release = monitor.release
    var progress by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val busy = downloading || monitor.checking
    val status = progress ?: when {
        monitor.checking -> "正在检查…"
        monitor.error -> "检查失败，点此重试"
        release != null -> "发现新版本"
        else -> "已是最新版本"
    }
    LaunchedEffect(Unit) { monitor.check(manual = true) }
    LaunchedEffect(release) { release?.let { monitor.seen(it.tag) } }
    SecondaryScreen("检查更新", close) {
        SettingsSection("聚·济") {
            ActionCard("当前版本 · ${monitor.version}", status, "重新检查") {
                if (!busy) {
                    progress = null
                    monitor.check(manual = true, force = true)
                }
            }
            SuperSwitch(monitor.automatic, monitor::toggleAutoCheck, "自动检查更新", summary = "打开应用时检查，每天一次")
            ActionCard("GitHub 发布页", "") {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$project/releases"))) }
            }
        }
        release?.let { update ->
            Text(update.tag, style = fonts.title2, color = scheme.onSurface)
            Text(update.notes, style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            HyperChip("下载并安装 · ${update.size/1048576} MB", Modifier.fillMaxWidth(), ChipAction.Primary, enabled = !busy) {
                downloading = true
                scope.launch {
                    try {
                        val apk = withContext(Dispatchers.IO) { download(context, update) { progress = "下载中 · $it%" } }
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            progress = "校验通过。允许安装后请返回并再次点安装"
                            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                        } else {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            progress = "已校验，请在系统中确认安装"
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { progress = "下载、校验或安装失败，请重试或查看发布页" }
                    finally { downloading = false }
                }
            }
        }
    }
}
