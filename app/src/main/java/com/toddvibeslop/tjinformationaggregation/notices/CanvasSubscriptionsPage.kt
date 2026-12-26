package com.toddvibeslop.tjinformationaggregation.notices

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.scheme
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close

private fun allowedPage(uri: Uri): Boolean =
    uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
        uri.host in setOf(CanvasUrlPolicy.HOST, Uri.parse(TongjiSchoolConfig.LOGIN_ORIGIN).host)

@Composable
internal fun CanvasSubscriptionsPage(onClose: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf("打开日历或课程，点检查。") }
    var checking by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var finishedPage by remember { mutableIntStateOf(0) }
    val web = remember {
        WebView(context).apply {
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && !allowedPage(request.url)

                override fun onPageFinished(view: WebView, url: String) {
                    if (allowedPage(Uri.parse(url))) finishedPage++
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) status = "网页加载失败，请重新打开日历或课程"
                }

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    page++
                    checking = false
                    status = if (Uri.parse(url).host == CanvasUrlPolicy.HOST) "打开订阅入口后点检查"
                    else "请在同济统一身份认证页面登录"
                }
            }
            loadUrl("${CanvasUrlPolicy.ORIGIN}/calendar")
        }
    }
    LaunchedEffect(finishedPage) {
        if (finishedPage > 0) withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }
    }
    DisposableEffect(web) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }
    BackHandler { if (web.canGoBack()) web.goBack() else onClose() }
    LaunchedEffect(checking, page) {
        if (!checking) return@LaunchedEffect
        val generation = page
        web.evaluateJavascript(checkScript, null)
        repeat(25) {
            delay(400)
            if (page != generation || !checking) return@LaunchedEffect
            web.evaluateJavascript("document.documentElement.dataset.subscriptionResult || ''") { result ->
                if (generation == page && checking) {
                    val message = when (result.trim('"')) {
                        "rss" -> "公告 RSS 验证成功"
                        "calendar" -> "日历 iCal 验证成功"
                        "opened" -> "已打开外部源，请再点检查"
                        "missing" -> "当前页没有订阅链接，请先打开订阅入口"
                        "failed" -> "订阅请求失败或格式不匹配"
                        else -> null
                    }
                    if (message != null) {
                        status = message
                        checking = false
                    }
                }
            }
        }
        if (checking) {
            checking = false
            status = "检查超时，请重试"
        }
    }
    Column(Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HyperChip("关闭", icon = MiuixIcons.Close, click = onClose)
            Text("Canvas 订阅", Modifier.weight(1f), style = fonts.title3, color = scheme.onSurface)
            HyperChip("日历") { web.loadUrl("${CanvasUrlPolicy.ORIGIN}/calendar") }
            HyperChip("课程") { web.loadUrl("${CanvasUrlPolicy.ORIGIN}/courses") }
        }
        AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(status, Modifier.weight(1f), style = fonts.footnote1, color = scheme.onSurface)
            HyperChip("检查", enabled = !checking) {
                val uri = Uri.parse(web.url.orEmpty())
                if (allowedPage(uri) && uri.host == CanvasUrlPolicy.HOST &&
                    (uri.path == "/calendar" || uri.path == "/courses" || uri.path.orEmpty().startsWith("/courses/"))) {
                    checking = true
                    status = "正在检查"
                } else status = "请先打开日历或课程公告"
            }
        }
    }
}

// The subscription URL and response body stay inside the page. Only a format verdict crosses into Kotlin.
private val checkScript = """
    (() => {
        const result = document.documentElement.dataset;
        result.subscriptionResult = '';
        if (location.origin !== 'https://canvas.tongji.edu.cn') return;
        const links = Array.from(document.querySelectorAll('a[href], input[readonly], input[type=url], link[type="application/rss+xml"]'));
        const urls = links.map(node => node.href || node.value).filter(value => value && /^https:|^webcal:|^\//i.test(value));
        for (const value of urls) {
            const url = new URL(value.replace(/^webcal:/i, 'https:'), location.href);
            if (url.origin !== location.origin || url.username || url.password) continue;
            const rss = /\.rss$/i.test(url.pathname) || /\/feeds\/announcements\//i.test(url.pathname);
            if (!rss && !/\.ics$/i.test(url.pathname)) continue;
            if (location.pathname === "/calendar" && rss) continue;
            fetch(url, {redirect:'error', credentials:'same-origin', cache:'no-store'})
                .then(response => response.ok ? response.text() : '')
                .then(data => {
                    const valid = rss ? /<rss\b|<feed\b/i.test(data) : /^BEGIN:VCALENDAR/m.test(data);
                    result.subscriptionResult = valid ? (rss ? 'rss' : 'calendar') : 'failed';
                }).catch(() => { result.subscriptionResult = 'failed'; });
            return;
        }
        const control = Array.from(document.querySelectorAll('a, button, [role=button]')).find(node =>
            /^(外部源|外部订阅|外部馈送|External Feeds)$/i.test(node.textContent.trim()));
        if (control && !document.querySelector('[role=dialog]') && !result.openedFeeds) {
            result.openedFeeds = 'true';
            control.click();
            result.subscriptionResult = 'opened';
            return;
        }
        const pages = Array.from(document.links, a => new URL(a.href, location.href))
            .filter(url => url.origin === location.origin && !url.username && !url.password);
        const next = pages.find(url => /^\/courses\/\d+\/announcements\/?$/.test(url.pathname));
        const course = pages.find(url => /^\/courses\/\d+\/?$/.test(url.pathname));
        if (next && next.pathname !== location.pathname && !location.pathname.endsWith('/external_feeds')) {
            location.assign(next.href);
        } else if (location.pathname === '/courses' && course) {
            location.assign(course.pathname.replace(/\/$/, '') + '/announcements');
        } else {
            result.subscriptionResult = 'missing';
        }
    })()
""".trimIndent()
