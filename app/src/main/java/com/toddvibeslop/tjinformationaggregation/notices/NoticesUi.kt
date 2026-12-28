package com.toddvibeslop.tjinformationaggregation.notices

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import com.toddvibeslop.tjinformationaggregation.ActionCard
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.selected
import com.toddvibeslop.tjinformationaggregation.Motion
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import com.toddvibeslop.tjinformationaggregation.openCourseApp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import com.toddvibeslop.tjinformationaggregation.SecondaryScreen
import com.toddvibeslop.tjinformationaggregation.ScrollableScreen
import com.toddvibeslop.tjinformationaggregation.ChipAction
import com.toddvibeslop.tjinformationaggregation.HyperChip
import com.toddvibeslop.tjinformationaggregation.fonts
import com.toddvibeslop.tjinformationaggregation.press
import com.toddvibeslop.tjinformationaggregation.scheme
import com.toddvibeslop.tjinformationaggregation.notices.data.AssignmentEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeEntity
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticeSyncEntity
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
    deviceNotices: List<NoticeEntity>,
    onSync: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenNotice: (NoticeEntity) -> Unit,
    onOpenAssignment: (String) -> Unit,
    onOpenCanvasSettings: () -> Unit,
    onInitialize: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    LaunchedEffect(Unit) { onInitialize() }
    var selectedSource by rememberSaveable { mutableStateOf<String?>(null) }
    val actions = LocalNoticeActions.current
    val context = LocalContext.current
    LaunchedEffect(actions.channel) {
        if (actions.channel != null) selectedSource = actions.channel.takeIf { it == ONE_SOURCE_ID }
    }
    var showAssignments by rememberSaveable { mutableStateOf(actions.channel != CANVAS_SOURCE_ID) }
    LaunchedEffect(actions.channel) { if (actions.channel != null) showAssignments = actions.channel == "deadline" }
    var collapsedSections by rememberSaveable {
        mutableStateOf(arrayListOf("announcements:read", "assignments:history"))
    }
    val toggleSection: (String) -> Unit = { id ->
        collapsedSections = ArrayList(
            if (id in collapsedSections) collapsedSections - id else collapsedSections + id,
        )
    }
    val current = when (selectedSource) {
        ONE_SOURCE_ID -> actions.school
        null -> state.notices
        else -> deviceNotices.filter { it.courseId == selectedSource }
    }
    val important = remember(current, actions.keywords) {
        current.filter { it.matchesAny(actions.keywords) }.mapTo(hashSetOf()) { it.identity }
    }
    val sorted = current.sortedWith(compareByDescending<NoticeEntity> { actions.flag(it)?.pinnedAt ?: 0L }
        .thenByDescending { it.sourceId == ONE_SOURCE_ID && it.courseId == "pinned" }
        .thenByDescending { it.postedAtEpochMs })
    val manager = remember(selectedSource) { MessageSelection() }
    val visible = if (manager.savedOnly) sorted.filter { actions.flag(it)?.savedAt != null } else sorted
    val unreadNoticeCount = remember(state.notices) { state.notices.count { !it.isRead } }
    val cutoff = System.currentTimeMillis() - 30L * 86400000L
    val (pins, ordinary) = visible.partition { actions.flag(it)?.pinnedAt != null || it.identity in important }
    val (history, recent) = ordinary.partition {
        actions.reading != it.identity && !manager.savedOnly && (it.isRead || it.postedAtEpochMs < cutoff) &&
            actions.flag(it)?.pinnedAt == null && it.courseId != "pinned"
    }
    val historyKey = "history:" + selectedSource
    var expandedHistory by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val showHistory = historyKey in expandedHistory
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.assignments) {
        while (state.assignments.isNotEmpty()) {
            now = System.currentTimeMillis()
            delay(60_000)
        }
    }
    val sections = remember(state.assignments, now) { assignmentSections(state.assignments, now) }
    val pendingCount = sections.filterNot { it.history }.sumOf { it.items.size }
    LaunchedEffect(state.message) {
        if (state.message?.startsWith("同步完成") == true) {
            delay(3000)
            onDismissMessage()
        }
    }
    val scroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    val positions = remember { mutableMapOf<String?, Int>() }
    LaunchedEffect(selectedSource) {
        scroll.scrollTo(positions[selectedSource] ?: 0)
        snapshotFlow { scroll.value }.collect { positions[selectedSource] = it }
    }
    CompositionLocalProvider(LocalSelection provides manager) {
    val sources = PushSource.entries
    ScrollableScreen("通知", compact, bottom = 112.dp, scroll = scroll, onSearch = onSearch, sticky = {
        val options = listOf(null) + sources.map { it.packageName } + ONE_SOURCE_ID
        val position by animateFloatAsState(
            options.indexOfFirst { it == selectedSource }.coerceAtLeast(0).toFloat(),
            Motion.paging, label = "通知来源高亮",
        )
        val shade = scheme.onSurface
        val dark = isSystemInDarkTheme()
        val wide = LocalConfiguration.current.screenWidthDp < 370 || LocalDensity.current.fontScale > 1.15f
        val horizontal = rememberScrollState()
        LaunchedEffect(selectedSource, wide) {
            if (wide) horizontal.animateScrollTo((horizontal.maxValue * options.indexOf(selectedSource) / 3).coerceAtLeast(0))
        }
        Box(Modifier.fillMaxWidth().then(if (wide) Modifier.horizontalScroll(horizontal) else Modifier)) {
        Box(Modifier.then(if (wide) Modifier.width(480.dp) else Modifier.fillMaxWidth()).height(52.dp).background(scheme.surfaceContainer, CircleShape)
            .padding(4.dp).selectableGroup()) {
            Box(Modifier.fillMaxWidth(1f / options.size).fillMaxHeight()
                .graphicsLayer { translationX = size.width * position }
                .background(shade.copy(alpha = if (dark) .15f else .075f), CircleShape))
            Row(Modifier.fillMaxSize()) {
                options.forEach { source ->
                    val active = selectedSource == source
                    val unread = if (source == null) unreadNoticeCount else (deviceNotices + actions.school).count {
                        (it.courseId == source || it.sourceId == source) && !it.isRead
                    }
                    val name = if (source == ONE_SOURCE_ID) "教务公告" else sources.firstOrNull { it.packageName == source }?.label ?: "Canvas"
                    Box(Modifier.weight(1f).fillMaxHeight()
                        .semantics { role = Role.Tab; selected = active }
                        .press { if (selectedSource != source) onFilterChange(); selectedSource = source }, contentAlignment = Alignment.Center) {
                        Text(if (unread > 0 && source != ONE_SOURCE_ID) "$name ·" else name, style = fonts.footnote1,
                            color = shade, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1)
                    }
                }
            }
        }
        }
    }) {
        if (selectedSource == ONE_SOURCE_ID) {
            val last = actions.oneStatus.last
            OneRefresh(actions, showCard = true)
            if (last == 0L && !actions.oneStatus.refresh) NoticeInfoCard("尚未同步", "点刷新读取教务公告")
            else if (last > 0L && current.isEmpty()) NoticeInfoCard("暂无公告", "最近 30 天和置顶公告")
        }
        val source = sources.firstOrNull { it.packageName == selectedSource }
        if (source != null) key(source) { DeviceStatus(source) }
        if (selectedSource != null || !showAssignments) MessageControls(manager, current, actions)
        if (selectedSource != null) pins.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
        if (selectedSource == ONE_SOURCE_ID) {
            recent.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
        }
        if (source != null) {
            if (visible.isEmpty()) {
                Text(if (manager.savedOnly) "暂无收藏" else "暂无已保存的通知",
                    color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            } else {
                recent.groupBy { pushCategory(it.title, it.body) }.forEach { (label, group) ->
                    val key = source.packageName + label
                    FoldableSectionHeader(label, group.size.toString(), key !in collapsedSections) { toggleSection(key) }
                    if (key !in collapsedSections) group.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
                }
            }
        }
        if (selectedSource != null) {
            if (history.isNotEmpty()) {
                FoldableSectionHeader("历史通知", "${history.size} 条", showHistory) {
                    expandedHistory = ArrayList(if (showHistory) expandedHistory - historyKey else expandedHistory + historyKey)
                }
                if (showHistory) history.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
            }
            return@ScrollableScreen
        }
        if (state.loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 72.dp), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator(size = 26.dp)
            }
        } else if (!state.connected) {
            NoticeInfoCard(
                "Canvas 作业与公告",
                "连接后可查看课程公告和作业截止时间。",
            )
            HyperChip(
                label = "连接 Canvas 订阅",
                action = ChipAction.Primary,
                click = onOpenCanvasSettings,
            )
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
        } else {
            CanvasStatusCard(state, onSync, onOpenCanvasSettings)
            val sync = state.syncState
            sync?.lastSuccessAtEpochMs?.let { Text("上次更新 " + formatNoticeTime(it), style = fonts.footnote1, color = scheme.onSurfaceVariantSummary) }
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip(
                    label = if (pendingCount > 0) "作业 $pendingCount" else "作业",
                    action = if (showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { if (!showAssignments) onFilterChange(); showAssignments = true },
                )
                HyperChip(
                    label = if (unreadNoticeCount > 0) "公告 $unreadNoticeCount" else "公告",
                    action = if (!showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { if (showAssignments) onFilterChange(); showAssignments = false },
                )
            }
            if (showAssignments) {
                if (state.assignments.isEmpty()) {
                    NoticeInfoCard(
                        "暂无 Canvas 作业",
                        if (state.syncing) "正在同步，请稍候。" else "点右上角同步图标读取作业名称、截止时间和提交状态。",
                    )
                } else {
                    AssignmentList(sections, now, collapsedSections, toggleSection, onOpenAssignment)
                }
            } else {
                pins.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
                if (manager.savedOnly) ordinary.forEach { item -> NoticeRow(item, { onOpenNotice(item) }) }
                else if (ordinary.isNotEmpty() || pins.isEmpty()) AnnouncementList(ordinary, collapsedSections, toggleSection, onOpenNotice)
            }
        }
    }
    }
}

@Composable
private fun DeviceStatus(source: PushSource) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var access by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        enabled = pushSettings(context).getBoolean(source.packageName, false)
        access = hasNotificationAccess(context)
    }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            refreshDeviceNotices(context, source)
            delay(1500)
            refreshing = false
        }
    }
    Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(source.label, color = scheme.onSurface, style = fonts.body1)
            val status = when {
                !enabled -> "请在「我的 → 通知管理」开启监听"
                refreshing -> if (connected) "正在检查通知栏" else "正在请求系统重连"
                access && !connected && com.toddvibeslop.tjinformationaggregation.xiaomiDevice -> "未连接 · 请允许聚·济自启动后刷新"
                else -> pushStatus(source, enabled, access)
            }
            Text(status, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        if (enabled && access) {
            Box(Modifier.size(44.dp).press(enabled = !refreshing) { refreshing = true },
                contentAlignment = Alignment.Center) {
                if (refreshing) InfiniteProgressIndicator(size = 18.dp)
                else Icon(Icons.Filled.Refresh, "刷新${source.label}通知", Modifier.size(22.dp), tint = scheme.onSurface)
            }
        }
        if (enabled && (!connected || !access) && !refreshing) {
            if (access && com.toddvibeslop.tjinformationaggregation.xiaomiDevice) {
                HyperChip("自启动") { com.toddvibeslop.tjinformationaggregation.openAutoStart(context) }
            } else HyperChip("授权设置") {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }
        }
    }
}

@Composable
private fun CanvasStatusCard(state: NoticesUiState, onSync: () -> Unit, onOpenSettings: () -> Unit) {
    val requiresReauth = state.syncState?.lastErrorCategory?.startsWith("FEEDS") != true
    val dotColor = when {
        requiresReauth || state.syncState.requiresReauth || state.syncState.lastErrorCategory == "FEEDS_FAILED" -> Color(0xFFD14343)
        state.syncState.lastErrorCategory == "FEEDS_PARTIAL" -> Color(0xFFE39627)
        else -> Color(0xFF22A06B)
    }
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(dotColor, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text("Canvas", color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                requiresReauth -> "需要连接订阅"
                state.syncState.requiresReauth -> "需验证网页登录"
                state.syncState.lastErrorCategory == "FEEDS_FAILED" -> "同步失败"
                state.syncState.lastErrorCategory == "FEEDS_PARTIAL" -> "部分更新"
                else -> "每 6 小时同步"
            },
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Spacer(Modifier.weight(1f))
        if (requiresReauth) {
            HyperChip("连接订阅", action = ChipAction.Primary, click = onOpenSettings)
        }
        Box(
            Modifier.size(44.dp).press(enabled = !state.syncing, click = onSync)
                .semantics {
                    role = Role.Button
                    contentDescription = if (state.syncing) "正在同步" else "立即同步"
                },
            contentAlignment = Alignment.Center,
        ) {
            if (state.syncing) {
                InfiniteProgressIndicator(size = 18.dp)
            } else {
                Icon(
                    Icons.Filled.Refresh,
                    null,
                    Modifier.size(22.dp),
                    tint = scheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun NoticeInfoCard(title: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
        Text(detail, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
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
private fun NoticeRow(notice: NoticeEntity, onClick: () -> Unit, embedded: Boolean = false) {
    val manager = LocalSelection.current
    val actions = LocalNoticeActions.current
    val flag = actions.flag(notice)
    val selected = notice.identity in manager.selected || actions.reading == notice.identity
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
            .then(if (embedded) Modifier else Modifier.background(scheme.surfaceContainer, RoundedCornerShape(20.dp)))
            .background(if (selected) scheme.primary.copy(alpha = .12f) else Color.Transparent, RoundedCornerShape(20.dp))
            .pointerInput(notice.identity, notice.isRead) {
                var distance = 0f
                detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                    if (distance < -60.dp.toPx()) actions.onChange(listOf(notice), if (notice.isRead) "未读" else "已读")
                }) { _, amount -> distance += amount }
            }
            .press(longClick = { manager.toggle(notice) }) {
                if (manager.selected.isEmpty()) onClick() else manager.toggle(notice)
            }
            .padding(horizontal = 16.dp, vertical = if (embedded) 11.dp else 16.dp)
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.padding(top = 6.dp).size(7.dp).background(
                if (notice.isRead) Color.Transparent else scheme.onSurface,
                CircleShape,
            ),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                if (notice.sourceId == ONE_SOURCE_ID) (if (notice.courseId == "pinned") "置顶 · " else "") + formatNoticeTime(notice.postedAtEpochMs).substringBefore(" ") else if (embedded) formatNoticeTime(notice.postedAtEpochMs) else "${notice.courseName} · ${formatNoticeTime(notice.postedAtEpochMs)}",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                (if (flag?.pinnedAt != null) "置顶 · " else if (notice.matchesAny(actions.keywords)) "关键词置顶 · " else "") + (if (flag?.savedAt != null) "★ " else "") + notice.title,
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
private fun AnnouncementList(
    notices: List<NoticeEntity>,
    collapsedSections: Collection<String>,
    toggleSection: (String) -> Unit,
    onOpen: (NoticeEntity) -> Unit,
) {
    val actions = LocalNoticeActions.current
    val (unread, read) = notices.partition {
        actions.reading == it.identity || actions.flag(it)?.pinnedAt != null || (!it.isRead && it.postedAtEpochMs >= System.currentTimeMillis() - 30L * 86400000L)
    }
    val byCourse = remember(unread) {
        unread.groupBy { it.courseId }.toList().sortedWith(
            compareByDescending<Pair<String, List<NoticeEntity>>> { it.second.size }
                .thenBy { it.second.firstOrNull()?.courseName.orEmpty() },
        )
    }
    if (notices.isEmpty()) {
        NoticeInfoCard("暂无 Canvas 公告", "同步后的公告保存在本机，断网时仍可查看。")
    }
    byCourse.forEach { (courseId, courseNotices) ->
        val sectionId = "announcements:$courseId"
        val expanded = sectionId !in collapsedSections
        val title = courseNotices.first().courseName.ifBlank { "其他 Canvas 公告" }
        Column(
            Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp))
                .padding(vertical = 4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().press(click = { toggleSection(sectionId) })
                    .semantics {
                        heading()
                        role = Role.Button
                        stateDescription = if (expanded) "已展开" else "已折叠"
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title,
                    Modifier.weight(1f),
                    color = scheme.onSurface,
                    style = fonts.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("${courseNotices.count { !it.isRead }} 未读", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
                val rotation by animateFloatAsState(
                    if (expanded) 90f else 0f,
                    animationSpec = tween(150),
                    label = "公告学科折叠箭头",
                )
                Icon(
                    MiuixIcons.ChevronForward,
                    null,
                    Modifier.size(19.dp).rotate(rotation),
                    tint = scheme.onSurfaceVariantSummary,
                )
            }
            if (expanded) {
                courseNotices.forEachIndexed { index, notice ->
                    if (index > 0) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.onSurface.copy(alpha = .06f)))
                    }
                    NoticeRow(notice, { onOpen(notice) }, embedded = true)
                }
            }
        }
    }
    if (read.isNotEmpty()) {
        val readId = "announcements:read"
        val readExpanded = readId !in collapsedSections
        FoldableSectionHeader("历史通知", "${read.size} 条", readExpanded) { toggleSection(readId) }
        if (readExpanded) {
            read.forEach { notice -> NoticeRow(notice, onClick = { onOpen(notice) }) }
        }
    }
}

private data class AssignmentSection(
    val id: String,
    val title: String,
    val items: List<AssignmentEntity>,
    val history: Boolean = false,
)

private fun assignmentSections(assignments: List<AssignmentEntity>, now: Long): List<AssignmentSection> {
    val pending = mutableListOf<AssignmentEntity>()
    val history = mutableListOf<AssignmentEntity>()
    for (assignment in assignments) {
        val due = assignment.dueAtEpochMs
        when {
            assignmentCompleted(assignment, now) || (due != null && due < now) -> history += assignment
            else -> pending += assignment
        }
    }
    return listOf(
        AssignmentSection("assignments:pending", "未完成", pending.sortedWith(
            compareBy<AssignmentEntity> { it.dueAtEpochMs ?: Long.MAX_VALUE }.thenBy { it.title },
        )),
        AssignmentSection("assignments:history", "历史作业", history.sortedWith(
            compareByDescending<AssignmentEntity> { it.dueAtEpochMs ?: Long.MIN_VALUE }.thenBy { it.title },
        ), history = true),
    )
}

@Composable
private fun AssignmentList(
    sections: List<AssignmentSection>,
    now: Long,
    collapsedSections: Collection<String>,
    toggleSection: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    for ((id, title, items, history) in sections) {
        if (items.isEmpty()) continue
        val expanded = id !in collapsedSections
        FoldableSectionHeader(title, if (history) "" else "${items.size} 项", expanded) { toggleSection(id) }
        if (expanded) {
            items.forEach { AssignmentRow(it, now, history = history, onOpen) }
        }
    }
}

@Composable
private fun FoldableSectionHeader(title: String, count: String, expanded: Boolean, onToggle: () -> Unit) {
    val rotation by animateFloatAsState(
        if (expanded) 90f else 0f,
        animationSpec = tween(150),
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
private fun AssignmentRow(
    assignment: AssignmentEntity,
    nowEpochMs: Long,
    history: Boolean,
    onOpen: (String) -> Unit,
) {
    val due = assignment.dueAtEpochMs
    val completed = assignmentCompleted(assignment, nowEpochMs)
    val upcoming = !history && due != null
    val dark = isSystemInDarkTheme()
    val accent = when {
        !upcoming -> null
        assignment.submissionTypes != "date_only" && due - nowEpochMs <= 7_200_000L ->
            if (dark) Color(0xFFFF9999) else Color(0xFFBC2933)
        due - nowEpochMs <= 86_400_000L -> if (dark) Color(0xFFFFB585) else Color(0xFFA24716)
        else -> if (dark) Color(0xFF98C2FF) else Color(0xFF175CB8)
    }
    val dotColor = if (history) {
        if (completed) Color(0xFF22A06B) else Color(0xFFD14343)
    } else null
    val deadline = when {
        due != null && assignment.submissionTypes == "date_only" -> formatNoticeTime(due).substringBefore(" ") + " 截止 · 仅有日期"
        due != null -> "${formatNoticeTime(due)} 截止 · ${assignmentDeadlineLabel(due, nowEpochMs)}"
        assignment.lockAtEpochMs != null -> "未设截止时间 · 锁定 ${formatNoticeTime(assignment.lockAtEpochMs)}"
        else -> "未设截止时间"
    }
    val meta = buildList {
        add(when {
            assignment.locallyCompleted -> "本机已完成"
            history && !completed && assignment.submissionState == "unsubmitted" -> "超时未交"
            else -> assignmentSubmissionLabel(assignment, nowEpochMs) ?: "提交状态未知"
        })
        add(assignment.courseName)
        formatPoints(assignment.pointsPossible)?.let { add(it) }
    }.joinToString(" · ")
    val description = buildString {
        if (history) append(if (completed) "已完成，" else if (assignment.submissionState == null) "已截止，提交状态未知，" else "超时未交，")
        append(assignment.title)
        append("，")
        append(assignment.courseName)
        append("，")
        append(deadline)
    }
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .press(click = { onOpen(assignment.remoteId) }).padding(16.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.Top,
    ) {
        if (dotColor != null) {
            Box(Modifier.padding(top = 7.dp, end = 8.dp).size(8.dp).background(dotColor, CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                meta,
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                assignment.title,
                color = scheme.onSurface,
                style = fonts.body1,
                fontWeight = if (upcoming) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                deadline,
                modifier = if (accent == null) Modifier else Modifier
                    .background(accent.copy(alpha = .10f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = accent ?: scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                fontWeight = if (upcoming) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

@Composable
internal fun AssignmentDetailPage(
    assignment: AssignmentEntity,
    onSetCompleted: (Boolean) -> Unit,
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
        Text(
            assignment.title,
            color = scheme.onSurface,
            style = fonts.title2,
            fontWeight = FontWeight.Medium,
        )
        Text("Canvas · ${assignment.courseName}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        val due = assignment.dueAtEpochMs
        Text(
            if (due != null && assignment.submissionTypes == "date_only") {
                formatNoticeTime(due).substringBefore(" ") + " 截止 · 日历未提供具体时间"
            } else if (due != null) {
                "${formatNoticeTime(due)} 截止 · ${assignmentDeadlineLabel(due, now)}"
            } else {
                "未设截止时间"
            },
            color = scheme.onSurface,
            style = fonts.body1,
            fontWeight = FontWeight.Medium,
        )
        if (assignment.canMarkComplete()) {
            if (assignment.locallyCompleted) {
                Text("已在本机标记完成", color = Color(0xFF22A06B), style = fonts.footnote1)
            }
            HyperChip(
                label = if (assignment.locallyCompleted) "撤销完成" else "标记完成",
                action = if (assignment.locallyCompleted) ChipAction.Neutral else ChipAction.Primary,
                click = { onSetCompleted(!assignment.locallyCompleted) },
            )
            Text("仅在本机记录，不会向 Canvas 提交作业。", color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1)
        }
        assignment.unlockAtEpochMs?.let {
            Text("开放时间：${formatNoticeTime(it)}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        assignment.lockAtEpochMs?.let {
            Text("锁定时间：${formatNoticeTime(it)}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        val meta = buildList {
            formatPoints(assignment.pointsPossible)?.let { add(it) }
            assignmentSubmissionLabel(assignment, now)?.let { add("提交状态：$it") }
            if (assignment.omitFromFinalGrade) add("不计入总评")
            if (assignment.submissionTypes != "date_only") submissionTypeLabels(assignment.submissionTypes).takeIf { it.isNotBlank() }?.let { add(it) }
        }
        if (meta.isNotEmpty()) {
            Text(meta.joinToString(" · "), color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        Text(
            assignment.description.ifBlank { "该作业没有文字说明，请打开原文查看。" },
            color = scheme.onSurface,
            style = fonts.body1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HyperChip(
                label = "打开原文",
                action = ChipAction.Primary,
                enabled = CanvasUrlPolicy.isAllowedWebUrl(assignment.originalUrl) ||
                    assignment.originalUrl == "${CanvasUrlPolicy.ORIGIN}/calendar",
                click = {
                    openFailed = false
                    runCatching { uriHandler.openUri(assignment.originalUrl) }
                        .onFailure { openFailed = true }
                },
            )
        }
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
    SecondaryScreen(if (device) "通知详情" else "公告详情", onClose, horizontal = 16.dp, compactTitle = true) {
        Text(
            notice.title,
            color = scheme.onSurface,
            style = fonts.title2,
            fontWeight = FontWeight.Medium,
        )
        Text(
            (if (device || school) notice.courseName else "Canvas · ${notice.courseName}") +
                (notice.author?.let { " · $it" } ?: ""),
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            if (school) formatNoticeTime(notice.postedAtEpochMs).substringBefore(" ") else formatNoticeTime(notice.postedAtEpochMs),
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            notice.body.ifBlank { if (school) "列表仅提供标题和发布日期。请打开原文查看正文及附件。" else if (device) "请在原应用查看完整消息。" else "该公告没有正文，请打开原文查看。" },
            color = scheme.onSurface,
            style = fonts.body1,
        )
        if (!device && !school) Text(
            "附件和完整排版请打开原文查看。",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HyperChip(
                label = if (device) "打开${notice.courseName}" else "打开原文",
                action = ChipAction.Primary,
                enabled = school || device || CanvasUrlPolicy.isAllowedWebUrl(notice.originalUrl),
                click = {
                    openFailed = false
                    if (school) actions.onSchool(notice)
                    else if (device) openFailed = !openDeviceNotice(context, notice)
                    else runCatching { uriHandler.openUri(notice.originalUrl) }
                        .onFailure { openFailed = true }
                },
            )
            HyperChip(
                label = if (notice.isRead) "标为未读" else "标为已读",
                click = onToggleRead,
            )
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