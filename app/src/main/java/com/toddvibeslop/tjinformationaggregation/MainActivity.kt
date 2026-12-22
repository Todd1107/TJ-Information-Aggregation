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
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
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

private enum class Section(val title: String, val icon: ImageVector, val headline: String, val hint: String) {
    Schedule("课表", Icons.Outlined.CalendarMonth, "课表尚未开放", "后续可从教务网站导入学期课表"),
    Notices("通知", Icons.Outlined.Notifications, "通知尚未开放", "后续将在这里汇总学校和课程平台的通知"),
    More("其他", Icons.Outlined.GridView, "暂无其他功能", "这里为后续工具预留"),
    Profile("我的", Icons.Outlined.Person, "个人设置尚未开放", "后续可在这里管理账户和同步偏好")
}

@Composable
private fun CampusApp() {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        background = Color(0xFF101419), surfaceContainer = Color(0xFF20262D),
        primary = Color(0xFF8BBEFF), onSurfaceVariantSummary = Color(0xFFB0BAC6)
    ) else lightColorScheme(
        background = Color(0xFFF4F6FA), surfaceContainer = Color.White,
        primary = Color(0xFF195DC6), onSurfaceVariantSummary = Color(0xFF576578)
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
            Box(Modifier.size(88.dp).background(colors.primary.copy(alpha = .10f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(section.icon, null, Modifier.size(42.dp), tint = colors.primary)
            }
            Spacer(Modifier.height(20.dp))
            Text(section.headline, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Spacer(Modifier.height(8.dp))
            Text(section.hint, fontSize = 15.sp, color = colors.onSurfaceVariantSummary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.weight(1.25f))
    }
}

@Composable
private fun CampusDock(pager: PagerState) {
    val colors = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var travel by remember { mutableStateOf<Job?>(null) }
    BoxWithConstraints(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 480.dp)
            .fillMaxWidth().shadow(8.dp, CircleShape).background(colors.surfaceContainer).padding(6.dp)
    ) {
        val slot = maxWidth / Section.entries.size
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset {
                IntOffset((slot.toPx() * (pager.currentPage + pager.currentPageOffsetFraction)).toInt(), 0)
            }.width(slot).fillMaxHeight().background(colors.primary.copy(alpha = .12f), CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Section.entries.forEachIndexed { index, section ->
                val selected = pager.currentPage == index
                val tint = if (selected) colors.primary else colors.onSurfaceVariantSummary
                Column(
                    Modifier.weight(1f).selectable(selected, role = Role.Tab) {
                        travel?.cancel()
                        travel = scope.launch {
                            pager.animateScrollToPage(index, animationSpec = folmeSpring(damping = .96f, response = .285f))
                        }
                    }.heightIn(min = 56.dp).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(section.icon, null, Modifier.size(24.dp), tint = tint)
                    Text(section.title, color = tint, fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
