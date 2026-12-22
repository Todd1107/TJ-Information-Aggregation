package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward

private const val calendarFingerprint = "9d297fa8ede2895c69b5eb96aa5ff7839067bb4850115106422e0871afb544ee"

internal fun calendarPreferences(context: Context) =
    context.getSharedPreferences("school_calendar", Context.MODE_PRIVATE)

@Composable
internal fun CalendarSettings(imported: Boolean, onImported: () -> Unit, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !reading) {
            reading = true
            message = null
            scope.launch {
                val known = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val digest = MessageDigest.getInstance("SHA-256")
                            val buffer = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 10 * 1024 * 1024)
                                digest.update(buffer, 0, count)
                            }
                            digest.digest().joinToString("") { "%02x".format(it) } == calendarFingerprint
                        } == true
                    }.getOrDefault(false)
                }
                reading = false
                if (known) {
                    onImported()
                    message = "已导入同济大学 2026—2027 学年第一学期校历。"
                } else {
                    message = "无法识别此文件。请选择同济大学 2026—2027 学年第一学期校历原版 PDF。"
                }
            }
        }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(scheme.background).safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HyperChip("返回", icon = MiuixIcons.ChevronBackward, click = onClose)
        Text("课程设置", color = scheme.onSurface, style = fonts.title1)
        Text("校历导入", color = scheme.onSurface, style = fonts.title3)
        Text(if (imported) "已启用 · 第 1 周从 ${TongjiSchoolConfig.FIRST_MONDAY} 开始，共 ${TongjiSchoolConfig.TOTAL_WEEKS} 周"
            else "选择同济大学 2026—2027 学年第一学期校历原版 PDF，启用实际学期日期和周次。",
            color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        HyperChip(if (reading) "正在识别…" else "选择校历 PDF",
            action = ChipAction.Primary, enabled = !reading) {
            if (!reading) chooser.launch(arrayOf("application/pdf"))
        }
        message?.let { Text(it, color = scheme.onSurface, style = fonts.body2) }
    }
}
