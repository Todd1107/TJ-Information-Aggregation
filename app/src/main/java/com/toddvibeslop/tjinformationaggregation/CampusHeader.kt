package com.toddvibeslop.tjinformationaggregation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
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
import top.yukonga.miuix.kmp.icon.extended.Import
import top.yukonga.miuix.kmp.theme.miuixShape

internal enum class HeaderMenu { Import, More }

internal enum class ScheduleMenuAction(val label: String, val icon: ImageVector) {
    ImportCourses("导入课程", Icons.Outlined.School),
    ImportExams("导入考试", Icons.AutoMirrored.Outlined.EventNote),
    CourseSettings("课程设置", Icons.Outlined.Settings),
}

@Composable
internal fun CampusHeader(
    pager: PagerState, compact: Boolean, weeks: PagerState, menu: Boolean,
    homeWeek: Int, badge: String, examWeeks: IntRange, showWeek: Boolean,
    open: (HeaderMenu, Rect) -> Unit
) {
    var importRect by remember { mutableStateOf(Rect.Zero) }
    var moreRect by remember { mutableStateOf(Rect.Zero) }
    val extra = if (compact || pager.currentPage == 0) 0.dp else 68.dp
    Box(Modifier.fillMaxWidth()) {
        val headerColor = scheme.surface
        Box(Modifier.matchParentSize().background(
            Brush.verticalGradient(.78f to headerColor, 1f to headerColor.copy(alpha = 0f)),
        ))
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(56.dp + extra)) {
            if (pager.currentPage == 0) {
                if (showWeek) {
                    WeekTitle(weeks, homeWeek, if (weeks.currentPage + 1 in examWeeks) "考试周" else badge,
                        Modifier.fillMaxWidth().padding(end = 116.dp))
                } else {
                    Text("课表", Modifier.height(56.dp).wrapContentHeight().padding(start = 16.dp),
                        style = fonts.title3, color = scheme.onSurface, fontWeight = FontWeight.Medium)
                }
            } else HorizontalTitles(pager, extra)
            Row(Modifier.align(Alignment.TopEnd).height(56.dp).padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalHeaderSurface provides { if (compact) 1f else 0f }) {
                    val showImport by remember { derivedStateOf { pager.currentPage + pager.currentPageOffsetFraction < 1f } }
                    val showMore by remember { derivedStateOf { pager.currentPage + pager.currentPageOffsetFraction < 3f } }
                    if (showImport) {
                        HyperChip("导入", Modifier.onGloballyPositioned { importRect = it.boundsInRoot() }
                            .graphicsLayer {
                                alpha = if (menu) 0f else (1f - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                            }, icon = MiuixIcons.Import) { open(HeaderMenu.Import, importRect) }
                    }
                    if (showMore) {
                        HyperChip("更多", Modifier.onGloballyPositioned { moreRect = it.boundsInRoot() }.graphicsLayer {
                            alpha = if (menu) 0f else (3f - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                        }, icon = MiuixIcons.More) { if (pager.currentPage == 0) open(HeaderMenu.More, moreRect) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalTitles(pager: PagerState, extra: Dp) {
    Box(Modifier.fillMaxWidth().clipToBounds().padding(top = extra).height(56.dp)) {
        Section.entries.forEachIndexed { index, section ->
            if (index != 0 && kotlin.math.abs(index - pager.currentPage) <= 1) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    translationX = (index - pager.currentPage - pager.currentPageOffsetFraction) * size.width
                }.padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(section.title, style = if (extra == 0.dp) fonts.title3 else fonts.title1,
                        fontWeight = FontWeight.Medium, color = scheme.onSurface)
                }
            }
        }
    }
}

@Composable
internal fun ScheduleMenu(
    kind: HeaderMenu,
    layer: GraphicsLayer, source: Rect, closing: Boolean, dismiss: () -> Unit,
    onClosed: (ScheduleMenuAction?) -> Unit
) {
    val importing = kind == HeaderMenu.Import
    val actions = if (importing) listOf(ScheduleMenuAction.ImportCourses, ScheduleMenuAction.ImportExams)
        else listOf(ScheduleMenuAction.CourseSettings)
    var chosen by remember { mutableStateOf<ScheduleMenuAction?>(null) }
    BackHandler(onBack = { if (!closing) { chosen = null; dismiss() } })
    val progress = remember { Animatable(0f, visibilityThreshold = .001f) }
    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, Motion.menuReturn)
            onClosed(chosen)
        } else progress.animateTo(1f, Motion.menu)
    }
    val density = LocalDensity.current
    val top = with(density) { source.top.toDp() }
    val shade = if (isSystemInDarkTheme()) scheme.onSurface.copy(.08f) else scheme.windowDimming.copy(.13f)
    val shape = miuixShape(24.dp)
    Box(Modifier.fillMaxSize().clickable(null, null, onClickLabel = "收起", onClick = {
        if (!closing) { chosen = null; dismiss() }
    }))
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().padding(top = top, start = 12.dp, end = 12.dp)) {
        val scale = density.fontScale.coerceIn(1f, 1.5f)
        val width = minOf(maxWidth, 192.dp * scale)
        val height = minOf(maxHeight, (16 + 50 * actions.size).dp * scale)
        val center = with(density) { androidx.compose.ui.geometry.Offset(
            (12.dp + maxWidth - width / 2).toPx(), (top + height / 2).toPx()) }
        Box(Modifier.align(Alignment.TopEnd).size(width, height).graphicsLayer {
            val p = progress.value
            translationX = (source.center.x - center.x) * (1f - Motion.lift(p, .85f))
            translationY = (source.center.y - center.y) * (1f - Motion.lift(p, .95f))
            scaleX = p + (1f - p) * source.width / size.width.coerceAtLeast(1f)
            scaleY = p + (1f - p) * source.height / size.height.coerceAtLeast(1f)
        }.semantics { paneTitle = if (importing) "导入" else "更多" }, contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .dropShadow(shape, Shadow(24.dp, shade, (-2).dp, DpOffset(0.dp, 4.dp))))
            Box(Modifier.matchParentSize().graphicsLayer {
                val round = 1f - Motion.reveal(progress.value, 0f, .92f)
                this.shape = if (round == 0f) shape else RoundedCornerShape(24.dp + (height / 2 - 24.dp) * round * round)
                clip = true
            }, contentAlignment = Alignment.Center) {
                Frost(layer, Modifier.matchParentSize(), opacity = .995f, blurRadius = 48.dp)
                Column(Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (closing) Motion.reveal(progress.value, .42f, .96f)
                        else Motion.reveal(progress.value, .38f, .78f)
                    val blur = 8.dp.toPx() * (1f - alpha)
                    renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31 && blur >= 1f)
                        BlurEffect(blur, blur, TileMode.Clamp) else null
                }.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    actions.forEach { action ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp * scale).press(click = {
                                if (!closing) { chosen = action; dismiss() }
                            })
                            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(action.icon, null, Modifier.size(24.dp), tint = scheme.onSurface)
                            Text(action.label, style = fonts.body1, color = scheme.onSurface, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Icon(if (importing) MiuixIcons.Import else MiuixIcons.More, null, Modifier.fillMaxSize(.55f).graphicsLayer {
                    alpha = 1f - Motion.reveal(progress.value, .01f, .18f)
                }, tint = scheme.onSurface)
                Box(Modifier.matchParentSize().graphicsLayer { alpha = Motion.reveal(progress.value, .38f, .78f) }.edge(shape))
            }
        }
    }
}
