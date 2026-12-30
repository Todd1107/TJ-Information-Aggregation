package com.toddvibeslop.tjinformationaggregation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Check
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.rememberGraphicsLayer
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
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.icon.extended.Notes
import androidx.compose.ui.graphics.vector.path
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.AddCircle
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Weeks
import top.yukonga.miuix.kmp.icon.extended.ListView
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.theme.miuixShape

internal enum class HeaderMenu { Display, More, Directory }
internal enum class CourseView { Week, Day, Overview }

private val importIcon by lazy {
    ImageVector.Builder("Import", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(12f, 2f); verticalLineTo(16f)
            moveTo(7.8f, 12f); lineTo(12f, 16.2f); lineTo(16.2f, 12f)
            moveTo(8.5f, 6.5f); horizontalLineTo(6.6f)
            curveTo(4.7f, 6.5f, 3.8f, 7.7f, 3.8f, 9.5f)
            verticalLineTo(18.5f); curveTo(3.8f, 20.6f, 5f, 22f, 7f, 22f)
            horizontalLineTo(17f); curveTo(19f, 22f, 20.2f, 20.6f, 20.2f, 18.5f)
            verticalLineTo(9.5f); curveTo(20.2f, 7.7f, 19.3f, 6.5f, 17.4f, 6.5f)
            horizontalLineTo(15.5f)
        }
    }.build()
}

internal enum class ScheduleMenuAction(val label: String, val icon: (() -> ImageVector)? = null) {
    Free("查空闲", { MiuixIcons.Timer }),
    Review("考试复习", { MiuixIcons.Notes }),
    ImportCourses("导入课程"),
    ImportExams("导入考试"),
    CourseSettings("课程设置", { MiuixIcons.Settings }),
    AddFavorite("添加常用", { MiuixIcons.AddCircle }),
    ManageFavorites("管理常用", { MiuixIcons.Edit }),
    Overview("总览", { MiuixIcons.GridView }),
    Week("周视图", { MiuixIcons.Weeks }),
    Day("日视图", { MiuixIcons.ListView }),
}

@Composable
internal fun CampusHeader(
    section: Section, compact: Boolean, weeks: PagerState, menu: Boolean,
    homeWeek: Int, badge: String, examWeeks: IntRange, showWeek: Boolean,
    courseView: CourseView, onCloseOverview: () -> Unit,
    add: () -> Unit, open: (HeaderMenu, Rect) -> Unit
) {
    var displayRect by remember { mutableStateOf(Rect.Zero) }
    var moreRect by remember { mutableStateOf(Rect.Zero) }
    if (section != Section.Schedule) {
        PageTitle(section.title, null, compact)
        return
    }
    Box(Modifier.fillMaxWidth().background(scheme.surface).statusBarsPadding().height(56.dp)) {
        when {
            courseView == CourseView.Overview -> Text("学期总览",
                Modifier.height(56.dp).wrapContentHeight().padding(start = 16.dp),
                style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.Medium)
            showWeek -> WeekTitle(weeks, homeWeek, if (weeks.currentPage + 1 in examWeeks) "考试周" else badge,
                Modifier.fillMaxWidth().padding(end = 168.dp))
            else -> Text(section.title, Modifier.height(56.dp).wrapContentHeight().padding(start = 16.dp),
                style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.Medium)
        }
        Row(Modifier.align(Alignment.TopEnd).height(56.dp).padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalHeaderSurface provides { if (compact) 1f else 0f }) {
                if (!menu) {
                    HyperChip("添加日程", icon = Icons.Outlined.Add, click = add)
                    HyperChip(if (courseView == CourseView.Overview) "关闭总览" else "显示选项", Modifier.onGloballyPositioned { displayRect = it.boundsInRoot() }, icon = if (courseView == CourseView.Overview) MiuixIcons.Close else Icons.Outlined.Tune) {
                        if (courseView == CourseView.Overview) onCloseOverview() else open(HeaderMenu.Display, displayRect)
                    }
                    HyperChip("更多", Modifier.onGloballyPositioned { moreRect = it.boundsInRoot() }, icon = MiuixIcons.More) { open(HeaderMenu.More, moreRect) }
                }
            }
        }
    }
}

@Composable
private fun PageTitle(
    title: String, scroll: ScrollState?, compact: Boolean, onClose: (() -> Unit)? = null,
    backdrop: GraphicsLayer? = null,
) {
    val extra = if (compact) 0.dp else 68.dp
    val limit = with(LocalDensity.current) { extra.toPx() }
    val collapsed by remember(scroll, limit) {
        derivedStateOf {
            if (limit == 0f) 1f else ((scroll?.value ?: 0) / limit).coerceIn(0f, 1f)
        }
    }
    val space = extra * (1f - collapsed)
    val inset = if (backdrop == null) Modifier.statusBarsPadding() else Modifier
    val scrolling by remember(scroll) { derivedStateOf { (scroll?.value ?: 0) > 0 } }
    val fadeHeight = if (backdrop != null && scrolling) 42.dp * collapsed else 0.dp
    Box(Modifier.fillMaxWidth().then(inset).height(56.dp + space + fadeHeight)) {
        if (backdrop != null && fadeHeight > 0.dp) {
            val surface = scheme.surface
            Frost(backdrop, Modifier.matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val start = (size.height - fadeHeight.toPx()).coerceAtLeast(0f)
                    val mask = Brush.verticalGradient(
                        0f to Color.White,
                        .25f to Color.White.copy(alpha = .91f),
                        .5f to Color.White.copy(alpha = .55f),
                        .75f to Color.White.copy(alpha = .16f),
                        1f to Color.Transparent,
                        startY = start, endY = size.height.coerceAtLeast(start + 1f),
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                }, glass = surface, opacity = if (isSystemInDarkTheme()) .82f else .84f,
                blurRadius = 28.dp, localOrigin = true)
        } else {
            Box(Modifier.matchParentSize().background(scheme.surface))
        }
        val smallScale = fonts.title3.fontSize.value / fonts.title1.fontSize.value
        // The title and the back affordance share a row. The fading tail never participates in alignment.
        Box(Modifier.fillMaxWidth().offset(y = space).height(56.dp)
            .padding(horizontal = if (onClose == null) 16.dp else 64.dp),
            contentAlignment = if (onClose == null) Alignment.CenterStart else Alignment.Center) {
            Text(title, Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, .5f)
                scaleX = if (onClose == null) 1f - (1f - smallScale) * collapsed else 1f
                scaleY = scaleX
            }, style = if (onClose == null) fonts.title1 else fonts.title4,
                fontWeight = FontWeight.Medium, color = scheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onClose != null) {
            Box(Modifier.align(Alignment.TopStart).height(56.dp).padding(start = 12.dp),
                contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalHeaderSurface provides { collapsed }) {
                    HyperChip("返回", icon = MiuixIcons.ChevronBackward, click = onClose)
                }
            }
        }
    }
}

@Composable
internal fun SecondaryScreen(
    title: String, onClose: () -> Unit, horizontal: Dp = 12.dp, covered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().behindPage(covered)) {
        ScrollableScreen(title, true, horizontal, onClose = onClose, content = content)
    }
}

@Composable
internal fun ScrollableScreen(
    title: String, compact: Boolean, horizontal: Dp = 12.dp, bottom: Dp = 24.dp,
    onClose: (() -> Unit)? = null, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
    onMore: ((Rect) -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    sticky: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val space = if (compact) 0.dp else 68.dp
    val rail = windowLayout.rail
    val maxContent = when {
        onClose != null -> 760.dp
        sticky != null -> 840.dp
        else -> 1320.dp
    }
    Box(Modifier.fillMaxSize().background(scheme.background).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxContent).fillMaxSize()) {
        Column(Modifier.fillMaxSize().capture(layer) { scroll.value > 0 }
            .verticalScroll(scroll).navigationBarsPadding()
            .padding(horizontal = horizontal).padding(top = 56.dp + space + if (sticky == null) 8.dp else 72.dp, bottom = if (rail) 26.dp else bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        PageTitle(title, scroll, compact, onClose, layer)
        if (sticky != null) {
            Box(Modifier.fillMaxWidth().offset {
                androidx.compose.ui.unit.IntOffset(0, 56.dp.roundToPx() + pinnedSourceOffset(space.roundToPx(), scroll.value))
            }.background(scheme.background).padding(horizontal = horizontal, vertical = 6.dp)) {
                sticky()
            }
        }
        if (onMore != null || onSearch != null) {
            var anchor by remember { mutableStateOf(Rect.Zero) }
            Box(Modifier.align(Alignment.TopEnd).height(56.dp).padding(end = 12.dp),
                contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalHeaderSurface provides { if (compact) 1f else 0f }) {
                    if (onSearch != null) HyperChip("搜索通知", icon = Icons.Outlined.Search, click = onSearch)
                    else HyperChip("更多", Modifier.onGloballyPositioned { anchor = it.boundsInRoot() },
                        icon = MiuixIcons.More) { onMore?.invoke(anchor) }
                }
            }
        }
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
    label: String, icon: ImageVector?, ink: Color, height: Dp,
    modifier: Modifier = Modifier, subtitle: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(modifier.height(height).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = ink)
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
    var expanded by remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val scale = density.fontScale.coerceIn(1f, 1.5f)
    val top = with(density) { source.top.toDp() } - 10.dp
    val shade = if (dark) scheme.onSurface.copy(.08f) else scheme.windowDimming.copy(.13f)
    val shape = miuixShape(28.dp)
    val selectedInk = scheme.primary
    var chosen by remember { mutableStateOf<ScheduleMenuAction?>(null) }
    BackHandler(onBack = { if (!closing) { if (expanded) expanded = false else { chosen = null; dismiss() } } })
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
    val inset = with(density) {
        (LocalWindowInfo.current.containerSize.width - source.right).toDp().coerceAtLeast(12.dp)
    }
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()
        .padding(top = top, start = 12.dp, end = inset)) {
        val width = minOf(maxWidth, 184.dp * scale)
        val rowHeight = 48.dp * scale
        val branchHeight = if (displayMenu) 68.dp * scale else rowHeight
        val hasBranch = kind != HeaderMenu.Directory
        val mainHeight = when (kind) {
            HeaderMenu.Display -> rowHeight + branchHeight + 17.dp
            HeaderMenu.More -> rowHeight * 4 + 17.dp
            HeaderMenu.Directory -> rowHeight * 2 + 17.dp
        }
        val subHeight = branchHeight + rowHeight * 2 + 17.dp
        val subTop = if (displayMenu) rowHeight + 1.dp else rowHeight * 2 + 1.dp
        val collapsedHeight = branchHeight + 16.dp
        val expandedHeight by animateDpAsState(if (expanded) subHeight else collapsedHeight,
            Motion.settle(), label = "子菜单高度")
        val arrowAngle by animateFloatAsState(if (expanded) -90f else 0f, Motion.settle(), label = "子菜单箭头")
        val height = minOf(maxHeight, if (hasBranch) subTop + subHeight else mainHeight)
        val showingBranch = hasBranch && (expanded || expandedHeight > collapsedHeight)
        val center = with(density) { androidx.compose.ui.geometry.Offset(
            (12.dp + maxWidth - width / 2).toPx(), (top + mainHeight / 2).toPx()) }
        val select: (ScheduleMenuAction) -> Unit = {
            if (!closing) {
                chosen = it
                dismiss()
            }
        }
        Box(Modifier.align(Alignment.TopEnd).size(width, height).graphicsLayer {
            val p = progress.value
            translationX = (source.center.x - center.x) * (1f - Motion.lift(p, .85f))
            translationY = (source.center.y - center.y) * (1f - Motion.lift(p, .95f))
            scaleX = p + (1f - p) * source.width / size.width.coerceAtLeast(1f)
            scaleY = p + (1f - p) * source.height / mainHeight.toPx().coerceAtLeast(1f)
            transformOrigin = TransformOrigin(.5f, mainHeight.toPx() / (2f * size.height.coerceAtLeast(1f)))
            alpha = Motion.reveal(p, 0f, .45f)
        }.semantics { paneTitle = if (expanded && !displayMenu) "导入" else if (expanded) "视图" else if (displayMenu) "显示选项" else "更多" }) {
            val branchRow: @Composable () -> Unit = {
                MenuRow(label = if (displayMenu) "视图" else "导入",
                    icon = if (displayMenu) MiuixIcons.Layers else importIcon, ink = scheme.onSurface, height = branchHeight,
                    subtitle = if (!displayMenu) null else when (courseView) {
                        CourseView.Overview -> "选择视图"
                        CourseView.Day -> "日视图"
                        CourseView.Week -> "周视图"
                    },
                    modifier = Modifier.fillMaxWidth().press(click = {
                        if (!closing) expanded = !expanded
                    })) {
                    Icon(MiuixIcons.ChevronForward, null, Modifier.size(18.dp)
                        .rotate(arrowAngle), tint = scheme.onSurfaceVariantSummary)
                }
            }
            val actionRow: @Composable (ScheduleMenuAction) -> Unit = { action ->
                MenuRow(action.label, action.icon?.invoke(), scheme.onSurface, rowHeight,
                    Modifier.fillMaxWidth().press { select(action) })
            }
            MenuPanel(layer, Modifier.fillMaxWidth().height(mainHeight), shape, shade, dark) {
                when (kind) {
                    HeaderMenu.Directory -> {
                        actionRow(ScheduleMenuAction.AddFavorite)
                        MenuDivider()
                        actionRow(ScheduleMenuAction.ManageFavorites)
                    }
                    HeaderMenu.Display -> {
                        MenuChoice(ScheduleMenuAction.Overview, courseView == CourseView.Overview,
                            overviewAvailable, rowHeight, selectedInk, select)
                        MenuDivider()
                        if (!showingBranch) branchRow()
                    }
                    HeaderMenu.More -> {
                        actionRow(ScheduleMenuAction.Free)
                        actionRow(ScheduleMenuAction.Review)
                        MenuDivider()
                        if (!showingBranch) {
                            branchRow()
                            actionRow(ScheduleMenuAction.CourseSettings)
                        }
                    }
                }
            }
            if (showingBranch) {
                val panelHeight = minOf(height, expandedHeight.coerceIn(collapsedHeight, subHeight))
                MenuPanel(layer, Modifier.offset(y = minOf(subTop, height - panelHeight))
                    .fillMaxWidth().height(panelHeight), shape, shade, dark) {
                    branchRow()
                    MenuDivider()
                    if (displayMenu) {
                        MenuChoice(ScheduleMenuAction.Week, courseView == CourseView.Week, true,
                            rowHeight, selectedInk, select)
                        MenuChoice(ScheduleMenuAction.Day, courseView == CourseView.Day, true,
                            rowHeight, selectedInk, select)
                    } else {
                        actionRow(ScheduleMenuAction.ImportCourses)
                        actionRow(ScheduleMenuAction.ImportExams)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuPanel(
    layer: GraphicsLayer, modifier: Modifier, shape: Shape, shade: Color, dark: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.dropShadow(shape, Shadow(24.dp, shade, (-2).dp, DpOffset(0.dp, 6.dp))).clip(shape)) {
        Frost(layer, Modifier.matchParentSize(), opacity = if (dark) .69f else .68f, blurRadius = 32.dp)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.White.copy(if (dark) .06f else .20f), .60f to Color.Transparent)))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            content = content)
        Box(Modifier.matchParentSize().edge(shape))
    }
}

@Composable
private fun MenuChoice(
    action: ScheduleMenuAction, checked: Boolean, enabled: Boolean, height: Dp,
    selectedInk: Color, select: (ScheduleMenuAction) -> Unit,
) {
    val ink = when {
        !enabled -> scheme.onSurfaceVariantSummary
        checked -> selectedInk
        else -> scheme.onSurface
    }
    MenuRow(label = action.label, icon = action.icon?.invoke(), ink = ink, height = height,
        modifier = Modifier.fillMaxWidth()
            .press(enabled = enabled, click = { select(action) })
            .semantics { role = Role.RadioButton; selected = checked }) {
        if (checked) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = ink)
    }
}