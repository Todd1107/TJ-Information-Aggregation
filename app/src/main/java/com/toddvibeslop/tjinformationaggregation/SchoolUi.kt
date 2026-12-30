package com.toddvibeslop.tjinformationaggregation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.school.ImportState
import com.toddvibeslop.tjinformationaggregation.school.PendingImport
import com.toddvibeslop.tjinformationaggregation.school.importer.WeeksParser
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons

@Composable
internal fun SchoolManagementPage(
    onClose: () -> Unit,
    timetable: TimetableSnapshot?,
    exams: ExamSnapshot?,
    canUndoTimetable: Boolean,
    canUndoExams: Boolean,
    onLogin: () -> Unit,
    onVerifyLogin: () -> Unit,
    onImportTimetable: () -> Unit,
    onImportExam: () -> Unit,
    onUndoTimetable: () -> Unit,
    onUndoExams: () -> Unit,
    onOpenCanvasSettings: () -> Unit,
    onSwitchAccount: () -> Unit,
) {
    var accountExpanded by rememberSaveable { mutableStateOf(false) }
    var confirmSwitch by rememberSaveable { mutableStateOf(false) }
    SecondaryScreen("学校信息管理", onClose) {
        SettingsSection("教务系统") {
            ActionCard(
                title = "教务系统登录",
                detail = "",
                onClick = onLogin,
            )
            ActionCard(
                title = "导入课程",
                detail = timetable?.let {
                    "${it.term.name} · ${it.courses.size} 门课程 · ${it.meetings.size} 条安排"
                } ?: "尚未导入",
                onClick = onImportTimetable,
            )
            if (canUndoTimetable) {
                ActionCard(
                    title = "撤销课表导入",
                    detail = "恢复上一版课表",
                    onClick = onUndoTimetable,
                )
            }
            ActionCard(
                title = "导入考试",
                detail = exams?.let {
                    "${it.term.name} · ${it.exams.size} 场考试" +
                        if (it.examType.isNotBlank()) " · ${it.examType}" else ""
                } ?: "尚未导入",
                onClick = onImportExam,
            )
            if (canUndoExams) {
                ActionCard(
                    title = "撤销考试导入",
                    detail = "恢复上一版考试",
                    onClick = onUndoExams,
                )
            }
        }
        SchoolLoginSettings(onVerifyLogin)
        SettingsSection("课程平台") {
            ActionCard(
                title = "Canvas 通知",
                detail = "管理课程与日历订阅",
                onClick = onOpenCanvasSettings,
            )
        }
        HyperChip(if (accountExpanded) "收起账户管理" else "账户管理") {
            accountExpanded = !accountExpanded
            confirmSwitch = false
        }
        if (accountExpanded) {
            if (confirmSwitch) {
                InfoCard("要切换网页账户吗？", "将清除自动登录账号、密码和校内网页会话（含 Canvas）。原课表和考试仍保留。")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HyperChip("取消") { confirmSwitch = false }
                    HyperChip("确认切换", action = ChipAction.Destructive) {
                        confirmSwitch = false
                        accountExpanded = false
                        onSwitchAccount()
                    }
                }
            } else {
                HyperChip("切换网页账户") { confirmSwitch = true }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
        Text(detail, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
    }
}

@Composable
internal fun SettingsSection(label: String, content: @Composable ColumnScope.() -> Unit) {
    if (label.isNotBlank()) Text(label, Modifier.padding(start = 16.dp, top = 6.dp), style = fonts.footnote1,
        color = scheme.onSurfaceVariantSummary)
    top.yukonga.miuix.kmp.basic.Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, content = content)
}

@Composable
internal fun DisclosureArrow(expanded: Boolean, modifier: Modifier = Modifier.size(18.dp)) {
    val angle = animateFloatAsState(if (expanded) -90f else 90f, Motion.paging, label = "展开收起")
    Icon(MiuixIcons.ChevronForward, null, modifier.graphicsLayer { rotationZ = angle.value },
        tint = scheme.onSurfaceVariantSummary)
}

@Composable
internal fun ActionCard(
    title: String, detail: String, action: String? = null,
    thumbnail: (@Composable () -> Unit)? = null, onLongClick: (() -> Unit)? = null,
    expanded: Boolean? = null, navigate: Boolean = true, onClick: () -> Unit,
) {
    if (navigate && expanded == null && thumbnail == null && onLongClick == null && action == null) {
        top.yukonga.miuix.kmp.extra.SuperArrow(title, summary = detail.takeIf(String::isNotBlank), onClick = onClick)
        return
    }
    Row(
        Modifier.fillMaxWidth().semantics {
            role = Role.Button
            if (expanded != null) stateDescription = if (expanded) "已展开" else "已折叠"
        }.press(longClick = onLongClick, click = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        thumbnail?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
        if (action != null) {
            Text(action, color = scheme.onSurface, style = fonts.body2, fontWeight = FontWeight.Medium)
        }
        if (expanded != null) DisclosureArrow(expanded)
        else if (navigate) Icon(MiuixIcons.ChevronForward, null, Modifier.size(16.dp), tint = scheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun ImportPreviewOverlay(
    pending: PendingImport,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    Box(
        Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().navigationBarsPadding()
            .clickable(interactionSource = null, indication = null, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("确认导入", color = scheme.onSurface, style = fonts.title1, fontWeight = FontWeight.Medium)
            Text(
                when (pending) {
                    is PendingImport.Timetable -> "${pending.snapshot.term.name} · 课表"
                    is PendingImport.Exam -> "${pending.snapshot.term.name} · 考试"
                },
                color = scheme.onSurfaceVariantSummary,
                style = fonts.body2,
            )
            Column(
                Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (pending) {
                    is PendingImport.Timetable -> {
                        val diff = pending.comparison
                        SummaryRow("新增课程", diff.addedCourses.size.toString())
                        SummaryRow("删除课程", diff.removedCourses.size.toString())
                        SummaryRow("变更课程", diff.changedCourses.size.toString())
                        SummaryRow("新增安排", diff.addedMeetings.toString())
                        SummaryRow("删除安排", diff.removedMeetings.toString())
                        SummaryRow("时间冲突", diff.conflicts.size.toString())
                        diff.conflicts.take(3).forEach { conflict ->
                            Text(
                                "${conflict.first.courseName} × ${conflict.second.courseName} · ${WeeksParser.format(conflict.weeks)}",
                                color = scheme.onSurfaceVariantSummary,
                                style = fonts.footnote1,
                            )
                        }
                    }
                    is PendingImport.Exam -> {
                        val diff = pending.comparison
                        SummaryRow("新增考试", diff.added.toString())
                        SummaryRow("删除考试", diff.removed.toString())
                        SummaryRow("变更考试", diff.changed.toString())
                    }
                }
            }
            Text(
                "将替换本学期对应数据，可在「学校信息管理」撤销。",
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                HyperChip("取消", click = onCancel)
                val removesEntries = when (pending) {
                    is PendingImport.Timetable -> pending.comparison.removedCourses.isNotEmpty() ||
                        pending.comparison.removedMeetings > 0
                    is PendingImport.Exam -> pending.comparison.removed > 0
                }
                HyperChip(
                    "确认导入",
                    action = if (removesEntries) ChipAction.Destructive else ChipAction.Primary,
                    click = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        Text(value, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun ImportResultOverlay(state: ImportState, onDismiss: () -> Unit) {
    val message = when (state) {
        is ImportState.Completed -> state.message
        is ImportState.Failed -> state.message
        else -> return
    }
    val success = state is ImportState.Completed
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .25f)).systemBarsPadding()
            .clickable(interactionSource = null, indication = null, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 480.dp).padding(horizontal = 24.dp)
                .background(scheme.surfaceContainer, RoundedCornerShape(24.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (success) "导入完成" else "导入未完成",
                color = scheme.onSurface,
                style = fonts.title2,
                fontWeight = FontWeight.Medium,
            )
            Text(
                message,
                color = scheme.onSurfaceVariantSummary,
                style = fonts.body2,
                textAlign = TextAlign.Center,
            )
            HyperChip("知道了", action = ChipAction.Primary, click = onDismiss)
        }
    }
}

@Composable
internal fun ImportSubmittingOverlay() {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .25f)).systemBarsPadding()
            .clickable(interactionSource = null, indication = null, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "正在写入本地数据…",
            Modifier.background(scheme.surfaceContainer, RoundedCornerShape(20.dp)).padding(24.dp),
            color = scheme.onSurface,
            style = fonts.body1,
            fontWeight = FontWeight.Medium,
        )
    }
}