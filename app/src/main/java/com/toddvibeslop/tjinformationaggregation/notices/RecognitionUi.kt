package com.toddvibeslop.tjinformationaggregation.notices

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.toddvibeslop.tjinformationaggregation.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import top.yukonga.miuix.kmp.basic.Text

@Composable
private fun RecognitionDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().background(scheme.background, RoundedCornerShape(28.dp))
            .verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = scheme.onSurface, style = fonts.title2, fontWeight = FontWeight.Medium)
            content()
        }
    }
}

@Composable
private fun Field(value: String, hint: String, update: (String) -> Unit) {
    BasicTextField(value, { update(it.take(160)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(16.dp)).padding(14.dp),
        textStyle = fonts.body2.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary),
        decorationBox = { input ->
            Box {
                if (value.isEmpty()) Text(hint, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
                input()
            }
        })
}

@Composable
private fun RuleEditor(initial: FilterRule, existing: Boolean, close: () -> Unit, apply: (FilterRule?) -> Unit) {
    val type = initial.type
    val sender = type == FilterType.Trusted || type == FilterType.AllowSender || type == FilterType.BlockSender
    val alias = type == FilterType.Alias
    val word = type == FilterType.Category || type == FilterType.Ignore
    var value by remember { mutableStateOf(initial.value) }
    var platform by remember { mutableStateOf(initial.platform) }
    var group by remember { mutableStateOf(initial.group) }
    var course by remember { mutableStateOf(initial.course) }
    RecognitionDialog(type.label, close) {
        val guide = when (type) {
            FilterType.AllowGroup -> "该来源只识别白名单中的群。仍会过滤闲聊和学生提问。"
            FilterType.AllowSender -> "指定范围内只识别白名单中的发言人。群名留空时适用于该来源所有群。"
            FilterType.BlockGroup -> "按完整群名匹配。屏蔽优先于白名单。"
            FilterType.BlockSender -> "按完整昵称匹配。群名留空时适用于该来源所有群。"
            FilterType.Ignore -> "隐藏标题或正文含此关键词的通知。不会隐藏 1 系统公告或 Canvas 作业本身。"
            FilterType.Trusted -> "按完整群昵称匹配，允许接续同群老师的补充消息。"
            FilterType.Category -> "仅对已通过过滤的消息生效。"
            FilterType.Alias -> "把群名或正文里的简称对应到完整课程名，用于合并不同来源的同一事项。"
        }
        Text(guide, style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
        if (!alias) {
            val platforms = listOf("", "微信", "QQ") + if (word) listOf("学习通", "知到", "Canvas") else emptyList()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in platforms) HyperChip(p.ifEmpty { "全部" },
                    action = if (p == platform) ChipAction.Primary else ChipAction.Neutral) { platform = p }
            }
        }
        if (sender || word && platform in listOf("微信","QQ")) Field(group, "限定群名（选填）") { group = it }
        Field(value, when { alias -> "课程简称"; word -> "至少两个字的关键词"; sender -> "完整群昵称"; else -> "完整群名" }) { value = it }
        if (type == FilterType.Category) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in listOf(HOMEWORK, MEETING, TALK, OTHER, "通知"))
                    HyperChip(k, action = if (k == course) ChipAction.Primary else ChipAction.Neutral) { course = k }
            }
        }
        if (alias) Field(course, "课表中的完整课程名") { course = it }
        val valid = (type != FilterType.Category || course.isNotBlank()) && value.trim().length >= (if (word || alias) 2 else 1) &&
            (!alias || course.trim().length >= 2 && course.trim() != value.trim())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HyperChip("取消", Modifier.weight(1f), click = close)
            HyperChip("保存", Modifier.weight(1f), ChipAction.Primary, enabled = valid) {
                val scope = if (sender || word && platform in listOf("微信","QQ")) group.trim() else ""
                apply(FilterRule(type, value.trim(), platform, scope, course.trim()))
            }
        }
        if (existing) HyperChip("移除规则", Modifier.fillMaxWidth(), ChipAction.Destructive) { apply(null) }
    }
}

@Composable
internal fun RecognitionSettings() {
    val context = LocalContext.current
    var rules by remember { mutableStateOf(recognitionRules(context).entries) }
    DisposableEffect(context) {
        val prefs = rulePrefs(context)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == FILTER_KEY) rules = recognitionRules(context).entries
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var draft by remember { mutableStateOf<FilterRule?>(null) }
    var adding by remember { mutableStateOf(false) }
    SettingsSection("消息识别") {
        ActionCard("过滤规则与课程别名", "共 ${rules.size} 条", "添加") { adding = true }
        rules.forEach { rule ->
            val scope = listOf(rule.platform, rule.group).filter { it.isNotEmpty() }.joinToString(" · ")
            ActionCard(rule.type.label + " · " + rule.value, rule.course.ifEmpty { scope.ifEmpty { "全部适用来源" } }, "编辑") {
                draft = rule
            }
        }
    }
    if (adding) RecognitionDialog("添加规则", { adding = false }) {
        for (type in FilterType.entries) HyperChip(type.label, Modifier.fillMaxWidth()) {
            adding = false
            draft = FilterRule(type, "")
        }
        HyperChip("取消", Modifier.fillMaxWidth()) { adding = false }
    }
    draft?.let { old ->
        RuleEditor(old, old in rules, { draft = null }) { updated ->
            val previous = recognitionRules(context).entries - old
            rules = if (updated == null) previous else (previous.filterNot {
                updated.type == FilterType.Alias && it.type == updated.type && it.value.equals(updated.value, true)
            } + updated).distinct()
            saveRules(context, rules)
            draft = null
        }
    }
}

@Composable
internal fun CorrectionDialog(item: NoticeEntity, close: () -> Unit, ignored: () -> Unit) {
    if (item.sourceId == ONE_SOURCE_ID) return
    val context = LocalContext.current
    val tasks = LocalTasks.current
    val row = tasks.inbox.byNotice[item.identity]
    var filter by remember { mutableStateOf<FilterRule?>(null) }
    val active = filter
    if (active != null) {
        RuleEditor(active, false, { filter = null }) { rule ->
            if (rule != null) {
                saveRules(context, recognitionRules(context).entries + rule)
                ignored()
            }
            close()
        }
        return
    }
    RecognitionDialog("识别纠错", close) {
        Text("选择分类后可核对标题、时间和地点，保存后生效。", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        for (kind in listOf(HOMEWORK, MEETING, TALK, OTHER)) {
            HyperChip("转为$kind", Modifier.fillMaxWidth()) {
                val result = recognize(item.signalText(), item.date())
                val draft = row?.task ?: Todo(item.taskId(), result?.title ?: item.title, day = result?.day,
                    time = result?.time, end = result?.end, place = result?.place.orEmpty())
                tasks.edit(draft.copy(kind = kind))
                close()
            }
        }
        HyperChip("记住关键词分类", Modifier.fillMaxWidth()) {
            filter = FilterRule(FilterType.Category, "", item.platform(), if (item.isChat) item.title else "", row?.task?.kind ?: "通知")
        }
        HyperChip("忽略此类消息", Modifier.fillMaxWidth()) {
            filter = FilterRule(FilterType.Ignore, "", item.platform(), if (item.isChat) item.title else "")
        }
        if (item.isChat) {
            HyperChip("屏蔽此群", Modifier.fillMaxWidth()) {
                filter = FilterRule(FilterType.BlockGroup, item.title, item.platform())
            }
            item.author?.takeIf { it.isNotBlank() }?.let { author ->
                HyperChip("屏蔽群内此人", Modifier.fillMaxWidth()) {
                    filter = FilterRule(FilterType.BlockSender, author, item.platform(), item.title)
                }
            }
        }
        HyperChip("取消", Modifier.fillMaxWidth(), click = close)
    }
}

@Composable
internal fun Evidence(row: TaskRow?, notice: NoticeEntity? = null) {
    val board = LocalTasks.current.inbox
    val changes = row?.changes.orEmpty()
    val group = row?.notices ?: notice?.let { board.groups[it.identity] }.orEmpty()
    val originals = group.flatMap(board::originals).sortedBy { it.postedAtEpochMs }
    var open by remember(row?.task?.id, notice?.identity) { mutableStateOf(false) }
    val t = row?.task
    if (changes.size == 1) {
        Text(changes.single().description, style = fonts.body2, color = scheme.onSurfaceVariantSummary)
    } else if (changes.size > 1) {
        var expanded by remember(t?.id) { mutableStateOf(t?.review?.isNotBlank() == true) }
        SettingsSection("变更记录") {
            ActionCard(changes.last().description, formatNoticeTime(changes.last().at),
                if (expanded) "收起" else "全部 ${changes.size} 条") { expanded = !expanded }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (log in changes.dropLast(1).asReversed()) {
                        Text(formatNoticeTime(log.at), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                        Text(log.description, style = fonts.body2, color = scheme.onSurface)
                    }
                }
            }
        }
    }
    if (originals.isEmpty() && row?.assignment == null) return
    val unlinked = notice != null && notice.identity in board.unmatched
    if (unlinked) Text("待核对 · 无法唯一匹配原事项，原安排未改动。", color = scheme.primary, style = fonts.body2)
    val count = originals.size + if (row?.assignment != null) 1 else 0
    SettingsSection("") {
        ActionCard("来源与原文 · $count 条", "", if (open) "收起" else "展开") { open = !open }
        AnimatedVisibility(open) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val terms = originals.flatMap { n ->
                    val text = n.signalText()
                    listOfNotNull(assignment.find(text)?.value, meeting.find(text)?.value, lecture.find(text)?.value,
                        Regex("截止|提交|取消|延期|改为|调整|地点|习题课|讲义|通知|考试").find(text)?.value)
                }.distinct().take(5)
                val extracted = if (row == null && notice != null)
                    recognize(notice.signalText(), notice.date(), notice.title, notice.author.orEmpty(),
                        recognitionRules(LocalContext.current).names(emptyList())) else null
                val info = listOfNotNull(row?.course?.ifBlank { null } ?: extracted?.course?.ifBlank { null },
                    row?.assignment?.let { "Canvas 作业" }, terms.joinToString("、").ifBlank { null },
                    t?.period() ?: extracted?.day, extracted?.time, t?.place?.ifBlank { null } ?: extracted?.place?.ifBlank { null })
                if (info.isNotEmpty()) Text(info.joinToString(" · "), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                row?.assignment?.let { a ->
                    Text("Canvas · " + a.courseName + "\n" + a.title + "\n" + a.description,
                        style = fonts.body2, color = scheme.onSurface)
                }
                for (item in originals) {
                    val source = listOfNotNull(item.platform(), item.title, item.author, formatNoticeTime(item.postedAtEpochMs))
                    Text(source.joinToString(" · "), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                    Text(item.body.ifBlank { item.summary }, style = fonts.body2, color = scheme.onSurface)
                }
            }
        }
    }
}
