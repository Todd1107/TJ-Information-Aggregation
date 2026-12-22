package com.toddvibeslop.tjinformationaggregation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.anim.folmeSpring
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

private enum class Section(val title: String, val icon: ImageVector, val headline: String, val hint: String = "") {
    Schedule("课表", Icons.Filled.CalendarMonth, "课表尚未开放", "将支持从教务网站导入"),
    Notices("通知", Icons.Filled.Notifications, "通知尚未开放", "将汇总学校与课程平台的消息"),
    More("其他", Icons.Filled.GridView, "暂无其他功能"),
    Profile("我的", Icons.Filled.Person, "个人设置尚未开放", "将支持管理账户与同步设置")
}

@Composable
private fun CampusApp() {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF1C1C1E),
        secondaryContainer = Color(0xFFDEAE40), onSurfaceVariantSummary = Color(0xFFAEAEB4), tertiaryContainer = Color(0xFF30CB52)
    ) else lightColorScheme(
        background = Color(0xFFF3F3F3), surface = Color(0xFFF3F3F3), surfaceContainer = Color.White,
        secondaryContainer = Color(0xFFF7C959), onSurfaceVariantSummary = Color(0xFF6D6D73), tertiaryContainer = Color(0xFF30CB52)
    )
    MiuixTheme(colors = colors) {
        val pager = rememberPagerState { Section.entries.size }
        Column(
            Modifier.fillMaxSize().background(colors.background).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
                Placeholder(Section.entries[index])
            }
            CampusDock(pager)
        }
    }
}

@Composable
private fun Placeholder(section: Section) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(section.title, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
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

@Composable
private fun CampusDock(pager: PagerState) {
    val colors = MiuixTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val shade = colors.onSurface
    val shadow = shade.copy(alpha = if (dark) .065f else .115f)
    val highlight = shade.copy(alpha = if (dark) .15f else .065f)
    val scope = rememberCoroutineScope()
    var travel by remember { mutableStateOf<Job?>(null) }
    BoxWithConstraints(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 340.dp)
            .fillMaxWidth()
            .dropShadow(CircleShape, Shadow(24.dp, shadow, (-2).dp, DpOffset(0.dp, 4.dp)))
            .clip(CircleShape).background(colors.surfaceContainer).padding(4.dp)
    ) {
        val slot = maxWidth / Section.entries.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset {
                IntOffset((slot.toPx() * (pager.currentPage + pager.currentPageOffsetFraction)).toInt(), 0)
            }.width(slot).fillMaxHeight().background(highlight, CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Section.entries.forEachIndexed { index, section ->
                val selected = pager.currentPage == index
                val tint = shade
                Column(
                    Modifier.weight(1f).selectable(selected, role = Role.Tab) {
                        travel?.cancel()
                        travel = scope.launch {
                            pager.animateScrollToPage(index, animationSpec = folmeSpring(damping = .96f, response = .285f))
                        }
                    }.heightIn(min = 48.dp).padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(section.icon, null, Modifier.size(24.dp), tint = tint)
                    Text(section.title, color = tint, style = MiuixTheme.textStyles.footnote2,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
