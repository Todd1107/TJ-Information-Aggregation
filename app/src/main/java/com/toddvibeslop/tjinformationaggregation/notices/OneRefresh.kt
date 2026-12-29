package com.toddvibeslop.tjinformationaggregation.notices

import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.alpha
import com.toddvibeslop.tjinformationaggregation.school.web.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import top.yukonga.miuix.kmp.basic.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.toddvibeslop.tjinformationaggregation.*
import kotlinx.coroutines.*

private fun connectivity(manager: ConnectivityManager) = callbackFlow {
    fun report() {
        val caps = manager.getNetworkCapabilities(manager.activeNetwork)
        trySend(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
    }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = report()
        override fun onLost(network: Network) = report()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = report()
    }
    manager.registerDefaultNetworkCallback(callback)
    report()
    awaitClose { manager.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()

internal class OneStatus {
    var retryOnReconnect = false
    var waiting by mutableStateOf(false)
    var present by mutableStateOf(false)
    val needsUser get() = waiting || status in setOf(SMS_REQUIRED, CAPTCHA_REQUIRED, MANUAL_REQUIRED,
        "需要登录", "登录未通过，请检查账号或密码", "学校账号已变化，请重新刷新")
    fun finish() {
        present = false
        waiting = false
        refresh = false
    }
    var online = false
    var status by mutableStateOf("")
    var refresh by mutableStateOf(false)
    var last by mutableLongStateOf(0L)
}

@Composable
internal fun OneRefresh(actions: NoticeActions) {
    val context = LocalContext.current
    val prefs = onePrefs(context)
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val state = actions.oneStatus

    LaunchedEffect(state.status, state.last) {
        if (state.status.isNotEmpty() || !state.refresh) prefs.edit().putString("health", state.status).apply()
    }
    val visible = lifecycle == Lifecycle.State.RESUMED && actions.visible
    LaunchedEffect(visible, actions.channel) {
        if (!visible || actions.channel != null) return@LaunchedEffect
        val manager = context.getSystemService(ConnectivityManager::class.java)
        var offline = false
        connectivity(manager).collect { online ->
            state.online = online
            val now = System.currentTimeMillis()
            val due = prefs.contains("account") && now - maxOf(state.last, prefs.getLong("attempt", 0L)) >= 1800000L
            if (!online) {
                offline = true
                if ((state.refresh || due) && !state.needsUser) {
                    state.retryOnReconnect = true
                    state.status = "等待网络连接"
                    state.finish()
                }
            } else {
                val retry = offline && state.retryOnReconnect && prefs.contains("account")
                val resumed = due && !state.waiting && state.status in
                    setOf("需要登录", MANUAL_REQUIRED, SMS_REQUIRED, CAPTCHA_REQUIRED) &&
                    SchoolLoginStore(context).let { it.exists() && !it.paused() }
                if ((due || retry) && (!state.needsUser || resumed) && !state.refresh) state.refresh = true
                offline = false
            }
        }
    }
    // Foreground only. Keep an already visible challenge alive when switching to the SMS app.
    LaunchedEffect(visible, state.present) {
        if (!visible && !state.present) state.finish()
    }
    if (!state.refresh || (!visible && !state.present)) return
    var page by remember { mutableIntStateOf(0) }
    val web = remember {
        WebView(context).apply {
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String, icon: android.graphics.Bitmap?) {
                    page++
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    if (request.method == "GET") SchoolWebPolicy.upgradeSchoolRedirect(url)?.let {
                        view.loadUrl(it)
                        return true
                    }
                    return !SchoolWebPolicy.isAllowedNavigation(url)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        state.retryOnReconnect = true
                        state.status = "更新失败，点此重试"
                        state.finish()
                    }
                }
            }
        }
    }
    val login by rememberUpdatedState(SchoolAutoLogin(web, navigation = page))
    val show = state.present
    if (show) {
        ProtectSchoolWindow()
        BackHandler { state.finish() }
    }
    Column(if (show) Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding().imePadding()
        else Modifier.size(1.dp).alpha(0f)) {
        if (show) Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(login.ifBlank { "正在核对 1 系统登录状态" }, Modifier.weight(1f), color = scheme.onSurface)
            HyperChip("关闭") { state.finish() }
        }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
    }
    DisposableEffect(web) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }
    LaunchedEffect(web) {
        prefs.edit().putLong("attempt", System.currentTimeMillis()).apply()
        state.retryOnReconnect = false
        state.status = ""
        web.loadUrl(ONE_URL)
        state.status = try {
            var result = withTimeout(30000) { readOneAnnouncements(web, null, silent = true) { login } }
            if (isSchoolIdentityPage(web.url) && result in setOf(SMS_REQUIRED, CAPTCHA_REQUIRED)) {
                state.status = result
                state.waiting = true
                // Keep the exact challenge and its cookies. No request for another password or code.
                val resumed = withTimeoutOrNull(120_000) {
                    snapshotFlow { state.present }.first { it }
                }
                if (resumed == true) {
                    state.waiting = false
                    result = withTimeout(180_000) { readOneAnnouncements(web, null) }
                }
            }
            withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }
            state.last = prefs.getLong("last", 0L)
            actions.onUpdated()
            if (result.startsWith("已更新")) "" else result
        } catch (_: TimeoutCancellationException) {
            if (isSchoolIdentityPage(web.url)) login.takeIf { it == SMS_REQUIRED || it == CAPTCHA_REQUIRED }
                ?: "需要登录" else {
                state.retryOnReconnect = true
                "页面加载超时，点此重试"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "公告读取失败，点此重试"
        }
        state.finish()
    }
}