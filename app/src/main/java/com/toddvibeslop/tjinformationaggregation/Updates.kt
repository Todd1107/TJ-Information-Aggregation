package com.toddvibeslop.tjinformationaggregation

import android.content.Context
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

private data class Release(val tag: String, val sha: String, val size: Long, val notes: String) {
    val url get() = "https://github.com/$project/releases/download/$tag/JuJi-$tag.apk"
}

private fun <T> fetch(url: String, consume: (java.io.InputStream) -> T): T {
    var target = URL(url)
    repeat(5) {
        check(target.protocol == "https" && target.host in setOf("api.github.com", "github.com",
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
    var best: Release? = null
    for (index in 0 until releases.length()) {
        val release = releases.getJSONObject(index)
        val tag = release.getString("tag_name")
        if (release.optBoolean("draft") || !newer(tag, best?.tag ?: current)) continue
        val assets = release.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name") != "JuJi-$tag.apk") continue
            val digest = asset.getString("digest")
            check(digest.matches(Regex("sha256:[a-f0-9]{64}")))
            best = Release(tag, digest.substringAfter(':'), asset.getLong("size"),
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

@Composable
internal fun UpdatePage(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = remember { installedVersion(context) }
    var release by remember { mutableStateOf<Release?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun checkNow() {
        busy = true
        status = "正在检查 GitHub 发布版本…"
        scope.launch {
            try {
                release = withContext(Dispatchers.IO) { checkUpdates(version) }
                status = if (release == null) "已是最新版本" else "发现新版本"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "无法检查更新，请稍后重试或打开发布页" }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { checkNow() }
    SecondaryScreen("检查更新", close) {
        SettingsSection("聚·济") {
            ActionCard("当前版本 · $version", status, "重新检查") { if (!busy) checkNow() }
            ActionCard("GitHub 发布页", "查看所有版本与更新记录") {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$project/releases"))) }
            }
        }
        release?.let { update ->
            Text(update.tag, style = fonts.title2, color = scheme.onSurface)
            Text(update.notes, style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            HyperChip("下载并安装 · ${update.size/1048576} MB", Modifier.fillMaxWidth(), ChipAction.Primary, enabled = !busy) {
                busy = true
                scope.launch {
                    try {
                        val apk = withContext(Dispatchers.IO) { download(context, update) { status = "下载中 · $it%" } }
                        if (!context.packageManager.canRequestPackageInstalls()) {
                            status = "校验通过。允许安装后请返回并再次点安装"
                            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                        } else {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            status = "已校验，请在系统中确认安装"
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { status = "下载、校验或安装失败，请重试或查看发布页" }
                    finally { busy = false }
                }
            }
        }
    }
}
