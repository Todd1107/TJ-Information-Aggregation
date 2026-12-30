package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import top.yukonga.miuix.kmp.basic.Text

internal class CampusFavorites(context: Context) {
    private val preferences = context.getSharedPreferences("campus_favorites", Context.MODE_PRIVATE)
    val defaults = directory.flatMap { it.second }
    var links by mutableStateOf(load())
        private set

    private fun load(): List<CampusLink> = runCatching {
        val values = JSONArray(preferences.getString("links", "[]"))
        List(values.length()) { i ->
            val item = values.getJSONObject(i)
            val url = item.getString("url")
            defaults.firstOrNull { it.url == url } ?: CampusLink(item.getString("title"), url, url, external = true)
        }
    }.getOrDefault(emptyList())

    fun save(updated: List<CampusLink>) {
        val values = JSONArray()
        updated.forEach { values.put(JSONObject().put("title", it.title).put("url", it.url)) }
        preferences.edit().putString("links", values.toString()).apply()
        links = updated
    }

    fun toggle(link: CampusLink) {
        save(if (link in links) links - link else links + link)
    }

    fun move(from: Int, to: Int) {
        if (from == to || to !in links.indices) return
        save(links.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun update(old: CampusLink?, name: String, address: String): Boolean {
        val uri = runCatching { URI(address.trim()).normalize() }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443) ||
            name.isBlank() || name.length > 40 || address.length > 2048 ||
            Regex("(?i)token|ticket|session|signature|password|auth|/feeds/|/login|/sso|[?&](key|code|sig)=").containsMatchIn(uri.toString())) return false
        val url = "https://$host" + uri.rawPath.ifEmpty { "/" } +
            (uri.rawQuery?.let { "?$it" } ?: "") + (uri.rawFragment?.let { "#$it" } ?: "")
        if (links.any { it != old && it.url == url }) return false
        val link = defaults.firstOrNull { it.url == url } ?: CampusLink(name.trim(), url, url, external = true)
        save(if (old == null) links + link else links.map { if (it == old) link else it })
        return true
    }
}

@Composable
internal fun FavoriteEntries(favorites: CampusFavorites, open: (CampusLink) -> Unit) {
    if (favorites.links.isEmpty()) return
    SettingsSection("常用入口") {
        favorites.links.forEach { link ->
            ActionCard(link.title, link.detail, thumbnail = { CampusThumbnail(link) },
                onLongClick = { favorites.toggle(link) }) { open(link) }
        }
    }
}

@Composable
internal fun ManageFavorites(favorites: CampusFavorites, action: ScheduleMenuAction, onClose: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var old by remember { mutableStateOf<CampusLink?>(null) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val adding = action == ScheduleMenuAction.AddFavorite
    SecondaryScreen(action.label, onClose = { if (editing) editing = false else onClose() }) {
        SettingsSection(if (adding) "选择入口" else "常用入口") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (editing) {
                    for (field in listOf("名称", "HTTPS 地址")) {
                        val title = field == "名称"
                        Text(field, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
                        BasicTextField(if (title) name else url, { if (title) name = it else url = it },
                            Modifier.fillMaxWidth().background(scheme.background).padding(12.dp),
                            textStyle = fonts.body2.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
                            singleLine = true)
                    }
                    if (error) Text("请检查名称、HTTPS 地址或重复入口", color = scheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyperChip("取消") { editing = false }
                        HyperChip("保存", action = ChipAction.Primary) {
                            error = !favorites.update(old, name, url)
                            editing = error
                        }
                    }
                } else {
                    if (!adding) Text("长按拖动调整顺序", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
                    if (!adding) favorites.links.forEach { link ->
                        key(link.url) {
                            Row(Modifier.fillMaxWidth().height(56.dp).pointerInput(link) {
                                var distance = 0f
                                detectDragGesturesAfterLongPress(onDragStart = { distance = 0f }) { change, delta ->
                                    change.consume()
                                    distance += delta.y
                                    if (kotlin.math.abs(distance) >= 46.dp.toPx()) {
                                        val from = favorites.links.indexOf(link)
                                        favorites.move(from, from + if (distance > 0) 1 else -1)
                                        distance = 0f
                                    }
                                }
                            }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(link.title, Modifier.weight(1f), color = scheme.onSurface, maxLines = 1)
                                if (link !in favorites.defaults) HyperChip("编辑") {
                                    old = link
                                    name = link.title
                                    url = link.url
                                    error = false
                                    editing = true
                                }
                                HyperChip("移除") { favorites.toggle(link) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HyperChip("完成", action = ChipAction.Primary, click = onClose)
                        HyperChip("自定义网址") {
                            old = null
                            name = ""
                            url = ""
                            error = false
                            editing = true
                        }
                    }
                    if (adding) favorites.defaults.filterNot { it in favorites.links }.forEach { link ->
                        ActionCard(link.title, link.detail, "添加", navigate = false) { favorites.toggle(link) }
                    }
                }
            }
        }
    }
}