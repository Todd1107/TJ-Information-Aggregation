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

private sealed interface CalendarCheck {
    data object Valid : CalendarCheck
    data object NotPdf : CalendarCheck
    data object TooLarge : CalendarCheck
    data object Unreadable : CalendarCheck
    data object DifferentPdf : CalendarCheck
}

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
                    runCatching { checkCalendarFile(context, uri) }
                        .getOrDefault(CalendarCheck.Unreadable)
                }
                reading = false
                when (known) {
                    CalendarCheck.Valid -> {
                        onImported()
                        message = "已导入同济大学 2026—2027 学年第一学期校历。"
                    }
                    CalendarCheck.NotPdf -> message =
                        "请选择学校发布的校历 PDF。若已选 PDF，请检查文件能否打开。"
                    CalendarCheck.TooLarge -> message =
                        "校历文件超过 10 MB，请选择较小的 PDF。"
                    CalendarCheck.Unreadable -> message =
                        "无法读取文件，请重新选择校历或下载后重试。"
                    CalendarCheck.DifferentPdf -> message =
                        "暂时只支持同济大学 2026—2027 学年第一学期的原版校历。请检查学期和文件版本。"
                }
            }
        }
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(scheme.background).systemBarsPadding()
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

private fun checkCalendarFile(context: Context, uri: android.net.Uri): CalendarCheck {
    val stream = context.contentResolver.openInputStream(uri) ?: return CalendarCheck.Unreadable
    return stream.use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        val header = ByteArray(5)
        var headerLength = 0
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (headerLength < header.size) {
                val take = minOf(header.size - headerLength, count)
                System.arraycopy(buffer, 0, header, headerLength, take)
                headerLength += take
            }
            total += count
            if (total > 10 * 1024 * 1024) return CalendarCheck.TooLarge
            digest.update(buffer, 0, count)
        }
        if (headerLength < 5 || String(header, Charsets.US_ASCII) != "%PDF-") {
            return CalendarCheck.NotPdf
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } == calendarFingerprint) {
            CalendarCheck.Valid
        } else {
            CalendarCheck.DifferentPdf
        }
    }
}
