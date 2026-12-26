package com.toddvibeslop.tjinformationaggregation.notices

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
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
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward

private val noticeTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"))

internal fun formatNoticeTime(epochMs: Long): String =
    noticeTimeFormatter.format(Instant.ofEpochMilli(epochMs))

@Composable
internal fun NoticesPage(
    compact: Boolean,
    state: NoticesUiState,
    onSync: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenNotice: (String) -> Unit,
    onOpenAssignment: (String) -> Unit,
    onOpenCanvasSettings: () -> Unit,
    onInitialize: () -> Unit,
    onDismissMessage: () -> Unit,
) {
    LaunchedEffect(Unit) { onInitialize() }
    var showAssignments by rememberSaveable { mutableStateOf(true) }
    var collapsedSections by rememberSaveable {
        mutableStateOf(arrayListOf("announcements:read", "assignments:history"))
    }
    val toggleSection: (String) -> Unit = { id ->
        collapsedSections = ArrayList(
            if (id in collapsedSections) collapsedSections - id else collapsedSections + id,
        )
    }
    val topPadding = if (compact) 56.dp else 124.dp
    val unreadNoticeCount = remember(state.notices) { state.notices.count { !it.isRead } }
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
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(top = topPadding)
            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)
            .padding(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                label = "前往学校信息管理添加令牌",
                action = ChipAction.Primary,
                click = onOpenCanvasSettings,
            )
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
        } else {
            CanvasStatusCard(state, onSync, onOpenCanvasSettings)
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip(
                    label = if (pendingCount > 0) "作业 $pendingCount" else "作业",
                    action = if (showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { showAssignments = true },
                )
                HyperChip(
                    label = if (unreadNoticeCount > 0) "公告 $unreadNoticeCount" else "公告",
                    action = if (!showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { showAssignments = false },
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
                if (unreadNoticeCount > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        HyperChip("全部已读", enabled = !state.syncing, click = onMarkAllRead)
                    }
                }
                AnnouncementList(state.notices, collapsedSections, toggleSection, onOpenNotice)
            }
        }
    }
}

@Composable
private fun CanvasStatusCard(state: NoticesUiState, onSync: () -> Unit, onUpdateToken: () -> Unit) {
    val requiresReauth = state.syncState?.requiresReauth == true
    val dotColor = when {
        requiresReauth -> Color(0xFFD14343)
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
            if (requiresReauth) "需要重新验证" else "已连接",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Spacer(Modifier.weight(1f))
        if (requiresReauth) {
            HyperChip("更新令牌", action = ChipAction.Primary, click = onUpdateToken)
            return@Row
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
    val description = buildString {
        if (!notice.isRead) append("未读，")
        append(notice.title)
        append("，")
        append(notice.courseName)
        append("，")
        append(formatNoticeTime(notice.postedAtEpochMs))
    }
    Row(
        Modifier.fillMaxWidth()
            .then(if (embedded) Modifier else Modifier.background(scheme.surfaceContainer, RoundedCornerShape(20.dp)))
            .press(click = onClick)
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
                if (embedded) formatNoticeTime(notice.postedAtEpochMs) else "${notice.courseName} · ${formatNoticeTime(notice.postedAtEpochMs)}",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                notice.title,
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
    val minutes = ((diff + 59_999L) / 60_000L).coerceAtLeast(1L)
    return when {
        minutes < 60L -> "$minutes 分钟后截止"
        minutes < 24L * 60L -> "${(minutes + 59L) / 60L} 小时后截止"
        diff < 48L * 60L * 60L * 1000L -> "明天截止"
        else -> "${(diff + 24L * 60L * 60L * 1000L - 1L) / (24L * 60L * 60L * 1000L)} 天后截止"
    }
}

internal fun assignmentSubmissionLabel(assignment: AssignmentEntity): String? = when {
    assignment.excused == true -> "已免交"
    assignment.submittedAtEpochMs != null -> "已提交"
    assignment.submissionState == "unsubmitted" -> "未提交"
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
    if (assignment.excused == true || assignment.submittedAtEpochMs != null) return true
    if (assignment.submissionState !in setOf("submitted", "graded", "pending_review")) return false
    // Some Canvas quiz items report a terminal workflow state before the due date
    // while submitted_at is still null. Keep future deadlines visible for reminders.
    val due = assignment.dueAtEpochMs
    return due == null || due < nowEpochMs
}

@Composable
private fun AnnouncementList(
    notices: List<NoticeEntity>,
    collapsedSections: Collection<String>,
    toggleSection: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val (unread, read) = remember(notices) { notices.partition { !it.isRead } }
    val byCourse = remember(unread) {
        unread.groupBy { it.courseId }.toList().sortedWith(
            compareByDescending<Pair<String, List<NoticeEntity>>> { it.second.size }
                .thenBy { it.second.firstOrNull()?.courseName.orEmpty() },
        )
    }
    if (byCourse.isEmpty()) {
        NoticeInfoCard(
            if (read.isEmpty()) "暂无 Canvas 公告" else "公告已全部读完",
            if (read.isEmpty()) "点右上角同步图标读取课程公告。同步后的内容保存在本机，断网时仍可查看。"
            else "未读公告会按学科卡片展示；已读公告已自动收纳在下方。",
        )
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
                Text("${courseNotices.size} 未读", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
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
                    NoticeRow(notice, { onOpen(notice.remoteId) }, embedded = true)
                }
            }
        }
    }
    if (read.isNotEmpty()) {
        val readId = "announcements:read"
        val readExpanded = readId !in collapsedSections
        FoldableSectionHeader("已读公告", "", readExpanded) { toggleSection(readId) }
        if (readExpanded) {
            read.forEach { notice -> NoticeRow(notice, onClick = { onOpen(notice.remoteId) }) }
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
    val soonCutoff = now + 7L * 24L * 60L * 60L * 1000L
    val soon = mutableListOf<AssignmentEntity>()
    val later = mutableListOf<AssignmentEntity>()
    val undated = mutableListOf<AssignmentEntity>()
    val history = mutableListOf<AssignmentEntity>()
    for (assignment in assignments) {
        val due = assignment.dueAtEpochMs
        when {
            assignmentCompleted(assignment, now) || (due != null && due < now) -> history += assignment
            due == null -> undated += assignment
            due <= soonCutoff -> soon += assignment
            else -> later += assignment
        }
    }
    return listOf(
        AssignmentSection("assignments:soon", "7 天内截止", soon.sortedBy { it.dueAtEpochMs }),
        AssignmentSection("assignments:later", "以后截止", later.sortedBy { it.dueAtEpochMs }),
        AssignmentSection("assignments:undated", "未设截止时间", undated.sortedBy { it.title }),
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
        Text(count, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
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
    val upcoming = !history && due != null && due >= nowEpochMs
    val dotColor = if (history) {
        if (completed) Color(0xFF22A06B) else Color(0xFFD14343)
    } else null
    val deadline = when {
        due != null -> "${formatNoticeTime(due)} 截止 · ${assignmentDeadlineLabel(due, nowEpochMs)}"
        assignment.lockAtEpochMs != null -> "未设截止时间 · 锁定 ${formatNoticeTime(assignment.lockAtEpochMs)}"
        else -> "未设截止时间"
    }
    val meta = buildList {
        if (history) add(if (completed) "已完成" else "超时未交")
        add(assignment.courseName)
        formatPoints(assignment.pointsPossible)?.let { add(it) }
        if (!history) assignmentSubmissionLabel(assignment)?.let { add(it) }
    }.joinToString(" · ")
    val description = buildString {
        if (history) append(if (completed) "已完成，" else "超时未交，")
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
                color = if (upcoming) scheme.onSurface else scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
                fontWeight = if (upcoming) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

@Composable
internal fun AssignmentDetailPage(
    assignment: AssignmentEntity,
    onClose: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var openFailed by remember { mutableStateOf(false) }
    val now = remember(assignment.remoteId) { System.currentTimeMillis() }
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HyperChip("返回", icon = MiuixIcons.ChevronBackward, click = onClose)
        Text(
            assignment.title,
            color = scheme.onSurface,
            style = fonts.title2,
            fontWeight = FontWeight.Medium,
        )
        Text("Canvas · ${assignment.courseName}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        val due = assignment.dueAtEpochMs
        Text(
            if (due != null) {
                "${formatNoticeTime(due)} 截止 · ${assignmentDeadlineLabel(due, now)}"
            } else {
                "未设截止时间"
            },
            color = scheme.onSurface,
            style = fonts.body1,
            fontWeight = FontWeight.Medium,
        )
        assignment.unlockAtEpochMs?.let {
            Text("开放时间：${formatNoticeTime(it)}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        assignment.lockAtEpochMs?.let {
            Text("锁定时间：${formatNoticeTime(it)}", color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        val meta = buildList {
            formatPoints(assignment.pointsPossible)?.let { add(it) }
            assignmentSubmissionLabel(assignment)?.let { add("提交状态：$it") }
            if (assignment.omitFromFinalGrade) add("不计入总评")
            submissionTypeLabels(assignment.submissionTypes).takeIf { it.isNotBlank() }?.let { add(it) }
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
                enabled = CanvasUrlPolicy.isAllowedWebUrl(assignment.originalUrl),
                click = {
                    openFailed = false
                    runCatching { uriHandler.openUri(assignment.originalUrl) }
                        .onFailure { openFailed = true }
                },
            )
        }
        if (openFailed) {
            Text(
                "无法打开系统浏览器，请检查是否有可用的浏览器。",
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
    var openFailed by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HyperChip("返回", icon = MiuixIcons.ChevronBackward, click = onClose)
        Text(
            notice.title,
            color = scheme.onSurface,
            style = fonts.title2,
            fontWeight = FontWeight.Medium,
        )
        Text(
            "Canvas · ${notice.courseName}" +
                (notice.author?.let { " · $it" } ?: ""),
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            formatNoticeTime(notice.postedAtEpochMs),
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            notice.body.ifBlank { "该公告没有正文，请打开原文查看。" },
            color = scheme.onSurface,
            style = fonts.body1,
        )
        Text(
            "附件和完整排版请打开原文查看。",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HyperChip(
                label = "打开原文",
                action = ChipAction.Primary,
                enabled = CanvasUrlPolicy.isAllowedWebUrl(notice.originalUrl),
                click = {
                    openFailed = false
                    runCatching { uriHandler.openUri(notice.originalUrl) }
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
                "无法打开系统浏览器，请检查是否有可用的浏览器。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
        }
        Spacer(Modifier.size(24.dp))
    }
}
