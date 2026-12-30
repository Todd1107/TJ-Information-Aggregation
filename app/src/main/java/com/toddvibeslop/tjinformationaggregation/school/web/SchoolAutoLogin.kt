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

internal const val SMS_REQUIRED = "请完成短信或动态口令验证"
internal const val CAPTCHA_REQUIRED = "请完成验证码"
internal const val MANUAL_REQUIRED = "上次登录未确认，请手动验证"

// Only an interrupted submission can be retried automatically, once, after a cooldown.
// Challenges, explicit rejections and legacy attempts require a visible sign-in.
internal fun canResumeLogin(reason: String?, count: Int, started: Long, now: Long): Boolean =
    reason == "pending" && count == 1 && started > 0 && now - started >= 30 * 60_000L

internal class SchoolLoginStore(context: Context) {
    private val file = EncryptedFileStore(context, "iam_login.v1", "juji_school_login")
    private val prefs = context.getSharedPreferences("iam_login_state", Context.MODE_PRIVATE)
    fun exists() = file.exists()
    fun paused() = prefs.contains("attempt") && !canResumeLogin(prefs.getString("reason", null),
        prefs.getInt("count", 0), prefs.getLong("started", 0), System.currentTimeMillis())

    fun pauseMessage() = when (prefs.getString("reason", null)) {
        "sms" -> SMS_REQUIRED
        "captcha" -> CAPTCHA_REQUIRED
        else -> MANUAL_REQUIRED
    }

    fun requireVerification(reason: String) {
        if (reason !in setOf("sms", "captcha", "rejected")) return
        if (prefs.getString("reason", null) != reason) {
            prefs.edit().putBoolean("attempt", true).putString("reason", reason).apply()
        }
    }

    suspend fun save(account: String, password: String) = lock.withLock {
        require(account.isNotBlank() && password.isNotEmpty())
        file.save(JSONObject().put("account", account.trim()).put("password", password).toString())
        prefs.edit().clear().apply()
    }

    suspend fun clear() = lock.withLock {
        file.clear()
        prefs.edit().clear().apply()
    }

    // Record the attempt before the page can navigate or the process can be interrupted.
    suspend fun tryOnce(web: WebView, requested: Boolean): Boolean = lock.withLock {
        if ((paused() && !requested) || !isSchoolIdentityPage(web.url)) return false
        val secret = file.load() ?: return false
        if (!isSchoolIdentityPage(web.url)) return false
        prefs.edit().putBoolean("attempt", true).putString("reason", "pending")
            .putLong("started", System.currentTimeMillis())
            .putInt("count", if (requested) 1 else prefs.getInt("count", 0) + 1).apply()
        val quoted = JSONObject.quote(secret).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        val result = web.checkLoginForm(quoted)
        requireVerification(result)
        result == "sent"
    }

    fun signedIn() {
        if (prefs.contains("attempt")) prefs.edit().clear().apply()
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
                if ([...document.querySelectorAll('[role=alert],.error,.alert-danger,#errorMsg')].some(e =>
                    visible(e) && /密码错误|密码不正确|认证失败|登录失败|已锁定|账号或密码/.test(e.textContent))) return 'rejected';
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
                if (visible(form.querySelector('#j_checkcode'))) return 'captcha';
                if (pass.value || user.value) return 'typed';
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
internal fun schoolAutoLogin(web: WebView, retry: Int = 0, navigation: Any? = null): String {
    var status by remember(web) { mutableStateOf("") }
    var attempted by remember(web, retry) { mutableStateOf(false) }
    LaunchedEffect(web, retry, navigation) {
        val store = SchoolLoginStore(web.context)
        val saved = store.exists()
        repeat(90) {
            delay(if (it < 12) 350L else 1000L)
            if (!isSchoolIdentityPage(web.url)) {
                status = ""
                if (navigation != null) return@LaunchedEffect
                return@repeat
            }
            val result = web.checkLoginForm()
            if (saved) store.requireVerification(result)
            status = when (result) {
                "sms" -> SMS_REQUIRED
                "rejected" -> "登录未通过，请检查账号或密码"
                "ready" -> if (saved) "正在自动登录" else ""
                "origin" -> "当前页面不支持自动登录"
                "form" -> ""
                "fields" -> "等待账号密码输入框"
                "hidden" -> "请切换到密码登录"
                "disabled" -> "登录按钮暂不可用"
                "typed" -> "已有输入，请手动登录"
                "captcha" -> CAPTCHA_REQUIRED
                "target", "owner" -> "登录地址未通过检查"
                else -> "等待统一认证页面"
            }
            if (result in setOf("sms", "captcha", "rejected")) return@LaunchedEffect
            if (saved && result == "ready") {
                if (attempted || (store.paused() && retry == 0)) {
                    status = MANUAL_REQUIRED
                    return@LaunchedEffect
                }
                val requested = retry > 0 && !attempted
                attempted = true
                if (!runCatching { store.tryOnce(web, requested) }.getOrElse {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    false
                }) {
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

// Overlapping enter/exit transitions must not briefly re-enable screenshots.
private val protectedWindows = java.util.WeakHashMap<android.view.Window, Int>()

@Composable
internal fun ProtectSchoolWindow() {
    val window = (androidx.compose.ui.platform.LocalView.current.context as? android.app.Activity)?.window ?: return
    androidx.compose.runtime.DisposableEffect(window) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        val existing = protectedWindows[window]
        val manage = existing != null || window.attributes.flags and flag == 0
        if (manage) {
            protectedWindows[window] = (existing ?: 0) + 1
            window.addFlags(flag)
        }
        onDispose {
            if (manage) {
                val count = (protectedWindows[window] ?: 1) - 1
                if (count > 0) protectedWindows[window] = count
                else {
                    protectedWindows.remove(window)
                    window.clearFlags(flag)
                }
            }
        }
    }
}
