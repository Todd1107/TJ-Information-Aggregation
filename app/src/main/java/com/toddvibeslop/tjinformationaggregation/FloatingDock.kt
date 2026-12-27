package com.toddvibeslop.tjinformationaggregation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs
import kotlin.math.roundToInt

// Map the four tab centres to 0..3 and clamp drags beyond either edge.
internal fun dockPosition(fraction: Float): Float =
    (fraction * Section.entries.size - .5f).coerceIn(0f, Section.entries.lastIndex.toFloat())

@Composable
fun Modifier.floatingSurface(): Modifier {
    val dark = isSystemInDarkTheme()
    val shadow = Color.Black.copy(alpha = if (dark) .42f else .16f)
    val edgeShadow = Color.Black.copy(alpha = if (dark) .30f else .09f)
    return dropShadow(CircleShape, Shadow(22.dp, shadow, (-1).dp, DpOffset(0.dp, 6.dp)))
        .dropShadow(CircleShape, Shadow(5.dp, edgeShadow, 0.dp, DpOffset(0.dp, 2.dp)))
        .clip(CircleShape).edge()
}

@Composable
internal fun CampusDock(layer: GraphicsLayer, pager: PagerState, ready: Boolean) {
    val scope = rememberCoroutineScope()
    var navigation by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf(false) }
    var draggedPosition by remember { mutableStateOf<Float?>(null) }
    val dark = isSystemInDarkTheme()

    fun select(index: Int) {
        val dragStart = draggedPosition
        navigation?.cancel()
        navigation = scope.launch(start = CoroutineStart.LAZY) {
            try {
                coroutineScope {
                    if (dragStart != null) {
                        launch {
                            animate(dragStart, index.toFloat(), animationSpec = tween(180, easing = FastOutSlowInEasing)) { position, _ ->
                                draggedPosition = position
                            }
                        }
                    }
                    pager.scroll {
                        val pages = pager.getOffsetDistanceInPages(index)
                        if (abs(pages) < .001f) return@scroll
                        val pageStride = pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing
                        if (pageStride <= 0) return@scroll
                        with(pager) { updateTargetPage(index) }
                        var moved = 0f
                        animate(
                            initialValue = 0f,
                            targetValue = pages * pageStride,
                            animationSpec = tween((230 + abs(pages) * 105).toInt(), easing = FastOutSlowInEasing),
                        ) { offset, _ -> moved += scrollBy(offset - moved) }
                        with(pager) { updateCurrentPage(index) }
                    }
                }
            } finally {
                if (navigation === coroutineContext[Job]) draggedPosition = null
            }
        }
        navigation?.start()
    }
    val go by rememberUpdatedState(::select)
    // After a drag, keep the pill at its destination until the pager catches up.
    fun travel(): Float = draggedPosition ?: (pager.currentPage + pager.currentPageOffsetFraction)
    val pressure by animateFloatAsState(if (pressed) 1f else 0f,
        if (pressed) Motion.touch() else Motion.release())
    val layout = windowLayout
    val vertical = layout.rail
    val bounds = when (layout) {
        WindowLayout.Expanded -> Modifier.width(68.dp).height(304.dp)
        WindowLayout.Medium -> Modifier.width(408.dp)
        WindowLayout.Compact -> Modifier.fillMaxWidth(.87f)
    }
    Box(bounds, contentAlignment = Alignment.Center) {
        Box(if (layout == WindowLayout.Compact) Modifier.widthIn(max = 328.dp) else Modifier) {
            Box(Modifier.fillMaxWidth().floatingSurface().selectableGroup()
                .pointerInput(vertical) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val widthPx = (if (vertical) size.height else size.width).toFloat()
                        val heightPx = (if (vertical) size.width else size.height).toFloat()
                        pressed = true
                        var dragging = false
                        var released = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.singleOrNull() ?: break
                                if (change.id != down.id || change.isConsumed) break
                                val x = if (vertical) change.position.y else change.position.x
                                val y = if (vertical) change.position.x else change.position.y
                                val start = if (vertical) down.position.y else down.position.x
                                change.consume()
                                if (y !in -heightPx..heightPx * 2 || x !in -heightPx..widthPx + heightPx) break
                                if (change.pressed && (dragging || abs(x - start) >= viewConfiguration.touchSlop)) {
                                    if (!dragging) {
                                        val previous = navigation
                                        navigation = null
                                        previous?.cancel()
                                        dragging = true
                                    }
                                    draggedPosition = dockPosition(x / widthPx)
                                }
                                if (!change.pressed) {
                                    released = true
                                    go(dockPosition(x / widthPx).roundToInt())
                                    break
                                }
                            }
                        } finally {
                            if (dragging && !released) go(pager.currentPage)
                            pressed = false
                        }
                    }
                }) {
                if (vertical) Box(Modifier.matchParentSize().background(scheme.surfaceContainer))
                else if (ready) Frost(layer, Modifier.matchParentSize())
                else Box(Modifier.matchParentSize().background(scheme.surfaceVariant.copy(alpha = .70f)))
                val shade = scheme.onSurface
                // One shared highlight. It compresses under the finger and follows the pager on page swipes.
                Box(Modifier.matchParentSize()) {
                    val part = 1f / Section.entries.size
                    val pill = if (vertical) Modifier.fillMaxHeight(part).fillMaxWidth()
                        else Modifier.fillMaxWidth(part).fillMaxHeight()
                    Box(pill.padding(3.dp)
                        .graphicsLayer {
                            val inset = 3.dp.toPx()
                            val p = pressure.coerceIn(0f, 1f)
                            val length = if (vertical) size.height else size.width
                            val stretch = minOf(inset, length * .045f) * p
                            val x = travel()
                            val offset = x * (length + inset * 2) + (1 - 2 * x / Section.entries.lastIndex) * stretch
                            val elongation = 1f + 2 * stretch / length.coerceAtLeast(1f)
                            translationX = if (vertical) 0f else offset
                            translationY = if (vertical) offset else 0f
                            scaleX = if (vertical) 1f - .065f * p else elongation
                            scaleY = if (vertical) elongation else 1f - .065f * p
                            alpha = (if (dark) .15f else .065f) + .09f * p
                        }.background(shade, CircleShape))
                }
                val item: @Composable (Int, Section, Modifier) -> Unit = { i, section, cell ->
                        Column(cell
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                selected = pager.currentPage == i
                                onClick { go(i); true }
                            }
                            .graphicsLayer {
                                val p = pressure.coerceIn(0f, 1f) * (1 - abs(i - travel())).coerceIn(0f, 1f)
                                alpha = 1f - .36f * p
                                scaleX = 1f - .045f * p
                                scaleY = scaleX
                            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            DockIcon(section, shade)
                            Text(section.title, style = fonts.footnote2, color = shade, fontWeight = FontWeight.Medium,
                                maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                                    minFontSize = fonts.footnote2.fontSize * .8f, maxFontSize = fonts.footnote2.fontSize))
                        }
                }
                if (vertical) {
                    Column(Modifier.fillMaxSize()) {
                        Section.entries.forEachIndexed { i, section ->
                            item(i, section, Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                        .heightIn(min = if (layout.tablet) 60.dp else 52.dp)) {
                        Section.entries.forEachIndexed { i, section ->
                            item(i, section, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}
