package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import android.webkit.WebView
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.*
import kotlin.coroutines.resume

internal const val ONE_URL = "https://1.tongji.edu.cn/workbench"
internal const val ONE_LIST = "https://1.tongji.edu.cn/myAnnouncement"
internal fun onePrefs(context: Context) = context.getSharedPreferences("one_announcements", Context.MODE_PRIVATE)

private const val pageScript = """
(() => {
  if (location.origin !== 'https://1.tongji.edu.cn') return null;
  const account = [...document.querySelectorAll('.sysDropdown li')]
    .map(e => e.innerText.trim().match(/^学号[：:]\s*(\d{6,20})$/)).find(Boolean);
  if (!account) return null;
  if (location.pathname === '/workbench') {
    const box = document.querySelector('.noticeBox');
    if (!box || box.querySelector('.title')?.innerText.trim() !== '通知公告') return null;
    const rows = [...box.querySelectorAll('.announcement-info')];
    const more = box.querySelector('.blockTitle a');
    if (!more || !rows.length || more.innerText.trim() !== '更多') return null;
    const pins = rows.filter(e => e.querySelector('img.topping'))
      .map(e => e.querySelector('.info-content').textContent.trim());
    more.click();
    return {account:account[1], pins};
  }
  if (location.pathname !== '/myAnnouncement') return null;
  const main = document.querySelector('main');
  const total = main?.querySelector('.el-pagination__total')?.innerText.match(/共\s*(\d+)\s*条/);
  const page = Number(main?.querySelector('.el-pager .active')?.innerText);
  if (!main || !main.innerText.includes('通知公告') || !main.innerText.includes('信息标题') ||
      !main.innerText.includes('发布日期') || !total) return null;
  const rows = [...main.querySelectorAll('tr.el-table__row')].map(r => ({
    title:r.querySelector('button')?.innerText.trim(), date:r.cells[1]?.innerText.trim()
  }));
  if (!rows.length && Number(total[1]) !== 0) return null;
  return {account:account[1], page:page || 1, total:Number(total[1]), rows,
    more:main.querySelector('.btn-next')?.disabled === false};
})()
"""

private suspend fun WebView.readPage(): JSONObject? = suspendCancellableCoroutine { result ->
    evaluateJavascript(pageScript) { raw ->
        if (result.isActive) result.resume(runCatching { JSONObject(raw) }.getOrNull())
    }
}

internal fun isSchoolIdentityPage(url: String?): Boolean =
    url != null && com.toddvibeslop.tjinformationaggregation.school.web.SchoolWebPolicy.isAllowedNavigation(url) &&
        java.net.URI(url).host.equals("iam.tongji.edu.cn", ignoreCase = true)

internal suspend fun readOneAnnouncements(web: WebView, target: NoticeEntity?, silent: Boolean = false, login: () -> String = { "" }): String {
    var identitySince = 0L
    val context = web.context.applicationContext
    val prefs = onePrefs(context)
    val db = NoticesDatabase.get(context)
    val dao = db.noticeDao()
    val now = System.currentTimeMillis()
    val cutoff = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(30)
    val pins = mutableSetOf<String>()
    val items = mutableListOf<NoticeEntity>()
    var account = ""
    var page = 1
    var total = -1
    var previous = ""
    var count = 0
    var finished = false
    var emptySince = 0L
    var gotHome = false
    var redirected = false
    // Limit work on an unexpectedly long list and never report truncated data as a complete sync.
    val pageLimit = if (silent) 10 else 30
    while (page <= pageLimit) {
        delay(350)
        val url = web.url?.substringBefore('?')?.substringBefore('#')
        // IAM can return to the workbench without interaction. Allow the redirect to finish first.
        if (silent && isSchoolIdentityPage(url)) {
            val elapsed = android.os.SystemClock.elapsedRealtime()
            if (identitySince == 0L) identitySince = elapsed
            val hint = login()
            if (web.progress == 100 && hint in setOf(
                com.toddvibeslop.tjinformationaggregation.school.web.SMS_REQUIRED,
                com.toddvibeslop.tjinformationaggregation.school.web.CAPTCHA_REQUIRED,
                com.toddvibeslop.tjinformationaggregation.school.web.MANUAL_REQUIRED,
                "登录未通过，请检查账号或密码")) return hint
            if (web.progress == 100 && elapsed - identitySince >= 15000L) return "需要登录"
            continue
        }
        identitySince = 0L
        if (!gotHome && !redirected && url?.startsWith("https://1.tongji.edu.cn/") == true && url != ONE_URL) {
            web.evaluateJavascript("""
                if (location.origin === 'https://1.tongji.edu.cn') {
                  const tab = [...document.querySelectorAll('span.tabClass')].find(e => e.innerText.trim() === '工作台');
                  if (tab) { tab.click(); true; } else false;
                }
            """) { redirected = it == "true" }
            continue
        }
        if (url != ONE_URL && url != ONE_LIST) continue
        val data = web.readPage() ?: continue
        val key = CanvasHtml.sha256("tongji_one:" + data.getString("account"))
        if (silent && prefs.getString("account", key) != key) return "学校账号已变化，请重新刷新"
        if (account.isNotEmpty() && account != key) return "学校账号已变化，请重新刷新"
        account = key
        if (target != null && target.accountKey != key) return "当前学校账号与公告不匹配"
        com.toddvibeslop.tjinformationaggregation.school.web.SchoolLoginStore(context).signedIn()
        if (data.has("pins")) {
            gotHome = true
            val list = data.getJSONArray("pins")
            for (i in 0 until list.length()) pins += list.getString(i)
            continue
        }
        if (data.getInt("page") != page) continue
        if (data.getInt("total") == 0) {
            if (emptySince == 0L) emptySince = System.currentTimeMillis()
            if (System.currentTimeMillis() - emptySince < 5000L) continue
            if (pins.isNotEmpty()) return "公告尚未加载，请重试"
        }
        val rows = data.getJSONArray("rows")
        if (page > 1 && rows.toString() == previous) continue
        previous = rows.toString()
        if (total < 0) total = data.getInt("total")
        require(total == data.getInt("total"))
        count += rows.length()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val title = row.getString("title").trim()
            require(title.isNotEmpty() && title.length <= 500)
            val date = LocalDate.parse(row.getString("date").replace('/', '-'))
            val id = CanvasHtml.sha256("$date\n$title")
            if (target?.remoteId == id) {
                val quoted = JSONObject.quote(title)
                val day = JSONObject.quote(row.getString("date"))
                web.evaluateJavascript("""
                    if(location.origin==='https://1.tongji.edu.cn' && location.pathname==='/myAnnouncement'){
                      const row=[...document.querySelectorAll('main tr.el-table__row')].find(r=>
                        r.cells[1].innerText.trim()===$day && r.querySelector('button')?.innerText.trim()===$quoted);
                      row?.querySelector('button')?.click();
                    }
                """, null)
                return "已打开原文"
            }
            val pinned = title in pins && date >= cutoff
            val time = date.atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
            items += NoticeEntity(ONE_SOURCE_ID, account, id, if (pinned) "pinned" else "list",
                "1 系统", title, "", "", null, ONE_LIST, time, time, now, now, id, false, null)
        }
        if (!data.getBoolean("more")) {
            require(count == total)
            finished = true
            break
        }
        require(count < total)
        if (page == pageLimit) break
        web.evaluateJavascript("if(location.origin==='https://1.tongji.edu.cn' && location.pathname==='/myAnnouncement') document.querySelector('main .btn-next')?.click()", null)
        page++
    }
    if (target != null) return "未找到该公告，请在网页中查看"
    if (!gotHome) return "请从工作台打开通知公告"
    val oldAccount = prefs.getString("account", null)
    val previousState = dao.syncState(ONE_SOURCE_ID, account)
    db.withTransaction {
        val old = dao.listNotices(ONE_SOURCE_ID, account).associateBy { it.remoteId }
        val merged = items.distinctBy { it.remoteId }.map { item ->
            val prior = old[item.remoteId] ?: return@map item
            item.copy(courseId = if (!gotHome && item.recent(now)) prior.courseId else item.courseId,
                firstSeenAtEpochMs = prior.firstSeenAtEpochMs, isRead = prior.isRead,
                readAtEpochMs = prior.readAtEpochMs)
        }
        dao.upsertNotices(merged)
        dao.upsertSyncState(NoticeSyncEntity(ONE_SOURCE_ID, account, now,
            if (finished) now else previousState?.lastSuccessAtEpochMs,
            if (finished) null else "PARTIAL", if (finished) null else "仅完成前 $pageLimit 页"))
    }
    if (oldAccount != null && oldAccount != account) Reminders.clear(context, oldAccount)
    prefs.edit().putString("account", account).putLong("last", now).apply()
    com.toddvibeslop.tjinformationaggregation.AgendaReceiver.enqueue(context)
    Reminders.refresh(context, account, previousState == null)
    return if (finished) "已更新 ${items.size} 条" else "仅完成前 $pageLimit 页"
}