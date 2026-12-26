package com.toddvibeslop.tjinformationaggregation.notices

import android.webkit.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import top.yukonga.miuix.kmp.basic.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.school.web.SchoolWebPolicy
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
    var online = false
    var status by mutableStateOf("")
    var refresh by mutableStateOf(false)
    var last by mutableLongStateOf(0L)
}

@Composable
internal fun OneRefresh(actions: NoticeActions, showCard: Boolean) {
    val context = LocalContext.current
    val prefs = onePrefs(context)
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val state = actions.oneStatus

    val visible = lifecycle == Lifecycle.State.RESUMED && actions.visible
    if (!showCard) LaunchedEffect(visible) {
        if (!visible) {
            state.refresh = false
            return@LaunchedEffect
        }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        var offline = false
        connectivity(manager).collect { online ->
            state.online = online
            val due = prefs.contains("account") && System.currentTimeMillis() - state.last >= 1800000L
            if (!online) {
                offline = true
                if ((state.refresh || due) && state.status != "需要登录") {
                    state.retryOnReconnect = true
                    state.status = "等待网络连接"
                    state.refresh = false
                }
            } else {
                val retry = offline && state.retryOnReconnect
                if ((due || retry) && actions.channel == null && state.status != "需要登录") {
                    state.refresh = true
                }
                offline = false
            }
        }
    }
    if (showCard) {
        Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val dot = if (state.status.isNotEmpty()) Color(0xFFD14343) else if (state.last == 0L) Color.Gray else Color(0xFF22A06B)
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text("1 系统", style = fonts.body1, color = scheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Text(if (state.status.isNotEmpty()) state.status else if (state.last == 0L) "未连接" else "打开应用时更新",
                Modifier.weight(1f), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
            if (state.status == "需要登录") HyperChip("登录") {
                state.status = ""
                actions.onSchool(null)
            }
            Box(Modifier.size(44.dp).press(enabled = !state.refresh) {
                if (state.online) state.refresh = true
                else {
                    state.status = "等待网络连接"
                    state.retryOnReconnect = true
                }
            }, contentAlignment = Alignment.Center) {
                if (state.refresh) InfiniteProgressIndicator(size = 18.dp)
                else Icon(Icons.Filled.Refresh, "刷新教务公告", Modifier.size(22.dp), tint = scheme.onSurface)
            }
        }
        if (state.last > 0) Text("上次更新 " + formatNoticeTime(state.last), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
    }
    if (showCard || !state.refresh || !visible) return
    val web = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    if (request.method == "GET") SchoolWebPolicy.upgradeSchoolRedirect(url)?.let {
                        view.loadUrl(it)
                        return true
                    }
                    if (request.url.host == "iam.tongji.edu.cn") {
                        state.status = "需要登录"
                        state.refresh = false
                        return true
                    }
                    return !SchoolWebPolicy.isAllowedNavigation(url)
                }
                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    if (android.net.Uri.parse(url).host == "iam.tongji.edu.cn") {
                        state.status = "需要登录"
                        state.refresh = false
                    }
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        state.retryOnReconnect = true
                        state.status = "更新失败，点此重试"
                        state.refresh = false
                    }
                }
            }
        }
    }
    AndroidView(factory = { web }, modifier = Modifier.size(1.dp))
    DisposableEffect(web) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }
    LaunchedEffect(web) {
        state.retryOnReconnect = false
        state.status = ""
        web.loadUrl(ONE_URL)
        state.status = try {
            val result = withTimeout(20000) { readOneAnnouncements(web, null) }
            state.last = prefs.getLong("last", 0L)
            actions.onUpdated()
            if (result.startsWith("已更新")) "" else result
        } catch (_: TimeoutCancellationException) {
            state.retryOnReconnect = true
            "页面加载超时，点此重试"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "公告读取失败，点此重试"
        }
        state.refresh = false
    }
}