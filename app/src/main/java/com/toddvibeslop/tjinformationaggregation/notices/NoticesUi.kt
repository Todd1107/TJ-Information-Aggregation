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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
    onConnect: (String) -> Unit,
    onSync: () -> Unit,
    onRemoveCredential: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenNotice: (String) -> Unit,
    onOpenAssignment: (String) -> Unit,
    onDismissMessage: () -> Unit,
) {
    var token by remember { mutableStateOf("") }
    var tokenEntryExpanded by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var showAssignments by rememberSaveable { mutableStateOf(false) }
    var collapsedSections by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val toggleSection: (String) -> Unit = { id ->
        collapsedSections = ArrayList(
            if (id in collapsedSections) collapsedSections - id else collapsedSections + id,
        )
    }
    val topPadding = if (compact) 56.dp else 124.dp
    val tokenEntryVisible = state.connected && (tokenEntryExpanded || state.syncState?.requiresReauth == true)

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = topPadding, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 72.dp), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator(size = 26.dp)
            }
        } else if (!state.connected) {
            NoticeInfoCard(
                "Canvas 通知",
                "使用你个人的 Canvas 访问令牌，读取本人课程的公告。这是独立集成，不代表学校或 Canvas 官方批准。",
            )
            TokenEntryCard(
                token = token,
                onTokenChange = { token = it },
                syncing = state.syncing,
                isReplacement = false,
                onConnect = {
                    val submitted = token.trim()
                    if (submitted.isNotEmpty()) {
                        onConnect(submitted)
                        token = ""
                    }
                },
            )
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
        } else {
            CanvasStatusCard(state)
            state.message?.let { NoticeMessageCard(it, onDismissMessage) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HyperChip(
                    label = "公告 ${state.notices.size}",
                    action = if (!showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { showAssignments = false },
                )
                HyperChip(
                    label = "作业 ${state.assignments.size}",
                    action = if (showAssignments) ChipAction.Primary else ChipAction.Neutral,
                    click = { showAssignments = true },
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HyperChip(
                    label = if (state.syncing) "正在同步…" else "立即同步",
                    action = ChipAction.Primary,
                    enabled = !state.syncing,
                    click = onSync,
                )
                if (!showAssignments && state.notices.any { !it.isRead }) {
                    HyperChip("全部已读", enabled = !state.syncing, click = onMarkAllRead)
                }
                HyperChip(
                    label = if (tokenEntryExpanded) "收起管理" else "令牌管理",
                    enabled = !state.syncing,
                    click = {
                        tokenEntryExpanded = !tokenEntryExpanded
                        confirmRemove = false
                    },
                )
            }
            if (tokenEntryVisible) {
                TokenEntryCard(
                    token = token,
                    onTokenChange = { token = it },
                    syncing = state.syncing,
                    isReplacement = true,
                    onConnect = {
                        val submitted = token.trim()
                        if (submitted.isNotEmpty()) {
                            onConnect(submitted)
                            token = ""
                        }
                    },
                )
            }
            if (tokenEntryExpanded) {
                if (confirmRemove) {
                    NoticeInfoCard(
                        "移除 Canvas 访问令牌？",
                        "将删除本机 Canvas 通知、课程缓存和同步状态。课表、考试和其他数据不受影响。",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HyperChip("取消", click = { confirmRemove = false })
                        HyperChip(
                            "确认移除",
                            action = ChipAction.Destructive,
                            enabled = !state.syncing,
                            click = {
                                confirmRemove = false
                                tokenEntryExpanded = false
                                token = ""
                                onRemoveCredential()
                            },
                        )
                    }
                } else {
                    HyperChip(
                        "移除访问令牌",
                        action = ChipAction.Destructive,
                        enabled = !state.syncing,
                        click = { confirmRemove = true },
                    )
                }
            }
            if (showAssignments) {
                if (state.assignments.isEmpty()) {
                    NoticeInfoCard(
                        "暂无 Canvas 作业",
                        if (state.syncing) "正在同步，请稍候。" else "点“立即同步”读取作业名称、截止时间和提交状态。",
                    )
                } else {
                    AssignmentList(state.assignments, collapsedSections, toggleSection, onOpenAssignment)
                }
            } else if (state.notices.isEmpty()) {
                NoticeInfoCard(
                    "暂无 Canvas 公告",
                    if (state.syncing) "正在同步，请稍候。" else "点“立即同步”读取课程公告。同步后的内容保存在本机，断网时仍可查看。",
                )
            } else {
                val byCourse = remember(state.notices) { state.notices.groupBy { it.courseId } }
                byCourse.forEach { (courseId, notices) ->
                    val sectionId = "announcements:$courseId"
                    val expanded = sectionId !in collapsedSections
                    val title = notices.first().courseName.ifBlank { "其他 Canvas 公告" }
                    val unread = notices.count { !it.isRead }
                    val count = "${notices.size} 条" + if (unread > 0) " · $unread 未读" else ""
                    FoldableSectionHeader(title, count, expanded) { toggleSection(sectionId) }
                    if (expanded) {
                        notices.forEach { notice -> NoticeRow(notice) { onOpenNotice(notice.remoteId) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun CanvasStatusCard(state: NoticesUiState) {
    val sync = state.syncState
    val unread = state.notices.count { !it.isRead }
    val now = System.currentTimeMillis()
    val upcomingAssignments = state.assignments.count { it.dueAtEpochMs?.let { due -> due >= now } == true }
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Canvas",
                color = scheme.onSurface,
                style = fonts.title3,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.width(10.dp))
            Text("已连接", color = scheme.onSurfaceVariantSummary, style = fonts.footnote2)
        }
        Text(
            "${state.courseCount} 门在修课程 · ${state.notices.size} 条公告 · ${state.assignments.size} 项作业",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            "$unread 条公告未读 · $upcomingAssignments 项作业即将截止",
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        Text(
            when {
                state.syncing -> "正在同步…"
                sync?.requiresReauth == true -> "需要重新输入访问令牌"
                sync?.lastErrorCategory != null ->
                    (sync.lastErrorMessage ?: "上次同步失败") +
                        (sync.lastSuccessAtEpochMs?.let { " · 上次成功 ${formatNoticeTime(it)}" } ?: "")
                sync?.lastSuccessAtEpochMs != null -> "上次成功：${formatNoticeTime(sync.lastSuccessAtEpochMs)}"
                else -> "尚未同步"
            },
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
    }
}

@Composable
private fun TokenEntryCard(
    token: String,
    onTokenChange: (String) -> Unit,
    syncing: Boolean,
    isReplacement: Boolean,
    onConnect: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            if (isReplacement) "更换 Canvas 访问令牌" else "连接 Canvas",
            color = scheme.onSurface,
            style = fonts.body1,
            fontWeight = FontWeight.Medium,
        )
        Text(
            if (isReplacement) {
                "验证成功后，旧 Canvas 本地数据会被清除，并建立新的本地分区。"
            } else {
                "粘贴个人访问令牌。令牌由 Android Keystore 加密后仅保存在本机，不写入日志或备份。"
            },
            color = scheme.onSurfaceVariantSummary,
            style = fonts.footnote1,
        )
        BasicTextField(
            value = token,
            onValueChange = onTokenChange,
            modifier = Modifier.fillMaxWidth()
                .background(scheme.surface, RoundedCornerShape(16.dp))
                .border(1.dp, scheme.onSurface.copy(alpha = .08f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 14.dp),
            textStyle = fonts.body1.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.onSurface),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (token.isEmpty()) {
                        Text("粘贴访问令牌", color = scheme.onSurfaceVariantSummary, style = fonts.body1)
                    }
                    inner()
                }
            },
        )
        HyperChip(
            label = if (syncing) "正在验证并同步…" else "保存并同步",
            action = ChipAction.Primary,
            enabled = !syncing && token.isNotBlank(),
            click = onConnect,
        )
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
private fun NoticeRow(notice: NoticeEntity, onClick: () -> Unit) {
    val description = buildString {
        if (!notice.isRead) append("未读，")
        append(notice.title)
        append("，")
        append(notice.courseName)
        append("，")
        append(formatNoticeTime(notice.postedAtEpochMs))
    }
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(20.dp))
            .press(click = onClick).padding(16.dp).semantics { contentDescription = description },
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
                "Canvas · ${notice.courseName} · ${formatNoticeTime(notice.postedAtEpochMs)}",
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

@Composable
private fun AssignmentList(
    assignments: List<AssignmentEntity>,
    collapsedSections: Collection<String>,
    toggleSection: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val now = remember(assignments) { System.currentTimeMillis() }
    val upcoming = assignments.filter { it.dueAtEpochMs?.let { due -> due >= now } == true }
        .sortedBy { it.dueAtEpochMs }
    val past = assignments.filter { it.dueAtEpochMs?.let { due -> due < now } == true }
        .sortedByDescending { it.dueAtEpochMs }
    val undated = assignments.filter { it.dueAtEpochMs == null }

    val sections = listOf(
        Triple("assignments:upcoming", "即将截止", upcoming),
        Triple("assignments:past", "已截止", past),
        Triple("assignments:undated", "未设截止时间", undated),
    )
    for ((id, title, items) in sections) {
        if (items.isEmpty()) continue
        val expanded = id !in collapsedSections
        FoldableSectionHeader(title, "${items.size} 项", expanded) { toggleSection(id) }
        if (expanded) {
            items.forEach { AssignmentRow(it, now, onOpen) }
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
private fun AssignmentRow(assignment: AssignmentEntity, nowEpochMs: Long, onOpen: (String) -> Unit) {
    val due = assignment.dueAtEpochMs
    val upcoming = due != null && due >= nowEpochMs
    val deadline = when {
        due != null -> "${formatNoticeTime(due)} 截止 · ${assignmentDeadlineLabel(due, nowEpochMs)}"
        assignment.lockAtEpochMs != null -> "未设截止时间 · 锁定 ${formatNoticeTime(assignment.lockAtEpochMs)}"
        else -> "未设截止时间"
    }
    val meta = buildList {
        add("Canvas")
        add(assignment.courseName)
        formatPoints(assignment.pointsPossible)?.let { add(it) }
        assignmentSubmissionLabel(assignment)?.let { add(it) }
    }.joinToString(" · ")
    val description = buildString {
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
        Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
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
        Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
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
