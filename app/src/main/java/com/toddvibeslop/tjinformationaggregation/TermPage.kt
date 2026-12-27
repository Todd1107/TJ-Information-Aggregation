package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.notices.formatNoticeTime
import com.toddvibeslop.tjinformationaggregation.school.data.*
import com.toddvibeslop.tjinformationaggregation.school.model.Term
import kotlinx.coroutines.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun TermPage(term: Term, onSelect: suspend (Term) -> Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val terms = remember(term) { TermCatalog(context, term.accountKey).terms().sortedByDescending { it.firstMonday } }
    var creating by rememberSaveable { mutableStateOf(false) }
    var browsing by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    fun commit(next: Term?) {
        if (busy) return
        busy = true
        message = "正在保存本学期记录…"
        scope.launch {
            try {
                LocalArchive(context, term).capture()
                message = when {
                    next == null -> "本学期记录已归档"
                    onSelect(next) -> ""
                    else -> "切换失败，原学期已保留"
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "归档失败，请检查存储空间后重试" }
            finally { busy = false }
        }
    }
    val selected = terms.firstOrNull { it.id == browsing }
    Box(Modifier.fillMaxSize()) {
        SecondaryScreen("学期与归档", { if (!busy) close() }) {
            SettingsSection("当前学期") {
                ActionCard(term.name, "${term.firstMonday} 开始 · 共 ${term.totalWeeks} 周", "查看") {
                    if (!busy) { message = ""; browsing = term.id }
                }
                ActionCard("归档当前学期", "保留本学期课表、考试、个人日程，并保存本机作业和通知的只读副本") { commit(null) }
            }
            if (message.isNotEmpty()) Text(message, color = scheme.onSurfaceVariantSummary)
            if (terms.size > 1) SettingsSection("其他学期") {
                for (other in terms.filterNot { it.id == term.id }) {
                    ActionCard(other.name, "${other.firstMonday} 开始 · 查看归档或切换学期") {
                        if (!busy) { message = ""; browsing = other.id }
                    }
                }
            }
            HyperChip("新建学期", Modifier.fillMaxWidth(), ChipAction.Primary, enabled = !busy) {
                message = ""
                creating = true
            }
            Text("仅手动切换。切换前自动归档，原有课表和调课记录按学期保留。通知按发布日期、作业按截止日期归档，无截止日期时按首次同步日期。切换不改变在线订阅。",
                color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        }
        SecondaryPage(creating) {
            CreateTerm(term, terms, busy, message, { if (!busy) creating = false }) { commit(it) }
        }
        SecondaryDestination(selected, "学期记录") { item ->
            BrowseArchive(item, item.id == term.id, busy, message,
                { if (!busy) browsing = null }, { commit(item) })
        }
    }
}

@Composable
private fun StepRow(label: String, value: Int, bounds: IntRange, set: (Int) -> Unit) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = scheme.onSurface)
        HyperChip("−", enabled = value > bounds.first) { set(value-1) }
        Box(Modifier.width(58.dp), contentAlignment = Alignment.Center) { Text(value.toString(), color = scheme.onSurface) }
        HyperChip("＋", enabled = value < bounds.last) { set(value+1) }
    }
}

@Composable
private fun CreateTerm(active: Term, terms: List<Term>, busy: Boolean, message: String, close: () -> Unit, save: (Term) -> Unit) {
    val nextSemester = if (active.id.endsWith("-1")) 2 else 1
    var year by rememberSaveable { mutableIntStateOf(active.firstMondayDate().year.coerceAtMost(2099)) }
    var semester by rememberSaveable { mutableIntStateOf(nextSemester) }
    var teaching by rememberSaveable { mutableIntStateOf(16) }
    var exams by rememberSaveable { mutableIntStateOf(2) }
    var pick by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var verifyWeeks by rememberSaveable { mutableStateOf(false) }
    var monday by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val calendarYear = year + semester - 1
    val first = LocalDate.of(calendarYear, 1, 1)
    val candidate = monday?.takeIf { it.year == calendarYear }?.let { manualTerm(active.accountKey, year, semester, it, teaching, exams) }
    val existing = terms.firstOrNull { it.id == "$year-${year+1}-$semester" }
    if (pick) CalendarSheet("选择第一周周一",
        monday ?: LocalDate.of(calendarYear, if (semester == 1) 9 else 2, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)),
        first, first.plusYears(1).minusDays(1), mondayOnly = true) {
        if (it != null) monday = it
        pick = false
    }
    SecondaryScreen("新建学期", close) {
        CalendarImporter(busy || reading, { reading = it }) { draft ->
            year = draft.year
            semester = draft.semester
            monday = draft.monday
            teaching = draft.teaching ?: 16
            exams = draft.exams ?: 2
            verifyWeeks = draft.teaching == null || draft.exams == null
        }
        SettingsSection("$year–${year+1} 学年 · 第 $semester 学期") {
            StepRow("起始学年", year, 2000..2099) { year = it; monday = null }
            StepRow("学期", semester, 1..2) { semester = it; monday = null }
            ActionCard("第一周周一", monday?.toString() ?: "请按学校校历选择日期") { pick = true }
            StepRow("教学周", teaching, 1..24) { teaching = it }
            StepRow("考试周", exams, 0..4) { exams = it }
        }
        Text(when {
            existing == active -> "这是当前学期，已有日程保持不变。"
            existing != null && existing != candidate -> "该学期已存在，请从学期列表查看，已有校历不会被覆盖。"
            existing != null -> "与已有学期一致，可直接切回并恢复该学期日程。"
            verifyWeeks -> "部分周数使用了默认值，请先对照校历确认。"
            candidate == null -> "请核对开学日期与教学周数。创建后会切换到新学期，课程和考试需另行导入。"
            else -> "共 ${candidate.totalWeeks} 周，至 ${candidate.mondayOfWeek(candidate.totalWeeks).plusDays(6)}。请核对后切换。"
        }, color = scheme.onSurfaceVariantSummary)
        if (message.isNotEmpty()) Text(message, color = scheme.onSurface)
        if (verifyWeeks) HyperChip("已核对教学周和考试周", enabled = !busy && !reading) { verifyWeeks = false }
        HyperChip("归档并切换", Modifier.fillMaxWidth(), ChipAction.Primary,
            enabled = candidate != null && existing != active && (existing == null || existing == candidate) &&
                !busy && !reading && !verifyWeeks) {
            candidate?.let(save)
        }
    }
}

@Composable
private fun BrowseArchive(term: Term, current: Boolean, busy: Boolean, message: String, close: () -> Unit, select: () -> Unit) {
    val context = LocalContext.current
    var schedule by remember(term) { mutableStateOf<ScheduleDisplay?>(null) }
    var archive by remember(term) { mutableStateOf<TermArchive?>(null) }
    var failed by remember(term) { mutableStateOf(false) }
    var tab by rememberSaveable(term.id) { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(term) {
        try {
            val data = withContext(Dispatchers.IO) {
                val store = LocalArchive(context, term)
                store.schedule() to store.read()
            }
            schedule = data.first
            archive = data.second
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    SecondaryScreen("学期记录", close) {
        Text(term.name, color = scheme.onSurface, style = fonts.title3)
        Text(archive?.let { "最近归档 " + formatNoticeTime(it.saved) } ?: "日程已保留，通知和作业尚未归档",
            color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        if (!current) HyperChip(if (confirm) "确认归档当前学期并切换" else "切换到此学期",
            Modifier.fillMaxWidth(), ChipAction.Primary, enabled = !busy) {
            if (confirm) select() else confirm = true
        }
        if (message.isNotBlank()) Text(message, color = scheme.onSurfaceVariantSummary)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("日程", "作业", "通知").forEachIndexed { i, label ->
                HyperChip(label, action = if (tab == i) ChipAction.Primary else ChipAction.Neutral) { tab = i }
            }
        }
        val plan = schedule
        if (plan == null) Text(if (failed) "读取失败" else "读取中…", color = scheme.onSurfaceVariantSummary)
        else if (tab == 0) {
            var week by rememberSaveable(term.id) { mutableIntStateOf(plan.homeWeek) }
            SettingsSection("周次与安排") {
                StepRow("查看周次", week, 1..term.totalWeeks) { week = it }
                val days = plan.entriesByWeek[week].orEmpty()
                for ((day, entries) in days.toSortedMap()) {
                    val date = term.mondayOfWeek(week).plusDays(day-1L)
                    entries.sortedBy { it.startMinute }.forEach {
                        Text("$date  ${it.time}\n${it.title}  ${it.room}", Modifier.padding(14.dp), color = scheme.onSurface)
                    }
                }
                val exams = plan.examsByWeek[week].orEmpty()
                for (exam in exams) Text("考试 · ${exam.courseName}\n${exam.startsAt().toLocalDate()}  ${exam.startsAt().toLocalTime()} – ${exam.endsAt().toLocalTime()}  ${exam.location}",
                    Modifier.padding(14.dp), color = scheme.onSurface)
                if (days.isEmpty() && exams.isEmpty()) Text("这周没有安排", Modifier.padding(16.dp), color = scheme.onSurfaceVariantSummary)
            }
        } else {
            val rows = archive?.rows.orEmpty().filter { it.task == (tab == 1) }
            var count by remember(tab) { mutableIntStateOf(20) }
            if (rows.isEmpty()) Text("暂无归档记录", color = scheme.onSurfaceVariantSummary)
            for (row in rows.take(count)) key(row.key) {
                var open by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().press { open = !open }.background(scheme.surfaceContainer,
                    RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.detail, color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
                    Text(row.title, color = scheme.onSurface)
                    if (open) Text(row.body.ifBlank { "没有缓存正文" }, color = scheme.onSurfaceVariantSummary)
                }
            }
            if (rows.size > count) HyperChip("显示更多") { count += 20 }
        }
    }
}
