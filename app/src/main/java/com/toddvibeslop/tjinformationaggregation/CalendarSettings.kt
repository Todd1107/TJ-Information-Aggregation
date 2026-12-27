package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.toddvibeslop.tjinformationaggregation.school.model.Term
import kotlinx.coroutines.*
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun CalendarSettings(term: Term, onTerms: () -> Unit, onClose: () -> Unit) {
    SecondaryScreen("课程设置", onClose, horizontal = 16.dp) {
        SettingsSection("学期") {
            ActionCard("学期与归档", term.name + " · 新建学期或识别校历", onClick = onTerms)
        }
        PlanSettings()
    }
}

internal data class CalendarDraft(
    val year: Int, val semester: Int, val monday: LocalDate?, val teaching: Int?, val exams: Int?,
)

// Some vertical Chinese PDFs put the range separators at the end of the text layer.
internal fun parseCalendar(text: String): CalendarDraft? {
    val s = text.replace(Regex("""[\s　]"""), "").replace(Regex("[~～—–－至]"), "-")
    val headers = Regex("""(20\d\d)-(20\d\d)学年第([一二12])学期""").findAll(s)
        .map { it.groupValues.drop(1) }.distinct().toList()
    val (start, end, part) = headers.singleOrNull() ?: return null
    val year = start.toInt()
    if (end.toInt() != year + 1) return null
    val semester = if (part == "一" || part == "1") 1 else 2
    // Never take the next semester's opening date from the notes column.
    val current = s.substringBefore("下学期")
    fun date(kind: String): LocalDate? {
        val match = Regex("""(20\d\d)年(\d{1,2})月(\d{1,2})日$kind""").find(current) ?: return null
        val (y, m, d) = match.destructured
        return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
    }
    val monday = date("开学")?.takeIf { it.dayOfWeek == DayOfWeek.MONDAY && it.year == year + semester - 1 }
    val teaching = Regex("""第1-?(\d{1,2})周(?:为)?(?:理论)?教学周""").find(s)
        ?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..24 }
    val exams = teaching?.let { weeks ->
        val last = Regex("""第${weeks + 1}-?(\d{1,2})周(?:为)?考试周""").find(s)?.groupValues?.get(1)?.toInt()
        val finish = date("结束")
        val total = if (monday != null && finish != null && finish >= monday)
            ChronoUnit.WEEKS.between(monday, finish).toInt() + 1 else null
        if (last != null && total != null && last != total) null
        else (last ?: total)?.minus(weeks)?.takeIf { it in 0..4 }
    }
    return CalendarDraft(year, semester, monday, teaching, exams)
}

private class CalendarProblem(val reason: String) : Exception()

private fun readCalendar(context: Context, uri: Uri): CalendarDraft {
    if (Build.VERSION.SDK_INT < 35) throw CalendarProblem("识别校历需要 Android 15 或更高版本，请手动填写")
    val temp = File.createTempFile("calendar", ".pdf", context.cacheDir)
    try {
        val input = context.contentResolver.openInputStream(uri) ?: throw CalendarProblem("无法打开文件，请重新选择")
        input.use { stream ->
            temp.outputStream().use { out ->
                val buffer = ByteArray(8192)
                var size = 0
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    size += n
                    if (size > 10 * 1024 * 1024) throw CalendarProblem("请选择不超过 10 MB 的校历 PDF")
                    out.write(buffer, 0, n)
                }
            }
        }
        ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                for (i in 0 until minOf(3, pdf.pageCount)) {
                    pdf.openPage(i).use { page ->
                        val text = page.textContents.joinToString("\n") { it.text }
                        parseCalendar(text.take(100_000))?.let { return it }
                    }
                }
            }
        }
        throw CalendarProblem("未识别到唯一的学年和学期，请选择单学期文字版校历或手动填写")
    } finally {
        temp.delete()
    }
}

@Composable
internal fun CalendarImporter(busy: Boolean, onReading: (Boolean) -> Unit, fill: (CalendarDraft) -> Unit) {
    if (Build.VERSION.SDK_INT < 35) {
        Text("当前系统请手动填写学期信息，PDF 识别需要 Android 15 或更高版本", color = scheme.onSurfaceVariantSummary, style = fonts.body2)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            onReading(true)
            try {
                val draft = withContext(Dispatchers.IO) { readCalendar(context, uri) }
                fill(draft)
                val missing = listOfNotNull(
                    if (draft.monday == null) "第一周周一" else null,
                    if (draft.teaching == null) "教学周" else null,
                    if (draft.exams == null) "考试周" else null,
                )
                message = if (missing.isEmpty()) "已回填校历，请核对学期信息"
                    else "未能确认" + missing.joinToString("、") + "，请手动核对并补全"
            } catch (e: CancellationException) { throw e }
            catch (e: CalendarProblem) { message = e.reason }
            catch (_: Exception) { message = "无法读取校历，请选择未加密的 PDF 或手动填写" }
            finally { onReading(false) }
        }
    }
    SettingsSection("手动填写或从 PDF 识别") {
        ActionCard("识别校历", if (busy) "处理中…" else "选择同济大学单学期校历，自动填写下方信息") {
            if (!busy) chooser.launch(arrayOf("application/pdf"))
        }
    }
    if (message.isNotBlank()) Text(message, color = scheme.onSurfaceVariantSummary, style = fonts.body2)
}
