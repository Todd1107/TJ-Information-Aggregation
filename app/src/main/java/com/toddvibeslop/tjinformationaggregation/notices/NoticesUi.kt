package com.toddvibeslop.tjinformationaggregation.notices

import top.yukonga.miuix.kmp.extra.SuperArrow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import com.toddvibeslop.tjinformationaggregation.ActionCard
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.selected
import com.toddvibeslop.tjinformationaggregation.pageInput
import com.toddvibeslop.tjinformationaggregation.Motion
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Add
import com.toddvibeslop.tjinformationaggregation.SecondaryScreen
import com.toddvibeslop.tjinformationaggregation.ScrollableScreen
import com.toddvibeslop.tjinformationaggregation.ChipAction
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.press
import com.toddvibeslop.tjinformationaggregation.scheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronForward

private val noticeTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"))

internal fun formatNoticeTime(epochMs: Long): String =
    noticeTimeFormatter.format(Instant.ofEpochMilli(epochMs))

@Composable
internal fun NoticesPage(
    onSearch: () -> Unit,
    onFilterChange: () -> Unit,
    compact: Boolean,
    state: NoticesUiState,
    onSync: () -> Unit,
    onOpenNotice: (NoticeEntity) -> Unit,
    onOpenAssignment: (String) -> Unit,
    onOpenCanvasSettings: () -> Unit,
    onInitialize: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    LaunchedEffect(Unit) { onInitialize() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val actions = LocalNoticeActions.current
    val tasks = LocalTasks.current
    val context = LocalContext.current
    val one = actions.oneStatus
    val manager = remember(tab) { MessageSelection() }
    val scroll = listOf(rememberScrollState(), rememberScrollState(), rememberScrollState())[tab]
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000)
        }
    }
    LaunchedEffect(actions.channel) {
        when (actions.channel) {
            ONE_SOURCE_ID -> tab = 2
            CANVAS_SOURCE_ID -> tab = 1
            "deadline" -> tab = 0
        }
    }
    var details by rememberSaveable { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }
    val refreshing = state.syncing || (one.refresh && !one.waiting)
    LaunchedEffect(scanned, refreshing) {
        if (scanned && !refreshing) {
            delay(3200)
            scanned = false
        }
    }
    val board = tasks.inbox
    val (history, activeTasks) = remember(board, now) {
        board.tasks.partition { it.task.inHistory(now) }
    }
    val (review, pending) = remember(activeTasks) { activeTasks.partition { it.task.review.isNotBlank() } }
    var reviewExpanded by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val reviewOpen = reviewExpanded ?: (review.size <= 3 || pending.isEmpty())
    val unread = remember(board.messages) { board.messages.count { group -> group.any { !it.isRead } } }
    val options = listOf("待办", "通知", "公告")
    val position by animateFloatAsState(tab.toFloat(), Motion.paging, label = "分类切换")
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    CompositionLocalProvider(LocalSelection provides manager) {
        ScrollableScreen("待办&通知", compact, bottom = 112.dp, scroll = scroll, onSearch = onSearch, sticky = {
            val shade = scheme.onSurface
            Box(Modifier.fillMaxWidth().height(50.dp).background(scheme.surfaceContainer, CircleShape)
                .padding(4.dp).selectableGroup()) {
                Box(Modifier.fillMaxWidth(1f / options.size).fillMaxHeight()
                    .graphicsLayer { translationX = size.width * position }
                    .background(shade.copy(alpha = if (isSystemInDarkTheme()) .15f else .075f), CircleShape))
                Row(Modifier.fillMaxSize()) {
                    options.forEachIndexed { index, name ->
                        val active = index == tab
                        val count = when (index) { 0 -> activeTasks.size; 1 -> unread; else -> 0 }
                        Box(Modifier.weight(1f).fillMaxHeight().semantics { role = Role.Tab; selected = active }
                            .press { if (!active) { onFilterChange(); tab = index } }, contentAlignment = Alignment.Center) {
                            Text(if (count > 0) "$name  $count" else name, style = fonts.body2, color = shade,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        }) {
            val partial = state.syncState?.lastErrorCategory in setOf("FEEDS_PARTIAL","FEEDS_FAILED") ||
                one.status.isNotEmpty() || state.syncState?.requiresReauth == true
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val label = when {
                    refreshing -> "正在刷新"
                    details -> "收起同步详情"
                    one.needsUser -> "1 系统待验证"
                    partial -> "部分来源需检查"
                    scanned -> "已请求补读"
                    else -> "同步详情"
                }
                Row(Modifier.weight(1f).press { details = !details }.padding(4.dp, 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = if (partial && !refreshing) scheme.primary else scheme.onSurfaceVariantSummary,
                        style = fonts.footnote1)
                    val angle by animateFloatAsState(if (details) -90f else 90f, Motion.paging, label = "同步详情")
                    Icon(MiuixIcons.ChevronForward, null, Modifier.size(16.dp).rotate(angle),
                        tint = scheme.onSurfaceVariantSummary)
                }
                Box(Modifier.size(44.dp).background(scheme.surfaceContainer, CircleShape).press(enabled = !refreshing) {
                    scanned = true
                    refreshDeviceNotices(context)
                    if (state.connected) onSync()
                    if (one.needsUser) details = true
                    else if (onePrefs(context).contains("account")) {
                        if (one.online) one.refresh = true else {
                            one.retryOnReconnect = true
                            one.status = "等待网络连接"
                        }
                    } else if (tab == 2) details = true
                }, contentAlignment = Alignment.Center) {
                    if (refreshing) InfiniteProgressIndicator(size = 18.dp)
                    else Icon(Icons.Filled.Refresh, "刷新全部来源", Modifier.size(21.dp), tint = scheme.onSurface)
                }
                AnimatedVisibility(tab == 0,
                    enter = expandHorizontally(Motion.settle(), expandFrom = Alignment.End) + fadeIn(Motion.settle()),
                    exit = shrinkHorizontally(Motion.release(), shrinkTowards = Alignment.End) + fadeOut(Motion.release())) {
                    HyperChip("添加", icon = Icons.Filled.Add, action = ChipAction.Primary, enabled = tab == 0) { tasks.edit(Todo()) }
                }
            }
            if (one.needsUser) {
                ActionCard("1 系统", one.status, "去验证") { actions.onSchool(null) }
            }
            RevealRows(details) {
                Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))) {
                    ActionCard("Canvas", canvasHealth(state), if (state.connected) "管理" else "连接", onClick = onOpenCanvasSettings)
                    if (!one.needsUser) ActionCard("1 系统", one.status.ifBlank { if (one.last > 0) "上次更新 " + formatNoticeTime(one.last) else "尚未连接" },
                        "打开") { actions.onSchool(null) }
                    val access = hasNotificationAccess(context)
                    for (source in PushSource.entries) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(source.label, Modifier.width(76.dp), color = scheme.onSurface, style = fonts.body2)
                            Text(pushStatus(source, pushSettings(context).getBoolean(source.packageName,false), access),
                                style = fonts.body2, color = scheme.onSurfaceVariantSummary)
                        }
                    }
                    Text("在「我的 → 通知管理 → 通知监听」选择应用。刷新只补读通知栏仍可见的消息。", Modifier.padding(16.dp),
                        style = fonts.footnote1, color = scheme.onSurfaceVariantSummary)
                }
                state.message?.let { NoticeMessageCard(it, onDismissMessage) }
            }
            // Drive the content and indicator from one interruptible movement. No fade on first layout.
            Column(Modifier.fillMaxWidth().graphicsLayer {
                val distance = (tab - position).coerceIn(-1f, 1f)
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                alpha = 1f - .24f * kotlin.math.abs(distance)
                translationX = distance * 14.dp.toPx()
            }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == 0) {
                    @Composable fun Card(row: TaskRow) {
                        TodoCard(row, now) {
                            when {
                                row.assignment != null -> onOpenAssignment(row.assignment.remoteId)
                                row.notices.isNotEmpty() -> onOpenNotice(row.notices.last())
                                else -> tasks.edit(row.task)
                            }
                        }
                    }
                    AnimatedVisibility(review.isNotEmpty(), enter = rowsEnter(), exit = rowsExit()) {
                        Column {
                            FoldableSectionHeader("待确认", "${review.size} 项", reviewOpen) { reviewExpanded = !reviewOpen }
                            RevealRows(reviewOpen) { TaskRows(board.tasks, review) { Card(it) } }
                        }
                    }
                    AnimatedVisibility(activeTasks.isEmpty() && !state.loading, enter = rowsEnter(), exit = rowsExit()) {
                        NoticeInfoCard("暂无待办", "")
                    }
                    AnimatedVisibility(pending.isNotEmpty(), enter = rowsEnter(), exit = rowsExit()) {
                        Column {
                            FoldableSectionHeader("未完成", "${pending.size} 项", expanded) { expanded = !expanded }
                            RevealRows(expanded) {
                                var limit by remember { mutableIntStateOf(30) }
                                TaskRows(board.tasks, pending.take(limit)) { Card(it) }
                                if (pending.size > limit) HyperChip("显示更多", Modifier.fillMaxWidth()) { limit += 30 }
                            }
                        }
                    }
                    AnimatedVisibility(history.isNotEmpty(), enter = rowsEnter(), exit = rowsExit()) {
                        Column {
                            FoldableSectionHeader(if (history.any { it.task.cancelled }) "历史 · 已完成、过期或取消" else "已完成与已过期", "${history.size} 项", historyOpen) { historyOpen = !historyOpen }
                            RevealRows(historyOpen) {
                                var limit by remember { mutableIntStateOf(25) }
                                TaskRows(board.tasks.asReversed(), history.asReversed().take(limit)) { Card(it) }
                                if (history.size > limit) HyperChip("显示更多", Modifier.fillMaxWidth()) { limit += 25 }
                            }
                        }
                    }
                    if (!state.loading && !state.connected && !details) HyperChip("连接 Canvas 订阅", click = onOpenCanvasSettings)
                } else key(tab) {
                    val school = tab == 2
                    val groups = remember(school, actions.school, board.messages) {
                        if (school) actions.school.map { listOf(it) } else board.messages
                    }
                    val representatives = remember(groups, actions.flags) { groups.associateBy { group ->
                        group.lastOrNull { actions.flag(it)?.savedAt != null } ?: group.last()
                    } }
                    val current = remember(representatives) { representatives.map { (item, group) -> item.copy(isRead = group.all { it.isRead }) } }
                    val byId = remember(representatives) { representatives.entries.associate { it.key.identity to it.value } }
                    fun pinned(n: NoticeEntity) = if (school && !n.recent(now)) false
                        else actions.flag(n)?.pinnedAt != null || if (school) n.courseId == "pinned" else n.matchesAny(actions.keywords)
                    val visible = remember(current, byId, actions.flags, actions.keywords, manager.savedOnly, now) { current.filter { !manager.savedOnly || actions.flag(it)?.savedAt != null }
                        .sortedWith(compareByDescending<NoticeEntity> { pinned(it) }
                            .thenByDescending { byId.getValue(it.identity).last().postedAtEpochMs }) }
                    val (historyMessages, recent) = remember(visible, manager.savedOnly, now, actions.flags, actions.keywords) { visible.partition {
                        !school && !manager.savedOnly && !pinned(it) && !it.recent(now)
                    } }
                    MessageControls(manager, visible, actions)
                    var historyOpen by rememberSaveable { mutableStateOf(false) }
                    var limit by remember(manager.savedOnly) { mutableIntStateOf(30) }
                    @Composable fun Message(item: NoticeEntity) {
                        val group = byId.getValue(item.identity)
                        val sources = group.map { it.platform() }.distinct().joinToString("、")
                        key(item.identity) {
                            NoticeRow(item, { onOpenNotice(item) }, sources = sources, pinned = pinned(item))
                        }
                    }
                    if (school && !onePrefs(context).contains("account")) {
                        HyperChip("连接 1 系统", action = ChipAction.Primary) { actions.onSchool(null) }
                    }
                    if (visible.isEmpty() && !state.loading) NoticeInfoCard(
                        if (manager.savedOnly) "暂无收藏" else if (school) "暂无公告" else "暂无通知",
                        if (school) "仅置顶近 30 天的公告，其余按发布日期排序。" else "作业、会议和讲座会归入待办。")
                    recent.take(limit).forEach { Message(it) }
                    if (recent.size > limit) HyperChip("显示更多", Modifier.fillMaxWidth()) { limit += 30 }
                    if (historyMessages.isNotEmpty()) {
                        FoldableSectionHeader("历史通知", "${historyMessages.size} 条", historyOpen) { historyOpen = !historyOpen }
                        RevealRows(historyOpen) {
                            var count by remember { mutableIntStateOf(30) }
                            historyMessages.take(count).forEach { Message(it) }
                            if (historyMessages.size > count) HyperChip("显示更多", Modifier.fillMaxWidth()) { count += 30 }
                        }
                    }
                }
            }
        }
    }
}

// Keep a moved row in its old slot only for the duration of its exit. Removed records
// (including an account switch) disappear immediately. Never retain a copy of their contents.
@Composable
private fun TaskRows(all: List<TaskRow>, visible: List<TaskRow>, card: @Composable (TaskRow) -> Unit) {
    val ids = visible.mapTo(hashSetOf()) { it.task.id }
    val mounted = remember { mutableStateMapOf<String, Unit>() }
    val firstLayout = remember { mutableStateOf(true) }
    SideEffect { firstLayout.value = false }
    Column {
        for (row in all) {
            val id = row.task.id
            val show = id in ids
            if (!show && id !in mounted) continue
            key(id) {
                val state = remember { MutableTransitionState(firstLayout.value) }
                state.targetState = show
                AnimatedVisibility(state, enter = rowsEnter(), exit = rowsExit()) {
                    DisposableEffect(id) {
                        mounted[id] = Unit
                        onDispose { mounted.remove(id) }
                    }
                    Box(Modifier.pageInput(show).padding(top = 12.dp)) {
                        card(row)
                    }
                }
            }
        }
    }
}

private fun rowsEnter() = expandVertically(Motion.settle(), expandFrom = Alignment.Top) + fadeIn(Motion.settle())
private fun rowsExit() = shrinkVertically(Motion.release(), shrinkTowards = Alignment.Top) + fadeOut(Motion.release())

@Composable
private fun RevealRows(visible: Boolean, rows: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = rowsEnter(),
        exit = rowsExit(),
    ) {
        Column(Modifier.fillMaxWidth().pageInput(visible), verticalArrangement = Arrangement.spacedBy(12.dp)) { rows() }
    }
}

@Composable
private fun NoticeInfoCard(title: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
        if (detail.isNotBlank()) Text(detail, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
    }
}

@Composable
private fun NoticeMessageCard(message: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            message,
            Modifier.weight(1f),
            color = scheme.onSurface,
            style = fonts.footnote1,
        )
        HyperChip("知道了", click = onDismiss)
    }
}

@Composable
private fun NoticeRow(notice: NoticeEntity, onClick: () -> Unit, sources: String, pinned: Boolean) {
    val manager = LocalSelection.current
    val actions = LocalNoticeActions.current
    val unmatched = notice.identity in LocalTasks.current.inbox.unmatched
    val flag = actions.flag(notice)
    val selected = notice.identity in manager.selected || actions.reading == notice.identity
    val highlight by animateFloatAsState(if (selected) .12f else 0f, Motion.release(), label = "通知选中")
    val unread by animateFloatAsState(if (notice.isRead) 0f else 1f, Motion.release(), label = "未读标记")
    val description = buildString {
        if (!notice.isRead) append("未读，")
        append(notice.title)
        append("，")
        append(notice.courseName)
        append("，")
        append(formatNoticeTime(notice.postedAtEpochMs).let { if (notice.sourceId == ONE_SOURCE_ID) it.substringBefore(" ") else it })
    }
    Row(
        Modifier.fillMaxWidth()
            .background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .background(scheme.primary.copy(alpha = highlight), RoundedCornerShape(20.dp))
            .pointerInput(notice.identity, notice.isRead) {
                var distance = 0f
                detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                    if (distance < -60.dp.toPx()) actions.onChange(listOf(notice), if (notice.isRead) "未读" else "已读")
                }) { _, amount -> distance += amount }
            }
            .press(longClick = { manager.toggle(notice) }) {
                if (manager.selected.isEmpty()) onClick() else manager.toggle(notice)
            }
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.padding(top = 6.dp).size(7.dp).background(
                scheme.onSurface.copy(alpha = unread),
                CircleShape,
            ),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                if (notice.sourceId == ONE_SOURCE_ID) formatNoticeTime(notice.postedAtEpochMs).substringBefore(" ")
                else listOfNotNull(sources, notice.courseName.takeIf { notice.sourceId != DEVICE_SOURCE },
                    formatNoticeTime(notice.postedAtEpochMs)).joinToString(" · "),
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                (if (unmatched) "待核对 · " else "") + (if (pinned) "置顶 · " else "") + (if (flag?.savedAt != null) "★ " else "") + notice.title,
                color = scheme.onSurface,
                style = fonts.body1,
                fontWeight = if (notice.isRead) FontWeight.Medium else FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (notice.summary.isNotBlank()) {
                Text(
                    notice.summary,
                    color = scheme.onSurfaceVariantSummary,
                    style = fonts.footnote1,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun assignmentDeadlineLabel(dueAtEpochMs: Long?, nowEpochMs: Long): String {
    if (dueAtEpochMs == null) return "未设截止时间"
    val diff = dueAtEpochMs - nowEpochMs
    if (diff <= 0L) return "已截止"
    if (diff < 60_000L) return "剩余不足 1 分钟"
    val minutes = diff / 60_000
    return buildString {
        append("剩余")
        if (minutes >= 1440) append(" ${minutes / 1440} 天")
        if (minutes / 60 % 24 > 0) append(" ${minutes / 60 % 24} 小时")
        if (minutes % 60 > 0) append(" ${minutes % 60} 分钟")
    }
}

internal fun assignmentSubmissionLabel(
    assignment: AssignmentEntity,
    nowEpochMs: Long = System.currentTimeMillis(),
): String? = when {
    assignment.excused == true -> "已免交"
    assignment.submissionState in setOf("graded", "pending_review", "submitted") &&
        !assignment.completedByCanvas(nowEpochMs) -> "未提交"
    assignment.submittedAtEpochMs != null -> "已提交"
    assignment.submissionState == "graded" -> "已评分"
    assignment.submissionState == "pending_review" -> "待审核"
    assignment.submissionState == "submitted" -> "已提交"
    assignment.submissionState == "unsubmitted" -> "未提交"
    assignment.submissionState == null -> "提交状态未知"
    else -> null
}

private fun formatPoints(points: Double?): String? {
    if (points == null) return null
    return if (points % 1.0 == 0.0) "${points.toInt()} 分" else "$points 分"
}

private fun submissionTypeLabel(raw: String): String = when (raw) {
    "online_quiz" -> "在线测验"
    "online_upload" -> "文件上传"
    "online_text_entry" -> "在线文本"
    "on_paper" -> "纸面提交"
    "external_tool" -> "外部工具"
    "discussion_topic" -> "讨论"
    "media_recording" -> "媒体录制"
    "student_annotation" -> "学生批注"
    "none" -> "无提交"
    else -> raw
}

private fun submissionTypeLabels(raw: String): String =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString("、") { submissionTypeLabel(it) }

internal fun assignmentCompleted(
    assignment: AssignmentEntity,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean {
    return assignment.completedByCanvas(nowEpochMs) ||
        (assignment.locallyCompleted && assignment.dueAtEpochMs == null)
}

@Composable
private fun FoldableSectionHeader(title: String, count: String, expanded: Boolean, onToggle: () -> Unit) {
    val rotation by animateFloatAsState(
        if (expanded) 90f else 0f,
        animationSpec = Motion.paging,
        label = "通知分组箭头",
    )
    Row(
        Modifier.fillMaxWidth()
            .semantics {
                heading()
                role = Role.Button
                stateDescription = if (expanded) "已展开" else "已折叠"
            }
            .press(click = onToggle)
            .background(scheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f),
            color = scheme.onSurface,
            style = fonts.body1,
            fontWeight = FontWeight.Medium,
        )
        if (count.isNotBlank()) Text(count, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        Icon(MiuixIcons.ChevronForward, null, Modifier.size(19.dp).rotate(rotation),
            tint = scheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun AssignmentDetailPage(
    assignment: AssignmentEntity,
    onClose: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var openFailed by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(assignment.remoteId) {
        while (true) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    SecondaryScreen("作业详情", onClose, horizontal = 16.dp, compactTitle = true) {
        val row = LocalTasks.current.inbox.byAssignment[assignment.accountKey to assignment.remoteId]
        val due = assignment.dueAtEpochMs
        val originalDeadline = due?.let {
            if (assignment.submissionTypes == "date_only") formatNoticeTime(it).substringBefore(" ") else formatNoticeTime(it)
        } ?: "未设截止时间"
        val status = assignmentSubmissionLabel(assignment, now)
        val title = row?.task?.title ?: assignment.title
        DetailTitle(title.removeSuffix(" [${assignment.courseName}]"), "Canvas · " + assignment.courseName)
        if (row != null) TaskSummary(row, status, now)
        else NoticeInfoCard(originalDeadline, status.orEmpty())
        if (assignment.description.isNotBlank()) Text(assignment.description, style = fonts.body1, color = scheme.onSurface)
        val meta = buildList {
            if (row?.task?.edited == true) {
                if (row.task.title != assignment.title) add(assignment.title)
                add("原截止时间  $originalDeadline")
            }
            assignment.unlockAtEpochMs?.let { add("开放  " + formatNoticeTime(it)) }
            assignment.lockAtEpochMs?.let { add("锁定  " + formatNoticeTime(it)) }
            formatPoints(assignment.pointsPossible)?.let { add(it) }
            if (assignment.omitFromFinalGrade) add("不计入总评")
            if (assignment.submissionTypes != "date_only")
                submissionTypeLabels(assignment.submissionTypes).takeIf(String::isNotBlank)?.let { add(it) }
        }
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))) {
            if (meta.isNotEmpty()) {
                var expanded by rememberSaveable(assignment.remoteId) { mutableStateOf(false) }
                ActionCard("作业信息", "", if (expanded) "收起" else "展开") { expanded = !expanded }
                AnimatedVisibility(expanded) {
                    Text(meta.joinToString("\n"), Modifier.padding(16.dp, 8.dp, 16.dp, 16.dp),
                        style = fonts.body2, color = scheme.onSurfaceVariantSummary)
                }
            }
            SuperArrow("打开原文", enabled = CanvasUrlPolicy.isAllowedWebUrl(assignment.originalUrl) ||
                assignment.originalUrl == "${CanvasUrlPolicy.ORIGIN}/calendar", onClick = {
                openFailed = runCatching { uriHandler.openUri(assignment.originalUrl) }.isFailure
            })
        }
        if (row != null && (row.notices.isNotEmpty() || row.changes.isNotEmpty())) Evidence(row)
        if (openFailed) {
            Text(
                "无法打开对应应用，请检查是否已安装。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
internal fun NoticeDetailPage(
    notice: NoticeEntity,
    onClose: () -> Unit,
    onToggleRead: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val device = notice.sourceId == DEVICE_SOURCE
    val school = notice.sourceId == ONE_SOURCE_ID
    val actions = LocalNoticeActions.current
    var openFailed by remember { mutableStateOf(false) }
    val row = if (school) null else LocalTasks.current.inbox.byNotice[notice.identity]
    val title = if (row != null) "待办详情" else if (device) "通知详情" else "公告详情"
    SecondaryScreen(title, onClose, horizontal = 16.dp, compactTitle = true) {
        val date = formatNoticeTime(notice.postedAtEpochMs)
        val source = listOfNotNull(if (device || school) notice.courseName else "Canvas · " + notice.courseName,
            notice.author, if (school) date.substringBefore(" ") else date).filter(String::isNotBlank).joinToString(" · ")
        DetailTitle(row?.task?.title ?: notice.title, source)
        if (row != null) TaskSummary(row)
        if (notice.body.isNotBlank() && notice.body != (row?.task?.title ?: notice.title) && notice.body != row?.task?.note)
            Text(notice.body, color = scheme.onSurface, style = fonts.body1)
        if (!school) Evidence(row, notice)
        var correction by remember(notice.identity) { mutableStateOf(false) }
        if (correction) CorrectionDialog(notice, { correction = false }, onClose)
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))) {
            SuperArrow(if (device) "打开${notice.courseName}" else "打开原文",
                enabled = school || device || CanvasUrlPolicy.isAllowedWebUrl(notice.originalUrl),
                onClick = {
                    openFailed = false
                    if (school) actions.onSchool(notice)
                    else if (device) openFailed = !openDeviceNotice(context, notice)
                    else openFailed = runCatching { uriHandler.openUri(notice.originalUrl) }.isFailure
                })
            if (!school) SuperArrow(if (row == null) "转为待办或纠错" else "识别纠错", onClick = { correction = true })
            SuperArrow(if (notice.isRead) "标为未读" else "标为已读", onClick = onToggleRead)
        }
        if (openFailed) {
            Text(
                if (device) "无法打开${notice.courseName}，请确认应用已安装。" else "无法打开系统浏览器，请检查是否有可用的浏览器。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
        }
        Spacer(Modifier.size(24.dp))
    }
}
@Composable
private fun DetailTitle(title: String, source: String) {
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = scheme.onSurface, style = fonts.title2, fontWeight = FontWeight.Medium)
        Text(source, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
    }
}

@Composable
private fun TaskSummary(row: TaskRow, submission: String? = null, now: Long = System.currentTimeMillis()) {
    val tasks = LocalTasks.current
    val task = row.task
    val status = when {
        task.cancelled -> "已取消"
        task.review.isNotBlank() -> task.review
        task.done && submission != null && row.assignment?.completedByCanvas(now) != true -> "本机已完成 · $submission"
        task.done -> submission ?: "已完成"
        else -> submission ?: task.kind
    }
    val schedule = when {
        task.day == null -> if (task.event) "时间待定" else "未设截止时间"
        else -> listOfNotNull(task.day, task.time, task.end?.takeIf { task.event }?.let { "– $it" },
            "截止".takeUnless { task.event }).joinToString(" ")
    }
    top.yukonga.miuix.kmp.basic.Card(Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(schedule, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
            val countdown = if (!task.done && !task.cancelled && !task.event && task.time != null)
                task.epoch?.let { assignmentDeadlineLabel(it, now) } else null
            Text(listOfNotNull(status, countdown).joinToString(" · "), color = scheme.primary, style = fonts.body2)
            if (task.place.isNotBlank()) Text(task.place, style = fonts.body2)
            if (task.note.isNotBlank()) Text(task.note, style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val canToggle = !task.cancelled && task.review.isBlank() && row.assignment?.completedByCanvas(now) != true
                HyperChip(when {
                    task.cancelled -> "编辑并恢复"
                    task.review.isNotBlank() -> "核对待办"
                    else -> "编辑待办"
                }, Modifier.weight(1f), if (canToggle) ChipAction.Neutral else ChipAction.Primary) { tasks.edit(task) }
                if (canToggle) HyperChip(if (task.done) "撤销完成" else "标记完成", Modifier.weight(1f),
                    if (task.done) ChipAction.Neutral else ChipAction.Primary) { tasks.toggle(row) }
            }
        }
    }
}
