package com.toddvibeslop.tjinformationaggregation.school.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.view.View
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.toddvibeslop.tjinformationaggregation.ChipAction
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.scheme
import com.toddvibeslop.tjinformationaggregation.school.ImportState
import com.toddvibeslop.tjinformationaggregation.school.SchoolViewModel
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import com.toddvibeslop.tjinformationaggregation.school.model.ImportKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.Close
import kotlin.coroutines.resume

enum class WebPurpose(val kind: ImportKind?) {
    TIMETABLE(ImportKind.TIMETABLE),
    EXAM(ImportKind.EXAM),
    LOGIN(null),
}

private val readinessJson = Json { ignoreUnknownKeys = true }

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SchoolWebScreen(
    purpose: WebPurpose,
    viewModel: SchoolViewModel,
    onClose: () -> Unit,
    announcement: com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity? = null,
    site: com.toddvibeslop.tjinformationaggregation.CampusLink? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val initialUrl = site?.url ?: when (purpose) {
        WebPurpose.EXAM -> TongjiSchoolConfig.EXAM_URL
        WebPurpose.TIMETABLE -> TongjiSchoolConfig.TIMETABLE_URL
        WebPurpose.LOGIN -> TongjiSchoolConfig.LOGIN_URL
    }
    fun allowed(url: String): Boolean {
        if (site == null) return SchoolWebPolicy.isAllowedNavigation(url)
        val uri = Uri.parse(url)
        val host = uri.host.orEmpty()
        return uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
            (host == Uri.parse(initialUrl).host || host == "iam.tongji.edu.cn")
    }
    val one = initialUrl == com.toddvibeslop.tjinformationaggregation.notices.ONE_URL
    val expectedExtractionUrl = when (purpose.kind) {
        ImportKind.TIMETABLE -> TongjiSchoolConfig.TIMETABLE_URL
        ImportKind.EXAM -> TongjiSchoolConfig.EXAM_URL
        null -> null
    }
    val readinessScript = remember(purpose) {
        when (purpose.kind) {
            ImportKind.TIMETABLE -> readAsset(context, "timetable-ready.js")
            ImportKind.EXAM -> readAsset(context, "exam-ready.js")
            null -> null
        }
    }
    val extractionScript = remember(purpose) {
        when (purpose.kind) {
            ImportKind.TIMETABLE -> readAsset(context, "timetable.js")
            ImportKind.EXAM -> readAsset(context, "exam.js")
            null -> null
        }
    }

    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageGeneration by remember { mutableIntStateOf(0) }
    var retryGeneration by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在加载学校页面…") }
    var loadFailed by remember { mutableStateOf(false) }
    var extractionToken by remember { mutableStateOf<Long?>(null) }
    val importState by viewModel.importState.collectAsState()

    ProtectSchoolWindow()
    val webView = remember {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && blockNavigation(view, request.url.toString(), request.method == "GET")

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                    blockNavigation(view, url, true)

                private fun blockNavigation(view: WebView, url: String, isGet: Boolean): Boolean {
                    if (isGet) {
                        SchoolWebPolicy.upgradeSchoolRedirect(url)?.let {
                            view.loadUrl(it)
                            return true
                        }
                    }
                    if (allowed(url)) return false
                    ready = false
                    loadFailed = true
                    val destination = Uri.parse(url)
                    val host = destination.host.orEmpty()
                    val scheme = destination.scheme.orEmpty()
                    status = "已阻止页面跳转：${scheme.take(20)} ${host.take(80)}"
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    if (!allowed(url)) {
                        view.stopLoading()
                        loadFailed = true
                        ready = false
                        status = "已阻止离开学校白名单页面。"
                        return
                    }
                    loadFailed = false
                    currentUrl = SchoolWebPolicy.normalizedUrl(url)
                    ready = false
                    status = "正在加载学校页面…"
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (loadFailed || !allowed(url)) return
                    updateCurrentPage(url)
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    val differentPage = SchoolWebPolicy.normalizedUrl(url) != currentUrl
                    if (!loadFailed && differentPage && allowed(url)) {
                        updateCurrentPage(url)
                    }
                }

                private fun updateCurrentPage(url: String) {
                    currentUrl = SchoolWebPolicy.normalizedUrl(url)
                    ready = false
                    pageGeneration += 1
                    if (expectedExtractionUrl == null) {
                        status = "请在学校网页完成登录。"
                    } else if (currentUrl != expectedExtractionUrl) {
                        status = if (Uri.parse(currentUrl).host == Uri.parse(initialUrl).host) {
                            "已返回教务网站，请打开目标页面。"
                        } else "请先在学校网页完成认证。"
                    } else {
                        status = "页面已打开，正在检查数据是否完整…"
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        loadFailed = true
                        ready = false
                        status = "学校页面加载失败，请检查网络后重试。"
                    }
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    loadFailed = true
                    ready = false
                    status = "证书校验未通过，已停止加载。"
                }

            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean = false
            }
            loadUrl(initialUrl)
        }
    }

    fun close() {
        extractionToken?.let { viewModel.cancelExtraction(it) }
        extractionToken = null
        onClose()
    }

    var loginRetry by remember { mutableIntStateOf(0) }
    var oneResult by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(one, retryGeneration, currentUrl.startsWith("https://iam.tongji.edu.cn/")) {
        if (!one) return@LaunchedEffect
        oneResult = null
        val message = try {
            kotlinx.coroutines.withTimeout(45000) {
                com.toddvibeslop.tjinformationaggregation.notices.readOneAnnouncements(webView, announcement)
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            "请完成认证或重试"
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "公告读取失败，请检查页面后重试"
        }
        oneResult = message
        if (announcement == null && message.startsWith("已更新")) close()
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    BackHandler {
        if (webView.canGoBack()) webView.goBack() else close()
    }

    val automatic = if (site == null || one) SchoolAutoLogin(webView, loginRetry, currentUrl) else ""
    val atLogin = com.toddvibeslop.tjinformationaggregation.notices.isSchoolIdentityPage(currentUrl)

    LaunchedEffect(pageGeneration) {
        if (pageGeneration > 0 && !loadFailed) {
            withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }
        }
    }

    LaunchedEffect(expectedExtractionUrl, currentUrl, pageGeneration, retryGeneration, readinessScript, loadFailed) {
        if (loadFailed) return@LaunchedEffect
        val script = readinessScript ?: return@LaunchedEffect
        if (expectedExtractionUrl == null || currentUrl != expectedExtractionUrl) {
            ready = false
            return@LaunchedEffect
        }
        ready = false
        var emptyChecks = 0
        var attempts = 0
        var lastReason = ""
        while (attempts < 20 && isActive) {
            val raw = evaluateJavascript(webView, script)
            val obj = runCatching { readinessJson.parseToJsonElement(raw).jsonObject }.getOrNull()
            val isReady = obj?.get("ready")?.jsonPrimitive?.booleanOrNull == true
            val isEmpty = obj?.get("empty")?.jsonPrimitive?.booleanOrNull == true
            lastReason = obj?.get("reason")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (isReady) {
                SchoolLoginStore(context).signedIn()
                if (purpose.kind == ImportKind.EXAM && isEmpty) {
                    emptyChecks += 1
                    if (emptyChecks >= 6) {
                        ready = true
                        status = "页面已就绪（当前没有考试记录）。"
                        break
                    }
                    status = "正在等待考试数据加载…"
                } else {
                    ready = true
                    status = "页面已就绪，可点击下方按钮只读导入。"
                    break
                }
            } else {
                emptyChecks = 0
                status = lastReason.ifBlank { "页面数据尚未完整加载…" }
            }
            attempts += 1
            delay(500)
        }
        if (!ready && isActive) {
            status = "页面尚未就绪${if (lastReason.isNotBlank()) "：$lastReason" else ""}。可点击重试。"
        }
    }

    Column(Modifier.fillMaxSize().background(scheme.background).statusBarsPadding()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HyperChip("关闭", icon = MiuixIcons.Close, click = ::close)
            Column(Modifier.weight(1f)) {
                Text(
                    when (purpose) {
                        WebPurpose.TIMETABLE -> "导入课程"
                        WebPurpose.EXAM -> "导入考试"
                        WebPurpose.LOGIN -> site?.title ?: "学校登录"
                    },
                    color = scheme.onSurface, style = fonts.title3, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                val host = runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty()
                Text(host.ifBlank { "学校网页" }, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (webView.canGoBack()) {
                HyperChip("后退", icon = MiuixIcons.ChevronBackward, click = { webView.goBack() })
            }
        }
        if (atLogin && automatic.isNotEmpty() && !loadFailed) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(automatic, Modifier.weight(1f), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                if (automatic.startsWith("上次登录")) HyperChip("再次登录") {
                    loginRetry++
                    retryGeneration++
                }
            }
        } else if (one && !loadFailed) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(oneResult ?: "请完成登录，正在读取通知公告", Modifier.weight(1f), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                if (oneResult != null) HyperChip("重试") {
                    webView.loadUrl(initialUrl)
                    retryGeneration++
                }
            }
        }
        if (purpose.kind != null || loadFailed) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    status,
                    Modifier.weight(1f),
                    color = scheme.onSurfaceVariantSummary,
                    style = fonts.footnote1,
                )
                if (!loadFailed && pageGeneration > 0 && expectedExtractionUrl != null &&
                    currentUrl != expectedExtractionUrl && Uri.parse(currentUrl).host == Uri.parse(initialUrl).host
                ) {
                    HyperChip(if (purpose == WebPurpose.TIMETABLE) "打开课表页" else "打开考试页") {
                        webView.loadUrl(expectedExtractionUrl)
                    }
                }
                if (loadFailed || (!ready && pageGeneration > 0 && currentUrl == expectedExtractionUrl)) {
                    HyperChip("重试") {
                        if (loadFailed) webView.loadUrl(initialUrl) else retryGeneration += 1
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize()
                .then(if (purpose.kind == null) Modifier.navigationBarsPadding() else Modifier))
        }
        val importKind = purpose.kind
        if (importKind != null) {
            val busy = importState is ImportState.Reading ||
                importState is ImportState.Submitting ||
                importState is ImportState.Preview
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                val canImport = ready && !busy
                HyperChip(
                    label = if (importKind == ImportKind.TIMETABLE) "导入当前学期" else "导入有日期的考试",
                    enabled = canImport,
                    action = ChipAction.Primary,
                    click = {
                        if (!ready || busy) return@HyperChip
                        val script = extractionScript ?: return@HyperChip
                        if (SchoolWebPolicy.normalizedUrl(webView.url.orEmpty()) != expectedExtractionUrl) {
                            status = "页面已离开可导入的目标页面，请返回后重试。"
                            ready = false
                            return@HyperChip
                        }
                        val token = viewModel.beginExtraction(importKind) ?: return@HyperChip
                        extractionToken = token
                        webView.evaluateJavascript(script) { raw ->
                            if (extractionToken != token) return@evaluateJavascript
                            extractionToken = null
                            if (raw.isNullOrBlank() || raw == "null") {
                                viewModel.cancelExtraction(token)
                                status = "未取得网页数据，请稍后重试。"
                            } else {
                                viewModel.provideExtraction(token, importKind, raw)
                                onClose()
                            }
                        }
                    },
                )
            }
        }
    }
}

private fun readAsset(context: Context, name: String): String =
    context.assets.open("school/tongji/v1/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }

private suspend fun evaluateJavascript(view: WebView, script: String): String =
    suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { value ->
            if (continuation.isActive) continuation.resume(value ?: "null")
        }
    }
