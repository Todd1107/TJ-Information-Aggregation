package com.toddvibeslop.tjinformationaggregation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.miuixShape
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.DialogLayout

private class PromptBackdrop(val layer: GraphicsLayer) {
    var count by mutableIntStateOf(0)
}

private val LocalPrompt = staticCompositionLocalOf<PromptBackdrop> { error("Missing PromptHost") }

@Composable
internal fun PromptHost(content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { PromptBackdrop(layer) }
    CompositionLocalProvider(LocalPrompt provides backdrop) {
        Scaffold(contentWindowInsets = WindowInsets(0)) { _ ->
            Box(Modifier.fillMaxSize().capture(layer) { backdrop.count > 0 }
                .then(if (backdrop.count > 0) Modifier.clearAndSetSemantics {} else Modifier)) { content() }
        }
    }
}

private const val closeMs = 195

@Composable
internal fun GlassPrompt(
    title: String, message: String, action: String, dismiss: () -> Unit,
    destructive: Boolean = false, single: Boolean = false, enabled: Boolean = true,
    detail: (@Composable ColumnScope.() -> Unit)? = null,
    confirm: () -> Unit,
) {
    val backdrop = LocalPrompt.current
    val visible = remember { mutableStateOf(true) }
    var accepted by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf(false) }
    DisposableEffect(backdrop) {
        attached = true
        backdrop.count++
        onDispose { attached = false; backdrop.count-- }
    }
    fun finish(ok: Boolean) {
        if (!visible.value || (ok && !enabled)) return
        accepted = ok
        visible.value = false
    }
    // Keep the originating screen alive until the exit completes. Never run an action on disposal.
    DialogLayout(visible, enterTransition = EnterTransition.None,
        exitTransition = fadeOut(snap(delayMillis = closeMs)),
        dimAlpha = remember { mutableFloatStateOf(.68f) },
        dimEnterTransition = fadeIn(tween(245)), dimExitTransition = fadeOut(tween(closeMs)),
        onDismissFinished = {
            if (attached) {
                if (accepted && enabled) confirm() else dismiss()
            }
        }) {
        BackHandler { finish(false) }
        val tablet = windowLayout.tablet
        val dark = isSystemInDarkTheme()
        val shape = miuixShape(if (tablet) 36.dp else 46.dp)
        val travel = remember { Animatable(0f) }
        LaunchedEffect(visible.value) {
            if (visible.value) travel.animateTo(1f, spring(dampingRatio = .87f, stiffness = 430f))
            else travel.animateTo(0f, tween(closeMs, easing = CubicBezierEasing(.32f, 0f, .62f, 1f)))
        }
        Box(Modifier.fillMaxSize().clickable(null, null) { finish(false) }
            .safeDrawingPadding().imePadding().padding(12.dp),
            contentAlignment = if (tablet) Alignment.Center else Alignment.BottomCenter) {
            Box(Modifier.widthIn(max = 448.dp).fillMaxWidth().graphicsLayer {
                val t = travel.value
                if (tablet) {
                    scaleX = .9f + .1f * t
                    scaleY = scaleX
                    alpha = t.coerceIn(0f, 1f)
                } else translationY = (1f - t) * (size.height + 48.dp.toPx())
            }.clip(shape).pointerInput(Unit) { detectTapGestures {} }.semantics { dialog(); paneTitle = title }) {
                Frost(backdrop.layer, Modifier.matchParentSize(), glass = scheme.surfaceVariant,
                    opacity = if (dark) .69f else .54f, blurRadius = 34.dp)
                if (!dark) Box(Modifier.matchParentSize().background(Color.Black.copy(.045f)))
                Box(Modifier.matchParentSize().border(1.dp, Color.White.copy(if (dark) .14f else .76f), shape))
                Column(Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = fonts.title4,
                            textAlign = TextAlign.Center, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                        if (message.isNotBlank()) Text(message, Modifier.fillMaxWidth(), style = fonts.body1,
                            textAlign = if (message.length <= 21) TextAlign.Center else TextAlign.Start,
                            color = scheme.onSurface.copy(.85f))
                        detail?.invoke(this)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!single) PromptButton("取消", Modifier.weight(1f)) { finish(false) }
                        PromptButton(action, Modifier.weight(1f), primary = !destructive, destructive = destructive,
                            enabled = enabled) { finish(true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptButton(label: String, modifier: Modifier, primary: Boolean = false,
                         destructive: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    val fill = if (primary) scheme.primary else scheme.onSurface.copy(if (isSystemInDarkTheme()) .13f else .075f)
    val ink = when {
        destructive -> if (isSystemInDarkTheme()) Color(0xFFFF7069) else Color(0xFFCF302E)
        primary -> scheme.onPrimary
        else -> scheme.onSurface
    }
    Box(modifier.heightIn(min = 50.dp).clip(miuixShape(17.dp)).background(fill.copy(alpha = fill.alpha * if (enabled) 1f else .45f))
        .press(enabled = enabled, click = click).semantics { role = Role.Button }.padding(8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = ink, fontWeight = FontWeight.Medium, style = fonts.body1, textAlign = TextAlign.Center)
    }
}
