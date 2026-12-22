package com.toddvibeslop.tjinformationaggregation

import android.os.Bundle
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.draw.blur
import java.time.LocalDate
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { CampusApp() }
    }
}

internal enum class Section(val title: String, val icon: ImageVector, val headline: String, val hint: String = "") {
    Schedule("课表", Icons.Filled.CalendarMonth, ""),
    Notices("通知", Icons.Filled.Notifications, "通知尚未开放", "将汇总学校与课程平台的消息"),
    More("其他", Icons.Filled.GridView, "暂无其他功能"),
    Profile("我的", Icons.Filled.Person, "账户登录", "暂未开放")
}

@Composable
private fun CampusApp() {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        surfaceVariant = Color(0xFF323235), background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF1C1C1E),
        secondaryContainer = Color(0xFFDEAE40), onSurfaceVariantSummary = Color(0xFFAEAEB4), tertiaryContainer = Color(0xFF30CB52)
    ) else lightColorScheme(
        surfaceVariant = Color(0xFFFAFAFA), background = Color(0xFFF3F3F3), surface = Color(0xFFF3F3F3), surfaceContainer = Color.White,
        secondaryContainer = Color(0xFFF7C959), onSurfaceVariantSummary = Color(0xFF6D6D73), tertiaryContainer = Color(0xFF30CB52)
    )
    MiuixTheme(colors = colors) {
        val pager = rememberPagerState { Section.entries.size }
        val weeks = rememberPagerState(initialPage = DEMO_WEEK - 1) { WEEK_COUNT }
        val today = remember { LocalDate.now() }
        var selected by remember { mutableStateOf<Occurrence?>(null) }
        var dismissing by remember { mutableStateOf(false) }
        val blur by animateDpAsState(if (selected != null && !dismissing) 12.dp else 0.dp, Motion.settle())
        val layer = rememberGraphicsLayer()
        var anchor by remember { mutableStateOf(Rect.Zero) }
        var menu by remember { mutableStateOf<HeaderMenu?>(null) }
        var closing by remember { mutableStateOf(false) }
        val compact = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() < 560.dp }
        Box(Modifier.fillMaxSize().background(colors.background).blur(blur)) {
            HorizontalPager(
                pager, Modifier.fillMaxSize().capture(layer),
                flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Motion.paging),
                userScrollEnabled = menu == null && pager.settledPage != 0
            ) { index ->
                if (index == 0) Schedule(weeks, today) { selected = it }
                else Placeholder(Section.entries[index], compact)
            }
            CampusHeader(pager, layer, compact, weeks, menu != null) { kind, bounds ->
                if (!pager.isScrollInProgress) {
                    anchor = bounds
                    menu = kind
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = maxOf(
                24.dp, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ))) {
                CampusDock(layer, pager)
            }
            menu?.let { kind ->
                ScheduleMenu(kind, layer, anchor, closing, dismiss = { closing = true }) {
                    menu = null
                    closing = false
                }
            }
        }
        selected?.let { item ->
            LessonSheet(item, dismissing, { dismissing = true }) {
                selected = null
                dismissing = false
            }
        }
    }
}

@Composable
private fun Placeholder(section: Section, compact: Boolean) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp).padding(top = if (compact) 56.dp else 124.dp, bottom = 80.dp)) {
        if (section == Section.Profile) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp)
                .background(colors.surfaceContainer, RoundedCornerShape(24.dp))
                .press { /* 登录待接入 */ }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(section.icon, null, Modifier.size(28.dp), tint = colors.onSurface)
                Text(section.headline, Modifier.weight(1f), color = colors.onSurface, style = fonts.body1)
                Text(section.hint, color = colors.onSurfaceVariantSummary, style = fonts.body2)
            }
            return@Column
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val paper = RoundedCornerShape(16.dp)
            Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(54.dp).rotate(-12f).offset((-6).dp, (-5).dp)
                    .background(colors.secondaryContainer.copy(alpha = .52f), paper))
                Box(Modifier.size(56.dp).offset(6.dp, 3.dp).rotate(7f)
                    .background(colors.surfaceContainer.copy(alpha = .95f), paper)
                    .border(1.dp, colors.onSurface.copy(alpha = .06f), paper),
                    contentAlignment = Alignment.Center) {
                    Icon(section.icon, null, Modifier.size(32.dp), tint = colors.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(section.headline, style = MiuixTheme.textStyles.main,
                fontWeight = FontWeight.Medium, color = colors.onSurface)
            if (section.hint.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(section.hint, style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.weight(1.25f))
    }
}
