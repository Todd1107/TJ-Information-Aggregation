package com.toddvibeslop.tjinformationaggregation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.WindowBottomSheet
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.theme.miuixShape

private val weekdays = "一二三四五六日"

private val Subject.palette get() = when (this) {
    Subject.Math -> 0xFFCCDEFF to 0xFF203F76
    Subject.English -> 0xFFFFD7C0 to 0xFF773915
    Subject.Physics -> 0xFFBAEDDF to 0xFF115744
    Subject.Code -> 0xFFDECEFF to 0xFF503183
    Subject.Sport -> 0xFFE0EEAE to 0xFF415510
    Subject.Art -> 0xFFFFCCDD to 0xFF822F52
    Subject.Lab -> 0xFFFFE49C to 0xFF694705
    Subject.Data -> 0xFFFECACA to 0xFF802C35
    Subject.City -> 0xFFBDE9FA to 0xFF15536D
}

@Composable
internal fun WeekTitle(weeks: PagerState) {
    val scope = rememberCoroutineScope()
    val week = weeks.currentPage + 1
    Row(Modifier.height(56.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("第 ${week} 周", color = scheme.onSurface, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        if (week == DEMO_WEEK) {
            Text("模拟课表", fontSize = 13.sp, color = scheme.onSurfaceVariantSummary)
        } else {
            Box(Modifier.height(48.dp).press { scope.launch {
                weeks.animateScrollToPage(DEMO_WEEK - 1, animationSpec = Motion.paging)
            } }, contentAlignment = Alignment.Center) {
                Text("回本周", Modifier.background(scheme.surfaceContainer, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, color = scheme.onSurface)
            }
        }
    }
}

@Composable
internal fun Schedule(weeks: PagerState, today: LocalDate, choose: (Occurrence) -> Unit) {
    val scroll = rememberScrollState()
    HorizontalPager(weeks,
        Modifier.fillMaxSize().safeDrawingPadding().padding(top = 56.dp),
        flingBehavior = PagerDefaults.flingBehavior(weeks, snapAnimationSpec = Motion.paging)
    ) { index ->
        val week = index + 1
        val monday = mondayOf(today, week)
        val lessons = remember(week) { lessonsFor(week) }
        Column(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${monday.monthValue}月", Modifier.width(34.dp), color = scheme.onSurfaceVariantSummary,
                    fontSize = 11.sp, textAlign = TextAlign.Center)
                repeat(7) { day ->
                    val date = monday.plusDays(day.toLong())
                    val active = date == today
                    val ink = if (active) Color.Black else scheme.onSurfaceVariantSummary
                    Column(Modifier.weight(1f).padding(2.dp)
                        .background(if (active) scheme.secondaryContainer else Color.Transparent, RoundedCornerShape(14.dp))
                        .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("周${weekdays[day]}", fontSize = 11.sp, color = ink)
                        Text(if (date.dayOfMonth == 1) "${date.monthValue}/1" else date.dayOfMonth.toString(),
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val unit = maxOf((maxHeight - 68.dp) / periods.size, 46.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                val grid = unit * periods.size
                Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 68.dp)) {
                    Column {
                        periods.forEachIndexed { i, time ->
                            Row(Modifier.fillMaxWidth().height(unit), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text((i + 1).toString(), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp, color = scheme.onSurface)
                                    Text(time.first, fontSize = 9.sp, lineHeight = 11.sp, color = scheme.onSurfaceVariantSummary)
                                    Text(time.second, fontSize = 9.sp, lineHeight = 11.sp, color = scheme.onSurfaceVariantSummary)
                                }
                                Box(Modifier.fillMaxSize().padding(vertical = 0.5.dp)
                                    .background(scheme.onSurface.copy(alpha = if ((i / 4) % 2 == 0) .018f else .035f), RoundedCornerShape(5.dp)))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 34.dp)) {
                        for (day in 1..7) {
                            Box(Modifier.weight(1f).height(grid)) {
                                lessons.filter { it.day == day }.forEach { lesson ->
                                    LessonTile(lesson, unit) {
                                        choose(Occurrence(lesson, week, monday.plusDays(day - 1L)))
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

@Composable
private fun LessonTile(lesson: Lesson, unit: Dp, click: () -> Unit) {
    val subject = lesson.subject
    val (light, dark) = subject.palette
    val night = isSystemInDarkTheme()
    val ink = Color(if (night) light else dark)
    val fill = Color(if (night) dark else light)
    BoxWithConstraints(Modifier.offset(y = unit * (lesson.first - 1))
        .fillMaxWidth().height(unit * (lesson.last - lesson.first + 1))
        .padding(1.5.dp).press(click = click).clip(RoundedCornerShape(11.dp)).background(fill)
        .semantics { contentDescription = "周${weekdays[lesson.day - 1]}，第${lesson.first}到${lesson.last}节" }) {
        val size = minOf(13f, (maxWidth.value - 4f) / 3f) / LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(Modifier.padding(horizontal = 2.dp, vertical = 7.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (subject.title.length == 4) subject.title.chunked(2).joinToString("\n") else subject.title, color = ink, fontSize = size.sp, lineHeight = (size * 1.25f).sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 3)
            Text(subject.room.replace(" ", "\n"), color = ink.copy(alpha = .88f), fontSize = (size * .88f).sp,
                lineHeight = (size * 1.12f).sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun LessonSheet(item: Occurrence, closing: Boolean, close: () -> Unit, finished: () -> Unit) {
    val lesson = item.lesson
    val subject = lesson.subject
    val date = item.date
    WindowBottomSheet(show = !closing, backgroundColor = scheme.surface, cornerRadius = 32.dp,
        insideMargin = DpSize(16.dp, 8.dp), onDismissRequest = close, onDismissFinished = finished) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(Color(subject.palette.first), CircleShape))
                Text(subject.title, Modifier.weight(1f).padding(start = 10.dp), style = fonts.title2,
                    fontWeight = FontWeight.Medium, color = scheme.onSurface)
                HyperChip("关闭", icon = MiuixIcons.Close, click = close)
            }
            Text("第 ${item.week} 周  ·  ${date.monthValue} 月 ${date.dayOfMonth} 日  周${weekdays[lesson.day - 1]}",
                Modifier.padding(top = 8.dp, bottom = 16.dp), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, miuixShape(24.dp))
                .padding(horizontal = 20.dp, vertical = 8.dp)) {
                listOf("节次" to "第 ${lesson.first}–${lesson.last} 节", "时间" to lesson.time,
                    "地点" to subject.room, "教师" to subject.teacher, "周次" to lesson.recurrence
                ).forEachIndexed { i, (label, value) ->
                    if (i > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(scheme.onSurface.copy(.07f)))
                    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.width(64.dp), color = scheme.onSurfaceVariantSummary, style = fonts.body2)
                        Text(value, Modifier.weight(1f), color = scheme.onSurface, style = fonts.body1,
                            textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Text("模拟课程，仅供预览", Modifier.padding(start = 8.dp, top = 12.dp),
                color = scheme.onSurfaceVariantSummary, style = fonts.footnote1)
        }
    }
}
