package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.toddvibeslop.tjinformationaggregation.school.model.Exam
import androidx.compose.ui.graphics.lerp
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.WindowBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.theme.miuixShape

private val weekdays = "一二三四五六日"

private val fallbackPalette = listOf(
    0xFFCCDEFFL to 0xFF203F76L,
    0xFFFFD7C0L to 0xFF773915L,
    0xFFBAEDDFL to 0xFF115744L,
    0xFFDECEFFL to 0xFF503183L,
    0xFFE0EEAEL to 0xFF415510L,
    0xFFFFCCDDL to 0xFF822F52L,
    0xFFFFE49CL to 0xFF694705L,
    0xFFFECACAL to 0xFF802C35L,
    0xFFBDE9FAL to 0xFF15536DL,
)

internal fun paletteFor(seed: String): Pair<Long, Long> = when (seed) {
    "Math" -> 0xFFCCDEFFL to 0xFF203F76L
    "English" -> 0xFFFFD7C0L to 0xFF773915L
    "Physics" -> 0xFFBAEDDFL to 0xFF115744L
    "Code" -> 0xFFDECEFFL to 0xFF503183L
    "Sport" -> 0xFFE0EEAEL to 0xFF415510L
    "Art" -> 0xFFFFCCDDL to 0xFF822F52L
    "Lab" -> 0xFFFFE49CL to 0xFF694705L
    "Data" -> 0xFFFECACAL to 0xFF802C35L
    "City" -> 0xFFBDE9FAL to 0xFF15536DL
    else -> fallbackPalette[(seed.toIntOrNull() ?: (seed.hashCode() and Int.MAX_VALUE)) % fallbackPalette.size]
}

@Composable
internal fun WeekTitle(weeks: PagerState, homeWeek: Int, badge: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val week = weeks.currentPage + 1
    Row(
        modifier.height(56.dp).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("第 $week 周", color = scheme.onSurface, maxLines = 1, fontSize = if (LocalWindowInfo.current.containerSize.width / LocalDensity.current.density < 380) 21.sp else 25.sp, fontWeight = FontWeight.Bold)
        val status = if (week == homeWeek) LocalPlan.current?.countdown(courseClock()) ?: badge else ""
        if (status.isNotBlank()) {
            Text(status, Modifier.weight(1f, fill = false), fontSize = 13.sp, color = scheme.onSurfaceVariantSummary,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        } else if (week != homeWeek) {
            Box(
                Modifier.height(48.dp).press {
                    scope.launch {
                        weeks.animateScrollToPage(
                            (homeWeek - 1).coerceIn(0, weeks.pageCount - 1),
                            animationSpec = Motion.paging,
                        )
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "回本周",
                    Modifier.background(scheme.surfaceContainer, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    fontSize = 13.sp,
                    color = scheme.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun Schedule(
    display: ScheduleDisplay,
    weeks: PagerState,
    today: LocalDate,
    courseView: CourseView,
    selectedDay: Int, selectDay: (Int) -> Unit,
    activeLesson: String?,
    choose: (ScheduleOccurrence) -> Unit,
) {
    val edit = LocalEdit.current
    val daily = courseView == CourseView.Day
    var agendaDate by remember { androidx.compose.runtime.mutableStateOf<LocalDate?>(null) }
    agendaDate?.let { date ->
        val week = display.week(date)
        var closing by remember { androidx.compose.runtime.mutableStateOf(false) }
        var next by remember { androidx.compose.runtime.mutableStateOf<ScheduleOccurrence?>(null) }
        WindowBottomSheet(show = !closing, backgroundColor = scheme.surface, cornerRadius = 32.dp,
            insideMargin = DpSize(16.dp, 8.dp), onDismissRequest = { closing = true },
            onDismissFinished = { agendaDate = null; next?.let(choose) }) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                DayAgenda(date, display.onDate(date), week, { next = it; closing = true }, { closing = true })
            }
        }
    }
    val layout = windowLayout
    val gutter = if (layout.tablet) 52.dp else 34.dp
    val foot = if (layout.rail) 8.dp else if (layout.tablet) 90.dp else 68.dp
    HorizontalPager(
        weeks,
        Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp),
        flingBehavior = PagerDefaults.flingBehavior(weeks, snapAnimationSpec = Motion.paging),
    ) { index ->
        val week = index + 1
        val monday = display.firstMonday.plusWeeks((week - 1).toLong())
        val dayEntries = display.entriesByWeek[week].orEmpty()
        val examWeek = week in display.examWeeks
        val weekExams = display.examsByWeek[week].orEmpty()
        val scroll = rememberScrollState()
        if (examWeek && dayEntries.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = foot + 8.dp)) {
                ExamAgenda(weekExams)
            }
            return@HorizontalPager
        }
        Column(Modifier.fillMaxSize().padding(horizontal = if (layout.tablet) 14.dp else 6.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${monday.monthValue}月",
                    Modifier.width(gutter),
                    color = scheme.onSurfaceVariantSummary,
                    fontSize = if (layout.tablet) 13.sp else 11.sp,
                    textAlign = TextAlign.Center,
                )
                repeat(7) { day ->
                    val date = monday.plusDays(day.toLong())
                    val deadline = LocalLinks.current?.deadlines?.containsKey(date.toString()) == true
                    val hasEvents = !daily && dayEntries[day+1].orEmpty().any { it.personal }
                    val active = if (daily) selectedDay == day + 1 else date == today
                    val ink = if (active) Color.Black else scheme.onSurfaceVariantSummary
                    Column(
                        Modifier.weight(1f).padding(2.dp)
                            .then(if (daily) Modifier.press { selectDay(day + 1) }.semantics {
                                selected = active
                            } else if (hasEvents || deadline) Modifier.press { agendaDate = date } else Modifier)
                            .background(if (active) scheme.secondaryContainer else Color.Transparent, RoundedCornerShape(14.dp))
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text((display.dayLabel(date)?.let { "$it " } ?: "") + "周${weekdays[day]}", fontSize = if (layout.tablet) 13.sp else 11.sp, color = ink)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (date.dayOfMonth == 1) "${date.monthValue}/1" else date.dayOfMonth.toString(),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink,
                            )
                            if (deadline) Box(Modifier.padding(start = 2.dp).size(5.dp).background(Color(0xFFFF913C), CircleShape))
                            else if (hasEvents) Box(Modifier.padding(start = 2.dp).size(4.dp).background(scheme.primary, CircleShape))
                        }
                    }
                }
            }
            if (daily) {
                val date = monday.plusDays((selectedDay - 1).toLong())
                Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()
                    .padding(start = 10.dp, end = 10.dp, bottom = foot + 8.dp)) {
                    if (weekExams.isNotEmpty()) ExamAgenda(weekExams)
                    DayAgenda(date, dayEntries[selectedDay].orEmpty(), week, choose)
                }
                return@HorizontalPager
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val unit = maxOf(
                    (maxHeight - foot - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()) / display.periods.size,
                    46.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                )
                val axis = remember(dayEntries, display.periods) {
                    PeriodGrid(display.periods, dayEntries.values.flatten())
                }
                val grid = unit * axis.rows
                val dayWidth = (maxWidth - gutter) / 7
                Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(bottom = foot)) {
                    if (weekExams.isNotEmpty()) ExamAgenda(weekExams)
                    Box(Modifier.fillMaxWidth()) {
                        val rowInk = scheme.onSurface
                        Canvas(Modifier.matchParentSize()) {
                            val left = gutter.toPx()
                            val band = unit.toPx()
                            val inset = 0.5.dp.toPx()
                            val width = (size.width - left).coerceAtLeast(0f)
                            val radius = CornerRadius(5.dp.toPx())
                            repeat(display.periods.size) { index ->
                                val y = axis.positions[index]
                                drawRoundRect(
                                    rowInk.copy(alpha = if ((index / 4) % 2 == 0) .018f else .035f),
                                    topLeft = Offset(left, y * band + inset),
                                    size = Size(width, band - inset * 2),
                                    cornerRadius = radius,
                                )
                            }
                        }
                        val periodColor = scheme.onSurface
                        val timeColor = scheme.onSurfaceVariantSummary
                        val labels = remember(display.periods, periodColor, timeColor, layout) {
                            display.periods.mapIndexed { index, time ->
                                buildAnnotatedString {
                                    withStyle(SpanStyle(color = periodColor, fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold)) {
                                        append((index + 1).toString())
                                    }
                                    withStyle(SpanStyle(color = timeColor, fontSize = if (layout.tablet) 11.sp else 9.sp)) {
                                        append("\n")
                                        append(time.first)
                                        append("\n")
                                        append(time.second)
                                    }
                                }
                            }
                        }
                        Box(Modifier.width(gutter).height(grid)) {
                            for (i in axis.breaks) {
                                Text(if (i == 4) "午休" else "晚休", Modifier.width(gutter)
                                    .offset(y = unit * (axis.positions[i] - 1)).height(unit).wrapContentHeight(),
                                    fontSize = 10.sp, color = timeColor, textAlign = TextAlign.Center)
                            }
                            labels.forEachIndexed { index, label ->
                                val y = axis.positions[index]
                                Text(label, Modifier.fillMaxWidth().offset(y = unit * y).height(unit).wrapContentHeight(),
                                    fontSize = if (layout.tablet) 11.sp else 9.sp, lineHeight = 12.sp, textAlign = TextAlign.Center)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = gutter)) {
                            for (day in 1..7) {
                                val entries = dayEntries[day].orEmpty()
                                val blocks = remember(entries, axis) {
                                    if (entries.any { it.personal }) minuteBlocks(entries.filter { axis.span(it) > 0f })
                                    else dayBlocks(entries)
                                }
                                Box(Modifier.weight(1f).height(grid).pointerInput(monday, day, unit, axis) {
                                    detectTapGestures(onLongPress = { pos ->
                                        val fraction = pos.y / unit.toPx()
                                        val date = monday.plusDays(day-1L)
                                        val row = fraction.toInt()
                                        if (row in 0 until axis.rows) edit(axis.draft(date, row))
                                    })
                                }) {
                                    blocks.forEach { block ->
                                        val lesson = block.entry
                                        val laneCount = block.lanes
                                        val laneWidth = dayWidth / laneCount
                                        val lane = block.lane
                                        val top = axis.top(lesson)
                                        val span = axis.span(lesson)
                                        LessonTile(
                                            lesson = lesson,
                                            tileWidth = laneWidth,
                                            height = unit * span,
                                            conflicting = laneCount > 1,
                                            active = activeLesson == lesson.id,
                                            modifier = Modifier.fillMaxWidth(1f / laneCount)
                                                .offset(x = laneWidth * lane, y = unit * top)
                                                .dragSchedule(ScheduleOccurrence(lesson, week, monday.plusDays(day - 1L)),
                                                    axis, dayWidth, unit, edit),
                                            click = {
                                                choose(ScheduleOccurrence(lesson, week, monday.plusDays(day - 1L)))
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun assignLanes(entries: List<ScheduleEntry>): Map<String, Int> {
    val laneEnds = mutableListOf<Int>()
    val result = mutableMapOf<String, Int>()
    entries.sortedWith(compareBy({ it.first }, { it.last }, { it.id })).forEach { entry ->
        var lane = laneEnds.indexOfFirst { it < entry.first }
        if (lane == -1) {
            lane = laneEnds.size
            laneEnds += entry.last
        } else {
            laneEnds[lane] = entry.last
        }
        result[entry.id] = lane
    }
    return result
}

@Composable
private fun LessonTile(
    lesson: ScheduleEntry,
    height: Dp,
    tileWidth: Dp,
    conflicting: Boolean,
    active: Boolean,
    modifier: Modifier,
    click: () -> Unit,
) {
    val (light, dark) = paletteFor(lesson.colorSeed)
    val night = isSystemInDarkTheme()
    val ink = Color(if (night) light else dark)
    val fill = lerp(Color(if (night) dark else light), scheme.surfaceContainer, if (night) .16f else .08f)
    val description = "周${weekdays[lesson.day - 1]}，${lesson.time}，${lesson.title}，${lesson.room}" +
        if (conflicting) "，时间冲突" else ""
    Box(
        modifier.height(height.coerceAtLeast(1.dp))
            .padding(horizontal = 1.5.dp, vertical = if (height > 14.dp) 1.dp else 0.dp).press(click = click).clip(RoundedCornerShape(11.dp)).background(fill)
            .then(if (active) Modifier.border(1.5.dp, ink.copy(alpha = .6f), RoundedCornerShape(11.dp)) else Modifier)
            .semantics { contentDescription = description },
    ) {
        if (lesson.personal && height < 16.dp) {
            Box(Modifier.fillMaxSize().background(ink.copy(alpha = .38f)))
            return@Box
        }
        val roomy = tileWidth >= 82.dp
        val short = height < 32.dp || (height < 60.dp && (roomy || lesson.personal))
        val size = ((tileWidth.value - 7f) / 3f).coerceIn(8f, if (short) 13f else if (roomy) 15f else 13f) / LocalDensity.current.fontScale.coerceAtLeast(1f)
        Box(Modifier.align(Alignment.TopCenter).padding(horizontal = 7.dp).offset(y = 2.dp)
            .height(2.dp).fillMaxWidth().background(ink.copy(alpha = .40f), CircleShape))
        Column(
            Modifier.padding(horizontal = 2.dp, vertical = if (height < 30.dp) 1.dp else if (short) 5.dp else 7.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                if (!short && !roomy && lesson.title.length == 4) lesson.title.chunked(2).joinToString("\n") else lesson.title,
                color = ink,
                fontSize = size.sp,
                lineHeight = (size * 1.2f).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = if (short) 1 else if (roomy) 2 else 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (lesson.personal) {
                if (tileWidth >= 36.dp && height >= 44.dp) {
                    val clockSize = minOf(11f, (tileWidth.value - 8) / 3.1f) / LocalDensity.current.fontScale.coerceAtLeast(1f)
                    Text(if (height >= 86.dp) lesson.time.replace(" – ", "\n") else lesson.time.take(5),
                        color = ink.copy(alpha = .9f), fontSize = clockSize.sp, lineHeight = (clockSize * 1.15f).sp,
                        textAlign = TextAlign.Center, softWrap = false)
                }
            } else {
                Text(
                    if (roomy) lesson.room else lesson.room.replace(" ", "\n"),
                    color = ink.copy(alpha = .88f),
                    fontSize = (size * .88f).sp,
                    lineHeight = (size * 1.1f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = if (short) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            if (roomy && !short && !conflicting && lesson.teacher.isNotBlank() && height >= 100.dp) {
                Text(lesson.teacher, color = ink.copy(alpha = .8f), fontSize = 12.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (conflicting) {
                Text("冲突", color = ink, fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun LessonSheet(
    item: ScheduleOccurrence,
    closing: Boolean,
    editable: Boolean,
    close: () -> Unit,
    finished: () -> Unit,
) {
    WindowBottomSheet(
        show = !closing,
        backgroundColor = scheme.surface,
        cornerRadius = 32.dp,
        insideMargin = DpSize(16.dp, 8.dp),
        onDismissRequest = close,
        onDismissFinished = finished,
    ) {
        LessonDetails(item, close, editable)
    }
}

@Composable
internal fun LessonDetails(item: ScheduleOccurrence, close: () -> Unit, editable: Boolean, embedded: Boolean = false) {
    val edit = LocalEdit.current
    val lesson = LocalPlan.current?.entries?.firstOrNull { it.id == item.entry.id } ?: item.entry
    val date = item.date
    Column(
        Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding())
            .padding(bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(Color(paletteFor(lesson.colorSeed).first), CircleShape))
            Text(
                lesson.title,
                Modifier.weight(1f).padding(start = 10.dp),
                style = fonts.title2,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
            if (!embedded) HyperChip("关闭", icon = MiuixIcons.Close, click = close)
        }
        Text(
            "第 ${item.week} 周  ·  ${date.monthValue} 月 ${date.dayOfMonth} 日  周${weekdays[lesson.day - 1]}",
            Modifier.padding(top = 8.dp, bottom = 16.dp),
            color = scheme.onSurfaceVariantSummary,
            style = fonts.body2,
        )
        Column(
            Modifier.fillMaxWidth().background(scheme.surfaceContainer, miuixShape(24.dp))
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            buildList {
                if (!lesson.personal) add("节次" to "第 ${lesson.first}–${lesson.last} 节")
                add("时间" to lesson.time)
                add("地点" to lesson.room.ifBlank { if (lesson.personal) "未设置" else "待通知" })
                if (!lesson.personal) {
                    add("教师" to lesson.teacher.ifBlank { "待通知" })
                    add("周次" to lesson.recurrence)
                }
            }.forEachIndexed { i, (label, value) ->
                if (i > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(scheme.onSurface.copy(.07f)))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, Modifier.width(64.dp), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                    Text(
                        value,
                        Modifier.weight(1f),
                        color = scheme.onSurface,
                        style = fonts.body1,
                        textAlign = TextAlign.End,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        if (!lesson.note.isNullOrBlank()) {
            Text(
                lesson.note,
                Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp),
                color = scheme.onSurfaceVariantSummary,
                style = fonts.footnote1,
            )
        }
        if (!lesson.personal) CourseLinks(lesson, close)
        if (editable && lesson.personal && lesson.adjustment?.id?.startsWith("todo:") == false) {
            HyperChip("复制到其他日期", Modifier.fillMaxWidth().padding(top = 8.dp)) {
                close()
                edit(item.draft().copy(pivot = date.toString()).scoped(0).copy(id = java.util.UUID.randomUUID().toString()))
            }
        }
        lesson.adjustment?.takeIf { it.intervalDays > 0 }?.let {
            Text(it.frequency, Modifier.padding(top = 8.dp), color = scheme.onSurfaceVariantSummary)
        }
        val busy = LocalPlan.current?.busy(date).orEmpty()
        if (editable && busy.count { it.overlaps(Interval(lesson.startMinute, lesson.endMinute)) } > 1)
            Text("此时段有其他安排", Modifier.padding(top = 8.dp), color = Color(0xFFCE672A))
        if (editable) HyperChip(if (lesson.adjustment?.kind == ChangeKind.Personal) "编辑日程" else "调整本次课程",
            Modifier.fillMaxWidth().padding(top = 16.dp), ChipAction.Primary) {
            close()
            edit(item.draft())
        }
    }
}

private val examClock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun ExamAgenda(exams: List<Exam>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("考试安排", color = scheme.onSurface, style = fonts.title3)
        if (exams.isEmpty()) {
            Text("本周暂无已导入的考试", color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        }
        exams.groupBy { it.startsAt().toLocalDate() }.forEach { (day, items) ->
            Text("${day.monthValue}月${day.dayOfMonth}日 · 周${weekdays[day.dayOfWeek.value - 1]}",
                color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            items.forEach { exam ->
                val (light, dark) = paletteFor(exam.courseCode)
                val darkMode = isSystemInDarkTheme()
                val accent = Color(if (darkMode) light else dark)
                val surface = lerp(scheme.surfaceContainer, Color(if (darkMode) dark else light), .62f)
                Row(Modifier.fillMaxWidth().background(surface, RoundedCornerShape(20.dp)).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(52.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(exam.startsAt().format(examClock), color = accent, style = fonts.body2, fontWeight = FontWeight.Bold)
                        Text(exam.endsAt().format(examClock), color = accent, style = fonts.footnote1)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(exam.courseName, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.SemiBold)
                        if (exam.location.isNotBlank()) Text(exam.location, color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                    }
                }
            }
        }
    }
}



@Composable
private fun DayAgenda(
    date: LocalDate,
    lessons: List<ScheduleEntry>,
    week: Int,
    choose: (ScheduleOccurrence) -> Unit,
    dismiss: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${date.monthValue}月${date.dayOfMonth}日 · 周${weekdays[date.dayOfWeek.value - 1]}",
            color = scheme.onSurface, style = fonts.title3)
        LocalLinks.current?.let { links ->
            links.deadlines[date.toString()].orEmpty().forEach { row ->
                ActionCard(row.task.title, (row.task.time ?: "当天") + " 截止") { dismiss(); links.show(row) }
            }
        }
        if (lessons.isEmpty()) {
            Text("当天没有课程", color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        }
        val dark = isSystemInDarkTheme()
        val ordered = remember(lessons) { lessons.sortedWith(compareBy({ it.startMinute }, { it.endMinute }, { it.title })) }
        ordered.forEach { lesson ->
            val (light, deep) = paletteFor(lesson.colorSeed)
            val ink = Color(if (dark) light else deep)
            val fill = lerp(scheme.surfaceContainer, Color(if (dark) deep else light), .55f)
            Row(
                Modifier.fillMaxWidth().press { choose(ScheduleOccurrence(lesson, week, date)) }
                    .background(fill, RoundedCornerShape(20.dp)).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(58.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(lesson.time.substringBefore(" – "), color = ink, style = fonts.body2, fontWeight = FontWeight.Bold)
                    Text(lesson.time.substringAfter(" – "), color = ink, style = fonts.footnote1)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(lesson.title, color = scheme.onSurface, style = fonts.body1, fontWeight = FontWeight.SemiBold)
                    val location = listOf(lesson.room, lesson.teacher).filter { it.isNotBlank() }.joinToString(" · ")
                    if (location.isNotEmpty()) Text(location, color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                }
            }
        }
    }
}

private fun overviewWeeks(weeks: Set<Int>): String {
    val ordered = weeks.sorted()
    if (ordered.size > 2 && ordered.zipWithNext().all { (a, b) -> b - a == 2 }) {
        val parity = if (ordered.first() % 2 == 0) "双周" else "单周"
        return "${ordered.first()}–${ordered.last()}周\n$parity"
    }
    return com.toddvibeslop.tjinformationaggregation.school.importer.WeeksParser.format(weeks)
}

internal data class OverviewBlock(
    val entry: ScheduleEntry,
    val lane: Int,
    val lanes: Int,
)

/**
 * One color block per real meeting, placed in the exact periods it occupies.
 * Meetings of the same course at the same day/time/room are combined so a
 * disjoint week range is written in the block instead of splitting the block.
 * Overlapping meetings get independent lanes inside the day column.
 */
internal fun overviewBlocks(entries: List<ScheduleEntry>): List<OverviewBlock> {
    val merged = entries.groupBy { listOf(it.title, it.colorSeed, it.day.toString(), it.first.toString(), it.last.toString()) }
        .values
        .map { sameMeeting ->
            val first = sameMeeting.first()
            if (sameMeeting.size == 1) first
            else first.copy(
                id = sameMeeting.joinToString("+") { it.id },
                weeks = sameMeeting.flatMap { it.weeks }.toSet(),
                room = sameMeeting.map { it.room }.filter { it.isNotBlank() }.distinct().joinToString(" / "),
                teacher = sameMeeting.map { it.teacher }.filter { it.isNotBlank() }.distinct().joinToString(" / "),
            )
        }
    return merged.groupBy { it.day }.values.flatMap(::dayBlocks)
        .sortedWith(compareBy({ it.entry.day }, { it.entry.first }, { it.lane }, { it.entry.title }))
}

// Only overlapping intervals share a column. A conflict later in the day must not shrink earlier classes.
internal fun dayBlocks(dayEntries: List<ScheduleEntry>): List<OverviewBlock> {
    val groups = mutableListOf<MutableList<ScheduleEntry>>()
    var lastPeriod = 0
    for (entry in dayEntries.sortedWith(compareBy({ it.first }, { it.last }, { it.title }))) {
        if (entry.first > lastPeriod) groups += mutableListOf<ScheduleEntry>()
        groups.last().add(entry)
        lastPeriod = maxOf(lastPeriod, entry.last)
    }
    return groups.flatMap { group ->
        val lanes = assignLanes(group)
        val laneCount = lanes.values.max() + 1
        group.map { OverviewBlock(it, lanes.getValue(it.id), laneCount) }
    }
}

@Composable
internal fun ScheduleOverview(display: ScheduleDisplay, choose: (ScheduleOccurrence) -> Unit) {
    val layout = windowLayout
    val gutterWidth = if (layout.tablet) 52.dp else 34.dp
    val blocks = remember(display.entries) { overviewBlocks(display.entries.filterNot { it.personal }) }
    val dark = isSystemInDarkTheme()
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp, start = 6.dp, end = 6.dp)) {
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("节次", Modifier.width(gutterWidth), fontSize = 10.sp,
                color = scheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
            for (day in weekdays) {
                Text("周$day", Modifier.weight(1f), fontSize = 12.sp,
                    color = scheme.onSurface, textAlign = TextAlign.Center)
            }
        }
        if (blocks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("还没有课程", color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            }
            return
        }
        Layout(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = if (layout.rail) 12.dp else 90.dp),
            content = {
                display.periods.forEachIndexed { i, time ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((i + 1).toString(), color = scheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(time.first, color = scheme.onSurfaceVariantSummary, fontSize = 9.sp)
                        Text(time.second, color = scheme.onSurfaceVariantSummary, fontSize = 9.sp)
                    }
                }
                for (block in blocks) {
                    val entry = block.entry
                    Column(Modifier.padding(1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val (light, deep) = paletteFor(entry.colorSeed)
                        val ink = Color(if (dark) light else deep)
                        val fill = lerp(Color(if (dark) deep else light), scheme.surfaceContainer, if (dark) .16f else .08f)
                        Column(
                            Modifier.fillMaxSize().press {
                                val week = if (display.homeWeek in entry.weeks) display.homeWeek
                                    else entry.weeks.minOrNull() ?: display.homeWeek
                                val date = display.firstMonday.plusWeeks(week - 1L).plusDays(entry.day - 1L)
                                choose(ScheduleOccurrence(entry, week, date))
                            }.background(fill, RoundedCornerShape(8.dp)).padding(horizontal = 3.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(entry.title, color = ink, fontSize = if (windowLayout.tablet) 14.sp else 11.sp, lineHeight = if (windowLayout.tablet) 17.sp else 13.sp,
                                textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                            Text(overviewWeeks(entry.weeks), color = ink.copy(alpha = .88f), fontSize = if (layout.tablet) 12.sp else 9.sp,
                                lineHeight = if (layout.tablet) 15.sp else 11.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val periodCount = display.periods.size
            val gutter = gutterWidth.roundToPx().coerceAtMost(constraints.maxWidth)
            val daySpace = (constraints.maxWidth - gutter).coerceAtLeast(1)
            fun dayStart(day: Int) = gutter + daySpace * day / 7
            val labels = measurables.take(periodCount).map { it.measure(Constraints.fixedWidth(gutter)) }
            val rowHeights = IntArray(periodCount) { index -> maxOf((if (layout.tablet) 54.dp else 46.dp).roundToPx(), labels[index].height + 3.dp.roundToPx()) }
            val blockWidths = blocks.map { block ->
                ((dayStart(block.entry.day) - dayStart(block.entry.day - 1)) / block.lanes).coerceAtLeast(1)
            }
            val intrinsicHeights = blocks.indices.map { index ->
                measurables[periodCount + index].minIntrinsicHeight(blockWidths[index])
            }
            blocks.forEachIndexed { index, block ->
                val rowRange = block.entry.first - 1 until block.entry.last
                val deficit = (intrinsicHeights[index] - rowRange.sumOf { rowHeights[it] }).coerceAtLeast(0)
                if (deficit > 0) {
                    for (row in rowRange) rowHeights[row] += deficit / rowRange.count()
                    rowHeights[rowRange.last] += deficit % rowRange.count()
                }
            }
            val rowStarts = IntArray(periodCount + 1)
            for (index in rowHeights.indices) rowStarts[index + 1] = rowStarts[index] + rowHeights[index]
            val placeables = blocks.mapIndexed { index, block ->
                val span = (rowStarts[block.entry.last] - rowStarts[block.entry.first - 1]).coerceAtLeast(1)
                measurables[periodCount + index].measure(Constraints.fixed(blockWidths[index], span))
            }
            layout(constraints.maxWidth, rowStarts.last().coerceAtLeast(constraints.minHeight)) {
                labels.forEachIndexed { index, label ->
                    label.placeRelative((gutter - label.width) / 2, rowStarts[index] + (rowHeights[index] - label.height) / 2)
                }
                placeables.forEachIndexed { index, placeable ->
                    val block = blocks[index]
                    val dayWidth = dayStart(block.entry.day) - dayStart(block.entry.day - 1)
                    val laneWidth = dayWidth / block.lanes
                    placeable.placeRelative(
                        dayStart(block.entry.day - 1) + laneWidth * block.lane,
                        rowStarts[block.entry.first - 1],
                    )
                }
            }
        }
    }
}
