package com.toddvibeslop.tjinformationaggregation.school.web

import android.content.Context
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.toddvibeslop.tjinformationaggregation.notices.data.EncryptedFileStore
import com.toddvibeslop.tjinformationaggregation.notices.isSchoolIdentityPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.coroutines.resume

internal class SchoolLoginStore(context: Context) {
    private val file = EncryptedFileStore(context, "iam_login.v1", "juji_school_login")
    private val prefs = context.getSharedPreferences("iam_login_state", Context.MODE_PRIVATE)
    fun exists() = file.exists()
    fun paused() = prefs.contains("attempt")

    suspend fun save(account: String, password: String) = lock.withLock {
        require(account.isNotBlank() && password.isNotEmpty())
        file.save(JSONObject().put("account", account.trim()).put("password", password).toString())
        prefs.edit().clear().apply()
    }

    suspend fun clear() = lock.withLock {
        file.clear()
        prefs.edit().clear().apply()
    }

    // A failed or interrupted attempt stays paused, including across process restarts.
    suspend fun tryOnce(web: WebView, requested: Boolean): Boolean = lock.withLock {
        if ((paused() && !requested) || !isSchoolIdentityPage(web.url)) return false
        val secret = file.load() ?: return false
        if (!isSchoolIdentityPage(web.url)) return false
        prefs.edit().putBoolean("attempt", true).apply()
        val quoted = JSONObject.quote(secret).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        val result = web.checkLoginForm(quoted) == "sent"
        if (!result) prefs.edit().clear().apply()
        result
    }

    fun signedIn() {
        if (paused()) prefs.edit().clear().apply()
    }

    private companion object { val lock = Mutex() }
}

// The page returns only fixed status codes. Never inspect typed credentials or submit a verification challenge.
private suspend fun WebView.checkLoginForm(payload: String = "null"): String =
    suspendCancellableCoroutine { continuation ->
        evaluateJavascript("""
            (() => {
                if (location.origin !== 'https://iam.tongji.edu.cn' || window.top !== window) return 'origin';
                const visible = e => e && e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden';
                if ([...document.querySelectorAll('input[name=j_otpcode], input[autocomplete=one-time-code], #smsBtn1')].some(visible)) return 'sms';
                const form = document.querySelector('form#authen1Form');
                if (!form || form.method !== 'post') return 'form';
                const target = new URL(form.action);
                if (target.origin !== location.origin || target.pathname !== '/idp/AuthnEngine') return 'target';
                const user = form.querySelector('#j_username');
                const pass = form.querySelector('#j_password[type=password]');
                const submit = form.querySelector('#loginButton');
                if (!user || !pass || !submit) return 'fields';
                if (![user, pass, submit].every(visible)) return 'hidden';
                if (submit.disabled) return 'disabled';
                if (pass.value || user.value) return 'typed';
                if (visible(form.querySelector('#j_checkcode'))) return 'captcha';
                if (user.form !== form || pass.form !== form || submit.form !== form ||
                    submit.hasAttribute('formaction')) return 'owner';
                const payload = $payload;
                if (payload === null) return 'ready';
                const login = JSON.parse(payload);
                user.value = login.account;
                pass.value = login.password;
                for (const field of [user, pass]) {
                    field.dispatchEvent(new Event('input', {bubbles:true}));
                    field.dispatchEvent(new Event('change', {bubbles:true}));
                }
                submit.click();
                return 'sent';
            })()
        """.trimIndent()) { if (continuation.isActive) continuation.resume(it.orEmpty().trim('"')) }
    }

@Composable
internal fun SchoolAutoLogin(web: WebView, retry: Int = 0): String {
    var status by remember(web) { mutableStateOf("") }
    LaunchedEffect(web, retry) {
        val store = SchoolLoginStore(web.context)
        if (!store.exists()) return@LaunchedEffect
        var attempted = false
        repeat(90) {
            delay(400)
            if (!isSchoolIdentityPage(web.url)) {
                status = ""
                return@repeat
            }
            val result = web.checkLoginForm()
            status = when (result) {
                "sms" -> "请完成短信或动态口令验证"
                "ready" -> "正在自动登录"
                "origin" -> "当前页面不支持自动登录"
                "form" -> ""
                "fields" -> "等待账号密码输入框"
                "hidden" -> "请切换到密码登录"
                "disabled" -> "登录按钮暂不可用"
                "typed" -> "已有输入，请手动登录"
                "captcha" -> "请完成验证码"
                "target", "owner" -> "登录地址未通过检查"
                else -> "等待统一认证页面"
            }
            if (result == "ready") {
                if (attempted || (store.paused() && retry == 0)) {
                    status = "上次登录未确认，请手动验证"
                    return@LaunchedEffect
                }
                attempted = true
                if (!store.tryOnce(web, requested = retry > 0)) {
                    status = "未能自动填写，请手动登录"
                    return@LaunchedEffect
                }
                status = "已填写，请按网页提示完成验证"
                delay(1500)
            }
        }
    }
    return status
}
