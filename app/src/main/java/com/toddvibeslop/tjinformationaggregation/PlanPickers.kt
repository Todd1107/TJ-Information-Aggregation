package com.toddvibeslop.tjinformationaggregation

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.WindowBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import top.yukonga.miuix.kmp.theme.miuixShape

internal enum class PlanField(val label: String) {
    Source("原上课日"), Target("选择日期"), Deadline("截止时间"), Start("开始时间"), End("结束时间"),
    First("开始节次"), Last("结束节次")
}

@Composable
internal fun PlanPicker(field: PlanField, item: Change, plan: ScheduleDisplay, done: (Change?) -> Unit) {
    var closing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Change?>(null) }
    fun finish(value: Change?) {
        if (!closing) {
            result = value
            closing = true
        }
    }
    WindowBottomSheet(show = !closing, backgroundColor = scheme.surface, cornerRadius = 32.dp,
        insideMargin = DpSize(16.dp, 8.dp), onDismissRequest = { finish(null) },
        onDismissFinished = { done(result) }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            when (field) {
                PlanField.Source, PlanField.Target -> DatePanel(item, plan, field == PlanField.Source, ::finish)
                else -> WheelPanel(field, item, plan, ::finish)
            }
        }
    }
}

@Composable
private fun DatePanel(item: Change, plan: ScheduleDisplay, source: Boolean, finish: (Change?) -> Unit) {
    val holiday = item.kind == ChangeKind.Holiday
    val label = when {
        holiday -> if (source) "放假开始" else "放假结束"
        source -> "原上课日"
        item.kind == ChangeKind.Transfer -> "补课日"
        else -> "选择日期"
    }
    val initial = LocalDate.parse(if (source) item.date else item.target)
    val lower = if (holiday && !source) LocalDate.parse(item.date) else plan.firstMonday
    val upper = plan.firstMonday.plusWeeks(plan.totalWeeks.toLong()).minusDays(1)
    CalendarPanel(label, initial, lower, upper, { "  ·  第 ${plan.week(it)} 周" }) { selected ->
        if (selected == null) finish(null) else {
            val day = selected.toString()
            finish(if (source) item.copy(date = day, target = if (holiday && day > item.target) day else item.target)
                else item.copy(target = day, date = if (item.kind == ChangeKind.Personal) day else item.date))
        }
    }
}

@Composable
internal fun CalendarSheet(label: String, initial: LocalDate, lower: LocalDate, upper: LocalDate,
                           mondayOnly: Boolean = false, done: (LocalDate?) -> Unit) {
    var closing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<LocalDate?>(null) }
    WindowBottomSheet(show = !closing, backgroundColor = scheme.surface, cornerRadius = 32.dp,
        insideMargin = DpSize(16.dp, 8.dp), onDismissRequest = { closing = true },
        onDismissFinished = { done(result) }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CalendarPanel(label, initial, lower, upper, { "" }, mondayOnly) { result = it; closing = true }
        }
    }
}

@Composable
private fun CalendarPanel(label: String, initial: LocalDate, lower: LocalDate, upper: LocalDate,
                          suffix: (LocalDate) -> String, mondayOnly: Boolean = false, finish: (LocalDate?) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(initial) }
    var month by rememberSaveable { mutableStateOf(YearMonth.from(initial)) }
    val today = LocalDate.now(campusZone)
    val format = remember { DateTimeFormatter.ofPattern("M 月 d 日 E", Locale.CHINA) }
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = fonts.title2, color = scheme.onSurface)
            HyperChip("关闭", icon = MiuixIcons.Close) { finish(null) }
        }
        Text(selected.format(format) + suffix(selected), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, miuixShape(24.dp)).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                HyperChip("上个月", icon = MiuixIcons.ChevronBackward, enabled = month > YearMonth.from(lower)) {
                    month = month.minusMonths(1)
                }
                AnimatedContent(month, transitionSpec = { monthTransition() }, label = "月份标题") {
                    Text("${it.year} 年 ${it.monthValue} 月", style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.SemiBold)
                }
                HyperChip("下个月", icon = MiuixIcons.ChevronForward, enabled = month < YearMonth.from(upper)) {
                    month = month.plusMonths(1)
                }
            }
            AnimatedContent(month, transitionSpec = { monthTransition() }, label = "月份日期") { current ->
                val first = current.atDay(1).dayOfWeek.value - 1
                Column {
                    for (week in -1..5) Row {
                        repeat(7) { day ->
                            val number = week * 7 + day - first + 1
                            val date = if (number in 1..current.lengthOfMonth()) current.atDay(number) else null
                            val enabled = date != null && date in lower..upper && (!mondayOnly || day == 0)
                            val active = date == selected
                            val fill by animateColorAsState(if (active) scheme.secondaryContainer else Color.Transparent, Motion.settle())
                            Box(Modifier.weight(1f).height(43.dp).then(if (enabled && current == month) Modifier.press {
                                selected = requireNotNull(date)
                            } else Modifier), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(38.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                                    val ink = when {
                                        week == -1 -> scheme.onSurfaceVariantSummary
                                        !enabled -> scheme.onSurface.copy(alpha = .23f)
                                        active -> Color.Black
                                        date == today -> scheme.primary
                                        else -> scheme.onSurface
                                    }
                                    Text(if (week == -1) "一二三四五六日"[day].toString() else date?.dayOfMonth?.toString().orEmpty(),
                                        color = ink, style = fonts.body2, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
        HyperChip("确定", Modifier.fillMaxWidth(), ChipAction.Primary, enabled = selected in lower..upper) {
            finish(selected)
        }
    }
}

@Composable
private fun WheelPanel(field: PlanField, item: Change, plan: ScheduleDisplay, finish: (Change?) -> Unit) {
    val slot = field == PlanField.First || field == PlanField.Last
    val start = field != PlanField.End && field != PlanField.Last
    val initial = if (start) item.startTime ?: plan.periods[item.first-1].first
        else item.endTime ?: plan.periods[item.last-1].second
    val hour = rememberPagerState(24 * 500 + clockMinute(initial) / 60) { 24000 }
    val minute = rememberPagerState(60 * 500 + clockMinute(initial) % 60) { 60000 }
    val period = rememberPagerState((if (start) item.first else item.last) - 1) { plan.periods.size }
    val time = minuteClock(hour.currentPage % 24 * 60 + minute.currentPage % 60)
    val index = period.currentPage
    val moving = hour.isScrollInProgress || minute.isScrollInProgress || period.isScrollInProgress
    val compact = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 480.dp }
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HyperChip("取消", icon = MiuixIcons.Close) { finish(null) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(field.label, color = scheme.onSurface, style = fonts.title3)
                val info = if (field == PlanField.Deadline) "${item.target}  $time"
                    else if (slot) plan.periods[index].let { "${it.first} – ${it.second}" }
                    else if (start) "$time – ${item.endTime ?: plan.periods[item.last-1].second}"
                    else "${item.startTime ?: plan.periods[item.first-1].first} – $time"
                Text(info, style = fonts.body2, color = scheme.onSurfaceVariantSummary)
            }
            HyperChip("确定", action = ChipAction.Primary, icon = Icons.Outlined.Check, enabled = !moving) {
                finish(when (field) {
                    PlanField.First -> item.copy(first = index+1, last = maxOf(item.last, index+1))
                    PlanField.Last -> item.copy(last = index+1, first = minOf(item.first, index+1))
                    PlanField.Start, PlanField.Deadline -> item.copy(startTime = time)
                    PlanField.End -> item.copy(endTime = time)
                    else -> error("Not a time field")
                })
            }
        }
        Row(Modifier.fillMaxWidth(.86f).padding(top = if (compact) 8.dp else 28.dp, bottom = if (compact) 0.dp else 16.dp)) {
            if (slot) Wheel(period, "节次", compact) { "第 ${it+1} 节" }
            else {
                Wheel(hour, "时", compact) { (it % 24).toString().padStart(2,'0') }
                Wheel(minute, "分", compact) { (it % 60).toString().padStart(2,'0') }
            }
        }
    }
}

@Composable
private fun RowScope.Wheel(state: PagerState, label: String, compact: Boolean, text: (Int) -> String) {
    val height = if (compact) 40.dp else 48.dp
    val side = if (compact) 1 else 2
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        snapshotFlow { state.currentPage }.drop(1).collect { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = scheme.onSurface, style = fonts.body2, fontWeight = FontWeight.Medium)
        VerticalPager(state, Modifier.height(height * (side*2+1)).fillMaxWidth(),
            pageSize = PageSize.Fixed(height), contentPadding = PaddingValues(vertical = height * side),
            flingBehavior = PagerDefaults.flingBehavior(state, pagerSnapDistance = PagerSnapDistance.atMost(12))) { page ->
            Box(Modifier.fillMaxSize().press { scope.launch { state.animateScrollToPage(page) } },
                contentAlignment = Alignment.Center) {
                Text(text(page), Modifier.graphicsLayer {
                    val distance = abs(state.getOffsetDistanceInPages(page))
                    val scale = 1f - .09f * distance
                    scaleX = scale
                    scaleY = scale
                    alpha = if (distance < 1f) 1f - .65f * distance else (.35f - .18f * (distance - 1f)).coerceAtLeast(0f)
                }, color = scheme.onSurface, fontSize = if (compact) 25.sp else 30.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun AnimatedContentTransitionScope<YearMonth>.monthTransition(): ContentTransform {
    val direction = if (targetState > initialState) 1 else -1
    val enter = slideInHorizontally(Motion.settle()) { direction * it / 6 } + fadeIn(Motion.settle())
    val exit = slideOutHorizontally(Motion.release()) { -direction * it / 6 } + fadeOut(Motion.release())
    return (enter togetherWith exit).using(null)
}
