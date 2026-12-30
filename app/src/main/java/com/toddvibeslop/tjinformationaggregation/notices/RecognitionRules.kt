package com.toddvibeslop.tjinformationaggregation.notices

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.ONE_SOURCE_ID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal enum class FilterType(val label: String) {
    AllowGroup("群白名单"), BlockGroup("屏蔽群"), AllowSender("发言人白名单"),
    BlockSender("屏蔽发言人"), Ignore("忽略关键词"), Alias("课程别名"),
    Trusted("可信发言人"), Category("关键词分类")
}

@Serializable
internal data class FilterRule(
    val type: FilterType,
    val value: String,
    val platform: String = "",
    val group: String = "",
    val course: String = "",
) {
    fun applies(item: NoticeEntity) = (platform.isEmpty() || platform == item.platform()) &&
        (group.isEmpty() || item.isChat && group == item.title)
}

internal class RecognitionRules(val entries: List<FilterRule> = emptyList()) {
    fun trusted(item: NoticeEntity) = item.isChat && entries.any {
        it.type == FilterType.Trusted && it.value.isNotBlank() && it.applies(item) && it.value == item.author
    }

    fun corrected(item: NoticeEntity, hit: Recognition?): Recognition? {
        if (hit == null || hasRevision(item.signalText()) || item.sourceId == ONE_SOURCE_ID) return hit
        val rule = entries.lastOrNull {
            it.type == FilterType.Category && it.value.length >= 2 && it.applies(item) &&
                it.course in listOf(HOMEWORK, MEETING, TALK, OTHER, "通知") && item.signalText().contains(it.value, true)
        } ?: return hit
        return hit.copy(kind = rule.course.takeUnless { it == "通知" })
    }

    fun allows(item: NoticeEntity): Boolean {
        if (item.sourceId == ONE_SOURCE_ID) return true
        var restrictGroup = false
        var restrictSender = false
        var groupOk = false
        var senderOk = false
        for (rule in entries) {
            if (rule.value.isBlank() || !rule.applies(item)) continue
            if (rule.type == FilterType.Ignore &&
                (item.title.contains(rule.value, true) || item.body.contains(rule.value, true))) return false
            if (!item.isChat) continue
            when (rule.type) {
                FilterType.BlockGroup -> if (item.title == rule.value) return false
                FilterType.BlockSender -> if (item.author == rule.value) return false
                FilterType.AllowGroup -> {
                    restrictGroup = true
                    if (item.title == rule.value) groupOk = true
                }
                FilterType.AllowSender -> {
                    restrictSender = true
                    if (item.author == rule.value) senderOk = true
                }
                else -> Unit
            }
        }
        return (!restrictGroup || groupOk) && (!restrictSender || senderOk)
    }

    val aliases = entries.filter { it.type == FilterType.Alias && it.value.isNotBlank() && it.course.isNotBlank() }
        .associate { it.value to it.course }
    fun names(courses: List<String>) = (courses + aliases.keys + aliases.values)
        .distinct().sortedByDescending { it.length }
}

internal const val FILTER_KEY = "inbox_filters_v1"
internal fun recognitionRules(context: Context): RecognitionRules {
    val saved = rulePrefs(context).getString(FILTER_KEY, null) ?: return RecognitionRules()
    return RecognitionRules(runCatching { Json.decodeFromString<List<FilterRule>>(saved) }.getOrDefault(emptyList()))
}

internal fun saveRules(context: Context, rules: List<FilterRule>) {
    rulePrefs(context).edit().putString(FILTER_KEY, Json.encodeToString(rules.distinct())).apply()
}
