package com.toddvibeslop.tjinformationaggregation
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.SinkFeedback

internal val scheme @Composable get() = MiuixTheme.colorScheme
internal val fonts @Composable get() = MiuixTheme.textStyles
internal val chipHeight = 44.dp

object Motion {
    fun <T> touch() = folmeSpring<T>(damping = .9f, response = .16f)
    fun <T> release() = folmeSpring<T>(damping = .92f, response = .255f)
    // Match the settling behaviour of Miuix Dialog and BottomSheet respectively.
    fun <T> settle() = folmeSpring<T>(damping = .9f, response = .30f)
    // Pager animates a full screen in pixels and consumes taps until the spring settles.
    val title = folmeSpring<Float>(damping = .97f, response = .185f)
    val paging = folmeSpring<Float>(damping = .96f, response = .285f)
    val menu = folmeSpring<Float>(damping = .88f, response = .31f)
    val menuReturn = folmeSpring<Float>(damping = .82f, response = .265f)

    // Keep the lift ahead of the expanding surface. Continue past rest with
    // a reduced slope so a spring overshoot cannot reverse the direction.
    fun lift(p: Float, lead: Float) = p + lead * p * (1f - p).coerceAtLeast(0f)
    fun reveal(p: Float, start: Float, end: Float) = ((p - start) / (end - start)).coerceIn(0f, 1f)

    val button = SinkFeedback(animationSpec = release())
}

fun Modifier.press(longClick: (() -> Unit)? = null, enabled: Boolean = true, click: () -> Unit) =
    combinedClickable(enabled = enabled, interactionSource = null, indication = Motion.button,
        onLongClick = longClick, onClick = click)

@Composable
fun Modifier.edge(shape: Shape = CircleShape): Modifier {
    val on = scheme.onSurface
    val shade = scheme.windowDimming
    return border(Dp.Hairline, Brush.linearGradient(listOf(
        if (isSystemInDarkTheme()) on.copy(.22f) else scheme.surfaceContainer.copy(.9f),
        on.copy(.025f), shade.copy(.09f)
    )), shape)
}

val LocalHeaderSurface = compositionLocalOf<() -> Float> { { 1f } }

internal enum class ChipAction { Neutral, Primary, Destructive }

@Composable
internal fun HyperChip(label: String, modifier: Modifier = Modifier, action: ChipAction = ChipAction.Neutral,
              icon: ImageVector? = null,
              enabled: Boolean = true, click: () -> Unit) {
    if (icon == null && action == ChipAction.Primary) {
        top.yukonga.miuix.kmp.basic.TextButton(label, click, modifier, enabled, cornerRadius = chipHeight / 2,
            minHeight = chipHeight, minWidth = 0.dp, insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary())
        return
    }
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(999.dp)
    val fillColor = when {
        !enabled -> scheme.surfaceContainer
        action == ChipAction.Primary -> scheme.primary
        action == ChipAction.Destructive -> Color.White
        else -> scheme.surfaceContainer
    }
    val inkColor = when {
        !enabled -> scheme.onSurfaceVariantSummary
        action == ChipAction.Primary -> scheme.onPrimary
        action == ChipAction.Destructive -> Color(0xFFB32632)
        else -> scheme.onSurface
    }
    val fill by animateColorAsState(fillColor, Motion.settle())
    val ink by animateColorAsState(inkColor, Motion.settle())
    val shadow = if (dark) scheme.onSurface.copy(.05f) else scheme.windowDimming.copy(.04f)
    Box(modifier.height(chipHeight).then(
        if (icon != null) Modifier.width(chipHeight) else Modifier)
        .press(enabled = enabled, click = click), contentAlignment = Alignment.Center) {
        val surface = LocalHeaderSurface.current
        Box(Modifier.matchParentSize().graphicsLayer { alpha = surface() }
            .dropShadow(shape, Shadow(24.dp, shadow, (-2).dp, DpOffset(0.dp,6.dp)))
            .background(fill, shape).edge(shape))
        if (icon != null) Icon(icon, label, tint = ink)
        else Text(label, Modifier.padding(horizontal = 24.dp), color = ink,
            style = fonts.body2, fontWeight = if (enabled && action != ChipAction.Neutral) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

fun Modifier.capture(layer: GraphicsLayer, sampleBackdrop: () -> Boolean) = drawWithContent {
    if (sampleBackdrop()) {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    } else drawContent()
}

@Composable
fun Frost(
    layer: GraphicsLayer,
    modifier: Modifier,
    glass: Color = scheme.surfaceVariant,
    opacity: Float = .70f,
    blurRadius: Dp = 24.dp,
    localOrigin: Boolean = false,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val tint = glass.copy(opacity)
    val background = scheme.background
    val sampling = if (localOrigin) modifier else modifier.onGloballyPositioned { origin = it.positionInRoot() }
    Box(sampling.clipToBounds()) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val sample = rememberGraphicsLayer()
            Canvas(Modifier.matchParentSize().drawWithCache {
                // Blur a smaller surface. This avoids a full-resolution GPU pass on every scroll frame.
                val factor = .33f
                val radius = blurRadius.toPx() * factor
                val margin = (radius * 2f).toInt()
                val sampleSize = IntSize(
                    (size.width * factor).toInt() + 2 * margin + 1,
                    (size.height * factor).toInt() + 2 * margin + 1,
                )
                sample.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                onDrawBehind {
                    // Include pixels outside the panel so the blur has no hard edge at its border.
                    sample.record(size = sampleSize) {
                        // The pager is transparent between cards. Flatten it before blurring.
                        drawRect(background)
                        translate(margin - origin.x * factor, margin - origin.y * factor) {
                            scale(factor, Offset.Zero) { drawLayer(layer) }
                        }
                    }
                    scale(1f / factor, Offset.Zero) {
                        translate(-margin.toFloat(), -margin.toFloat()) { drawLayer(sample) }
                    }
                }
            }) {}
        }
        Box(Modifier.matchParentSize().background(if (android.os.Build.VERSION.SDK_INT >= 31) tint else glass))
    }
}
