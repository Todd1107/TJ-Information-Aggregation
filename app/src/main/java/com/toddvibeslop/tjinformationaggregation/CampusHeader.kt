package com.toddvibeslop.tjinformationaggregation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Check
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.theme.miuixShape

internal enum class HeaderMenu { Display, More }
internal enum class CourseView { Week, Day, Overview }

internal enum class ScheduleMenuAction(val label: String, val icon: ImageVector) {
    ImportCourses("导入课程", Icons.Outlined.School),
    ImportExams("导入考试", Icons.AutoMirrored.Outlined.EventNote),
    CourseSettings("课程设置", Icons.Outlined.Settings),
    Overview("总览", Icons.Outlined.Dashboard),
    ViewOptions("视图", Icons.Outlined.Tune),
    Week("周视图", Icons.Outlined.ViewWeek),
    Day("日视图", Icons.Outlined.ViewDay),
}

@Composable
internal fun CampusHeader(
    pager: PagerState, compact: Boolean, weeks: PagerState, menu: Boolean,
    homeWeek: Int, badge: String, examWeeks: IntRange, showWeek: Boolean,
    courseView: CourseView, onCloseOverview: () -> Unit,
    open: (HeaderMenu, Rect) -> Unit
) {
    var displayRect by remember { mutableStateOf(Rect.Zero) }
    var moreRect by remember { mutableStateOf(Rect.Zero) }
    val extra = if (compact || pager.currentPage == 0) 0.dp else 68.dp
    val titleLayer = Modifier.graphicsLayer {
        val swipeFraction = (kotlin.math.abs(pager.currentPageOffsetFraction) * 2f).coerceIn(0f, 1f)
        alpha = 1f - swipeFraction
        translationY = -swipeFraction * 22.dp.toPx()
    }
    Box(Modifier.fillMaxWidth()) {
        val headerColor = scheme.surface
        Box(Modifier.matchParentSize().background(
            Brush.verticalGradient(.78f to headerColor, 1f to headerColor.copy(alpha = 0f)),
        ))
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(56.dp + extra)) {
            if (pager.currentPage == 0) {
                Box(Modifier.fillMaxWidth().then(titleLayer)) {
                    if (courseView == CourseView.Overview) {
                        Text("学期总览", Modifier.height(56.dp).wrapContentHeight().padding(start = 16.dp),
                            style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.Medium)
                    } else if (showWeek) {
                        WeekTitle(weeks, homeWeek, if (weeks.currentPage + 1 in examWeeks) "考试周" else badge,
                            Modifier.fillMaxWidth().padding(end = 116.dp))
                    } else {
                        Text("课表", Modifier.height(56.dp).wrapContentHeight().padding(start = 16.dp),
                            style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.Medium)
                    }
                }
            } else HorizontalTitles(pager, extra, titleLayer)
            Row(Modifier.align(Alignment.TopEnd).height(56.dp).padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalHeaderSurface provides { if (compact) 1f else 0f }) {
                    val showDisplay by remember { derivedStateOf { pager.currentPage + pager.currentPageOffsetFraction < 1f } }
                    val showMore by remember { derivedStateOf { pager.currentPage == 0 } }
                    if (showDisplay) {
                        HyperChip(if (courseView == CourseView.Overview) "关闭总览" else "显示选项", Modifier.onGloballyPositioned { displayRect = it.boundsInRoot() }
                            .graphicsLayer {
                                alpha = if (menu) 0f else (1f - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                            }, icon = if (courseView == CourseView.Overview) MiuixIcons.Close else Icons.Outlined.Tune) {
                            if (courseView == CourseView.Overview) onCloseOverview() else open(HeaderMenu.Display, displayRect)
                        }
                    }
                    if (showMore) {
                        HyperChip("更多", Modifier.onGloballyPositioned { moreRect = it.boundsInRoot() }.graphicsLayer {
                            alpha = if (menu) 0f else (1f - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                        }, icon = MiuixIcons.More) { if (pager.currentPage == 0) open(HeaderMenu.More, moreRect) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalTitles(pager: PagerState, extra: Dp, titleLayer: Modifier) {
    val index = pager.currentPage
    if (index == 0 || index !in Section.entries.indices) return
    Box(Modifier.fillMaxWidth().clipToBounds().padding(top = extra).height(56.dp)) {
        Box(Modifier.fillMaxSize().then(titleLayer).padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
            Text(Section.entries[index].title, style = if (extra == 0.dp) fonts.title3 else fonts.title1,
                fontWeight = FontWeight.Medium, color = scheme.onSurface)
        }
    }
}

@Composable
private fun MenuDivider() {
    Spacer(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp)
        .background(scheme.onSurface.copy(alpha = .07f)))
}

@Composable
private fun MenuRow(
    icon: ImageVector, label: String, ink: Color, height: Dp,
    rowModifier: Modifier = Modifier, subtitle: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(rowModifier.height(height).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = ink)
        Column(Modifier.weight(1f)) {
            Text(label, style = fonts.body1, color = ink, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, color = scheme.onSurfaceVariantSummary, style = fonts.footnote2)
            }
        }
        trailing()
    }
}

@Composable
internal fun ScheduleMenu(
    kind: HeaderMenu,
    layer: GraphicsLayer, source: Rect, closing: Boolean, courseView: CourseView,
    overviewAvailable: Boolean, dismiss: () -> Unit,
    onClosed: (ScheduleMenuAction?) -> Unit
) {
    val displayMenu = kind == HeaderMenu.Display
    var choosingView by remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val scale = density.fontScale.coerceIn(1f, 1.5f)
    val top = with(density) { source.top.toDp() }
    val shade = if (dark) scheme.onSurface.copy(.08f) else scheme.windowDimming.copy(.13f)
    val shape = miuixShape(28.dp)
    val selectedInk = if (dark) Color(0xFF93BDFF) else Color(0xFF175CB8)
    var chosen by remember { mutableStateOf<ScheduleMenuAction?>(null) }
    BackHandler(onBack = { if (!closing) { if (choosingView) choosingView = false else { chosen = null; dismiss() } } })
    val progress = remember { Animatable(0f, visibilityThreshold = .001f) }
    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, Motion.menuReturn)
            onClosed(chosen)
        } else progress.animateTo(1f, Motion.menu)
    }
    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "收起", onClick = {
        if (!closing) { chosen = null; dismiss() }
    }))
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().padding(top = top, start = 12.dp, end = if (displayMenu) 68.dp else 12.dp)) {
        val width = minOf(maxWidth, 236.dp * scale)
        val rows = if (displayMenu) 2 else 3
        val dividers = if (displayMenu) 1 else 2
        val targetHeight = minOf(maxHeight, 16.dp + (56 * rows).dp * scale +
            (if (displayMenu && choosingView) 112.dp * scale + 1.dp else 0.dp) + dividers.dp)
        val height by animateDpAsState(targetHeight, Motion.settle(), label = "菜单高度")
        val center = with(density) { androidx.compose.ui.geometry.Offset(
            (12.dp + maxWidth - width / 2).toPx(), (top + height / 2).toPx()) }
        Box(Modifier.align(Alignment.TopEnd).size(width, height).graphicsLayer {
            val p = progress.value
            translationX = (source.center.x - center.x) * (1f - Motion.lift(p, .85f))
            translationY = (source.center.y - center.y) * (1f - Motion.lift(p, .95f))
            scaleX = p + (1f - p) * source.width / size.width.coerceAtLeast(1f)
            scaleY = p + (1f - p) * source.height / size.height.coerceAtLeast(1f)
        }.semantics { paneTitle = if (choosingView) "视图" else if (displayMenu) "显示选项" else "更多" }, contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .dropShadow(shape, Shadow(26.dp, shade, (-2).dp, DpOffset(0.dp, 6.dp))))
            Box(Modifier.matchParentSize().graphicsLayer {
                val round = 1f - Motion.reveal(progress.value, 0f, .92f)
                this.shape = if (round == 0f) shape else RoundedCornerShape(28.dp + (height / 2 - 28.dp) * round * round)
                clip = true
            }, contentAlignment = Alignment.Center) {
                Frost(layer, Modifier.matchParentSize(), opacity = if (dark) .81f else .86f, blurRadius = 46.dp)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.White.copy(if (dark) .07f else .34f), .42f to Color.Transparent)))
                Column(Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (closing) Motion.reveal(progress.value, .42f, .96f)
                        else Motion.reveal(progress.value, .38f, .78f)
                    val blur = 8.dp.toPx() * (1f - alpha)
                    renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31 && blur >= 1f)
                        BlurEffect(blur, blur, TileMode.Clamp) else null
                }.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    if (!displayMenu) {
                        listOf(ScheduleMenuAction.ImportCourses, ScheduleMenuAction.ImportExams,
                            ScheduleMenuAction.CourseSettings).forEachIndexed { index, action ->
                            if (index > 0) MenuDivider()
                            MenuRow(icon = action.icon, label = action.label, ink = scheme.onSurface,
                                height = 56.dp * scale,
                                rowModifier = Modifier.fillMaxWidth().press(click = {
                                    if (!closing) { chosen = action; dismiss() }
                                }))
                        }
                    } else {
                        val overviewChecked = courseView == CourseView.Overview
                        val overviewInk = when {
                            !overviewAvailable -> scheme.onSurfaceVariantSummary
                            overviewChecked -> selectedInk
                            else -> scheme.onSurface
                        }
                        MenuRow(icon = ScheduleMenuAction.Overview.icon, label = ScheduleMenuAction.Overview.label,
                            ink = overviewInk, height = 56.dp * scale,
                            rowModifier = Modifier.fillMaxWidth()
                                .press(enabled = overviewAvailable, click = {
                                    if (!closing) { chosen = ScheduleMenuAction.Overview; dismiss() }
                                })
                                .semantics { role = Role.RadioButton; selected = overviewChecked }) {
                            if (overviewChecked) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = overviewInk)
                        }
                        MenuDivider()
                        val subShape = RoundedCornerShape(20.dp)
                        Column(Modifier.fillMaxWidth().then(if (choosingView) {
                            Modifier.dropShadow(subShape, Shadow(12.dp, shade))
                                .background(scheme.surfaceContainer.copy(alpha = .94f), subShape)
                        } else Modifier)) {
                            MenuRow(icon = ScheduleMenuAction.ViewOptions.icon, label = ScheduleMenuAction.ViewOptions.label,
                                ink = scheme.onSurface, height = 56.dp * scale,
                                subtitle = when (courseView) {
                                    CourseView.Overview -> "选择视图"
                                    CourseView.Day -> "日视图"
                                    CourseView.Week -> "周视图"
                                },
                                rowModifier = Modifier.fillMaxWidth().press(click = {
                                    if (!closing) choosingView = !choosingView
                                })) {
                                Icon(MiuixIcons.ChevronForward, null, Modifier.size(18.dp).graphicsLayer { rotationZ = if (choosingView) -90f else 0f }, tint = scheme.onSurfaceVariantSummary)
                            }
                            AnimatedVisibility(choosingView) {
                                Column {
                                    MenuDivider()
                                    val weekChecked = courseView == CourseView.Week
                                    val dayChecked = courseView == CourseView.Day
                                    MenuRow(icon = ScheduleMenuAction.Week.icon, label = ScheduleMenuAction.Week.label,
                                        ink = if (weekChecked) selectedInk else scheme.onSurface,
                                        height = 56.dp * scale,
                                        rowModifier = Modifier.fillMaxWidth().press(click = {
                                            if (!closing) { chosen = ScheduleMenuAction.Week; dismiss() }
                                        }).semantics { role = Role.RadioButton; selected = weekChecked }) {
                                        if (weekChecked) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = selectedInk)
                                    }
                                    MenuRow(icon = ScheduleMenuAction.Day.icon, label = ScheduleMenuAction.Day.label,
                                        ink = if (dayChecked) selectedInk else scheme.onSurface,
                                        height = 56.dp * scale,
                                        rowModifier = Modifier.fillMaxWidth().press(click = {
                                            if (!closing) { chosen = ScheduleMenuAction.Day; dismiss() }
                                        }).semantics { role = Role.RadioButton; selected = dayChecked }) {
                                        if (dayChecked) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = selectedInk)
                                    }
                                }
                            }
                        }
                    }
                }
                Icon(if (displayMenu) Icons.Outlined.Tune else MiuixIcons.More, null, Modifier.fillMaxSize(.55f).graphicsLayer {
                    alpha = 1f - Motion.reveal(progress.value, .01f, .18f)
                }, tint = scheme.onSurface)
                Box(Modifier.matchParentSize().graphicsLayer { alpha = Motion.reveal(progress.value, .38f, .78f) }.edge(shape))
            }
        }
    }
}
