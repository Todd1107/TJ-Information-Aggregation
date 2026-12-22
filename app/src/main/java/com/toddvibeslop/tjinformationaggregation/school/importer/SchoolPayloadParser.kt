package com.toddvibeslop.tjinformationaggregation.school.importer

import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import com.toddvibeslop.tjinformationaggregation.school.model.Course
import com.toddvibeslop.tjinformationaggregation.school.model.Exam
import com.toddvibeslop.tjinformationaggregation.school.model.ExamDraft
import com.toddvibeslop.tjinformationaggregation.school.model.IssueSeverity
import com.toddvibeslop.tjinformationaggregation.school.model.Meeting
import com.toddvibeslop.tjinformationaggregation.school.model.ParseIssue
import com.toddvibeslop.tjinformationaggregation.school.model.ParseResult
import com.toddvibeslop.tjinformationaggregation.school.model.Term
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableDraft
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.abs

/**
 * Validates the untrusted JSON object returned by the bundled read-only JavaScript.
 * The script is only a reader; all structural, range and completeness checks are repeated here.
 */
object SchoolPayloadParser {
    private const val MAX_JSON_CHARS = 2_000_000
    private const val MAX_COURSES = 300
    private const val MAX_MEETINGS = 2_000
    private const val MAX_EXAMS = 500
    private const val MAX_ISSUES = 100
    private const val MAX_FIELD = 300
    private val json = Json { ignoreUnknownKeys = true }
    private val courseCode = Regex("""^[A-Z0-9_-]{2,32}$""")
    private val examTime = Regex(
        """^(\d{4}-\d{2}-\d{2})\s+第\s*(\d+)\s*周\s+星期([一二三四五六日])\s+(\d{1,2}):(\d{2})\s*-\s*(\d{1,2}):(\d{2})$""",
    )
    private val weekdays = mapOf(
        "一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5, "六" to 6, "日" to 7,
    )

    @Serializable
    private data class IssueDto(
        val severity: String = "error",
        val code: String = "SCRIPT_ISSUE",
        val message: String = "",
        val row: Int? = null,
    )

    @Serializable
    private data class EvidenceDto(
        val gridRows: Int = 0,
        val gridDays: Int = 0,
        val gridEntries: Int = 0,
        val detailRows: Int = 0,
        val weeklyDetailRows: Int = 0,
        val skippedNonWeekly: Int = 0,
    )

    @Serializable
    private data class CourseDto(
        val code: String = "",
        val name: String = "",
        val teachers: String = "",
        val requirement: String? = null,
        val studyType: String? = null,
        val assessment: String? = null,
        val credits: Double? = null,
        val note: String? = null,
        val campus: String? = null,
    )

    @Serializable
    private data class MeetingDto(
        val courseCode: String = "",
        val courseName: String = "",
        val teacher: String = "",
        val room: String = "",
        val day: Int = 0,
        val first: Int = 0,
        val last: Int = 0,
        val weeks: List<Int> = emptyList(),
    )

    @Serializable
    private data class TimetablePayload(
        val schema: Int = 0,
        val kind: String = "",
        val complete: Boolean = false,
        val term: String = "",
        val courses: List<CourseDto> = emptyList(),
        val meetings: List<MeetingDto> = emptyList(),
        val issues: List<IssueDto> = emptyList(),
        val evidence: EvidenceDto? = null,
    )

    @Serializable
    private data class ExamRowDto(
        val index: Int? = null,
        val code: String = "",
        val name: String = "",
        val time: String = "",
        val location: String = "",
        val status: String = "",
        val note: String = "",
    )

    @Serializable
    private data class ExamPayload(
        val schema: Int = 0,
        val kind: String = "",
        val complete: Boolean = false,
        val term: String = "",
        val examType: String = "",
        val total: Int = -1,
        val rows: List<ExamRowDto> = emptyList(),
        val issues: List<IssueDto> = emptyList(),
    )

    fun parseTimetable(
        raw: String,
        term: Term = TongjiSchoolConfig.term("validation"),
    ): ParseResult<TimetableDraft> {
        if (raw.length > MAX_JSON_CHARS) return fail("PAYLOAD_TOO_LARGE", "课表数据超过大小限制")
        val payload = try {
            json.decodeFromString<TimetablePayload>(raw)
        } catch (_: Exception) {
            return fail("INVALID_JSON", "课表数据不是约定的 JSON 对象")
        }
        val issues = mutableListOf<ParseIssue>()
        payload.issues.take(MAX_ISSUES).forEach { issues += it.toIssue() }
        if (payload.issues.size > MAX_ISSUES) {
            issues += error("TOO_MANY_ISSUES", "页面返回的问题列表超过限制")
        }
        if (payload.schema != 1) issues += error("SCHEMA_MISMATCH", "课表脚本版本不匹配")
        if (payload.kind != "timetable") issues += error("KIND_MISMATCH", "返回的数据不是课表")
        if (!payload.complete) issues += error("INCOMPLETE_DATA", "页面课表尚未完整加载")
        if (payload.term != term.name) {
            issues += error("TERM_MISMATCH", "请先在网页选择 ${term.name}")
        }
        if (payload.courses.size > MAX_COURSES) issues += error("TOO_MANY_COURSES", "课程数量超过限制")
        if (payload.meetings.size > MAX_MEETINGS) issues += error("TOO_MANY_MEETINGS", "安排数量超过限制")

        val evidence = payload.evidence
        if (evidence == null) {
            issues += error("MISSING_EVIDENCE", "缺少页面完整性证据")
        } else {
            val expectedPeriods = term.periods.size
            if (evidence.gridRows != expectedPeriods || evidence.gridDays != 7) {
                issues += error("GRID_INCOMPLETE", "周课表表头或节次不完整")
            }
            if (evidence.gridEntries != payload.meetings.size) {
                issues += error("GRID_COUNT_MISMATCH", "周网格条数与解析结果不一致")
            }
            if (evidence.weeklyDetailRows != payload.courses.size) {
                issues += error("COURSE_COUNT_MISMATCH", "课程明细条数与解析结果不一致")
            }
            if (evidence.detailRows < evidence.weeklyDetailRows ||
                evidence.skippedNonWeekly != evidence.detailRows - evidence.weeklyDetailRows
            ) {
                issues += error("DETAIL_COUNT_MISMATCH", "课程明细的跳过记录数不一致")
            }
        }

        val courses = linkedMapOf<String, Course>()
        payload.courses.forEachIndexed { index, dto ->
            val code = dto.code.trim()
            val name = dto.name.trim()
            if (!courseCode.matches(code)) {
                issues += error("INVALID_COURSE_CODE", "第 ${index + 1} 门课程的课程号格式不正确")
                return@forEachIndexed
            }
            if (name.isEmpty() || name.length > MAX_FIELD) {
                issues += error("INVALID_COURSE_NAME", "第 ${index + 1} 门课程的课程名无效")
                return@forEachIndexed
            }
            if (courses.containsKey(code)) {
                issues += error("DUPLICATE_COURSE", "课程号 $code 重复")
                return@forEachIndexed
            }
            if (dto.credits != null && (!dto.credits.isFinite() || dto.credits < 0.0 || dto.credits > 100.0)) {
                issues += error("INVALID_CREDITS", "课程 $code 的学分无效")
            }
            if (listOf(dto.teachers, dto.requirement, dto.studyType, dto.assessment, dto.note, dto.campus)
                    .any { (it?.length ?: 0) > MAX_FIELD }
            ) {
                issues += error("FIELD_TOO_LONG", "课程 $code 的说明字段过长")
            }
            courses[code] = Course(
                code = code,
                name = name,
                teachers = dto.teachers.trim(),
                requirement = dto.requirement.clean(),
                studyType = dto.studyType.clean(),
                assessment = dto.assessment.clean(),
                credits = dto.credits,
                note = dto.note.clean(),
                campus = dto.campus.clean(),
            )
        }

        val meetings = mutableListOf<Meeting>()
        val seenMeetings = hashSetOf<String>()
        val coursesWithMeetings = hashSetOf<String>()
        payload.meetings.forEachIndexed { index, dto ->
            val code = dto.courseCode.trim()
            val course = courses[code]
            if (course == null) {
                issues += error("UNKNOWN_COURSE", "第 ${index + 1} 条安排引用了未知课程 $code")
                return@forEachIndexed
            }
            if (dto.courseName.trim() != course.name) {
                issues += error("COURSE_NAME_MISMATCH", "第 ${index + 1} 条安排的课程名与课程明细不一致")
                return@forEachIndexed
            }
            if (dto.day !in 1..7) {
                issues += error("INVALID_DAY", "第 ${index + 1} 条安排的星期越界")
                return@forEachIndexed
            }
            if (dto.first !in 1..term.periods.size || dto.last !in 1..term.periods.size || dto.first > dto.last) {
                issues += error("INVALID_PERIOD", "第 ${index + 1} 条安排的节次无效")
                return@forEachIndexed
            }
            val weeks = dto.weeks.distinct().sorted()
            if (weeks.isEmpty() || weeks.any { it !in term.teachingFirstWeek..term.teachingLastWeek }) {
                issues += error("INVALID_WEEKS", "第 ${index + 1} 条安排的教学周次无效")
                return@forEachIndexed
            }
            if (dto.teacher.length > MAX_FIELD || dto.room.length > MAX_FIELD) {
                issues += error("FIELD_TOO_LONG", "第 ${index + 1} 条安排的教师或地点过长")
                return@forEachIndexed
            }
            if (dto.teacher.isBlank()) {
                issues += warning("MISSING_TEACHER", "第 ${index + 1} 条安排缺少教师")
            }
            if (dto.room.isBlank()) {
                issues += warning("MISSING_ROOM", "第 ${index + 1} 条安排缺少地点")
            }
            val meeting = Meeting(
                courseCode = code,
                courseName = course.name,
                teacher = dto.teacher.trim(),
                room = dto.room.trim(),
                day = dto.day,
                first = dto.first,
                last = dto.last,
                weeks = weeks,
            )
            if (!seenMeetings.add(meeting.signature)) {
                issues += warning("DUPLICATE_MEETING", "第 ${index + 1} 条安排重复，已去重")
                return@forEachIndexed
            }
            coursesWithMeetings += code
            meetings += meeting
        }
        if (meetings.isEmpty()) issues += error("NO_MEETINGS", "没有可导入的课程安排")
        courses.keys.filterNot { it in coursesWithMeetings }.forEach { code ->
            issues += error("COURSE_WITHOUT_MEETING", "课程 $code 没有可排入周课表的安排")
        }
        ImportComparison.findConflicts(meetings).forEach { conflict ->
            issues += warning(
                "TIME_CONFLICT",
                "时间冲突：${conflict.first.courseName} 与 ${conflict.second.courseName}，" +
                    WeeksParser.format(conflict.weeks),
            )
        }
        return ParseResult(
            TimetableDraft(courses = courses.values.toList(), meetings = meetings),
            issues.take(MAX_ISSUES),
        )
    }

    fun parseExams(
        raw: String,
        term: Term = TongjiSchoolConfig.term("validation"),
    ): ParseResult<ExamDraft> {
        if (raw.length > MAX_JSON_CHARS) return fail("PAYLOAD_TOO_LARGE", "考试数据超过大小限制")
        val payload = try {
            json.decodeFromString<ExamPayload>(raw)
        } catch (_: Exception) {
            return fail("INVALID_JSON", "考试数据不是约定的 JSON 对象")
        }
        val issues = mutableListOf<ParseIssue>()
        payload.issues.take(MAX_ISSUES).forEach { issues += it.toIssue() }
        if (payload.issues.size > MAX_ISSUES) issues += error("TOO_MANY_ISSUES", "页面返回的问题列表超过限制")
        if (payload.schema != 1) issues += error("SCHEMA_MISMATCH", "考试脚本版本不匹配")
        if (payload.kind != "exam") issues += error("KIND_MISMATCH", "返回的数据不是考试")
        if (!payload.complete) issues += error("INCOMPLETE_DATA", "页面考试数据尚未完整加载")
        if (payload.term != term.name) issues += error("TERM_MISMATCH", "请先在网页选择 ${term.name}")
        if (payload.examType.isBlank()) issues += error("MISSING_EXAM_TYPE", "未读取到考试类型")
        if (payload.rows.size > MAX_EXAMS) issues += error("TOO_MANY_EXAMS", "考试数量超过限制")
        if (payload.total != payload.rows.size) {
            issues += error("INCOMPLETE_PAGINATION", "当前页考试条数与分页总数不一致，请停留在第一页并等待加载")
        }

        val exams = linkedMapOf<String, Exam>()
        var skippedUndated = 0
        payload.rows.forEachIndexed { index, dto ->
            val time = dto.time.trim()
            if (time.isEmpty()) {
                skippedUndated += 1
                return@forEachIndexed
            }
            val code = dto.code.trim()
            val name = dto.name.trim()
            if (code.isEmpty() || name.isEmpty()) {
                issues += error("MISSING_EXAM_FIELD", "第 ${index + 1} 条有日期的考试缺少课程号或课程名")
                return@forEachIndexed
            }
            val match = examTime.matchEntire(time)
            if (match == null) {
                issues += error("INVALID_EXAM_TIME", "第 ${index + 1} 条考试的日期格式无法识别")
                return@forEachIndexed
            }
            val date = try {
                LocalDate.parse(match.groupValues[1])
            } catch (_: DateTimeException) {
                issues += error("INVALID_EXAM_DATE", "第 ${index + 1} 条考试的日期无效")
                return@forEachIndexed
            }
            val declaredWeek = match.groupValues[2].toIntOrNull()
            val weekday = weekdays.getValue(match.groupValues[3])
            if (date.dayOfWeek.value != weekday) {
                issues += error("EXAM_WEEKDAY_MISMATCH", "第 ${index + 1} 条考试的星期与日期不一致")
                return@forEachIndexed
            }
            if (declaredWeek != term.weekOf(date) || declaredWeek !in 1..term.totalWeeks) {
                issues += error("EXAM_WEEK_MISMATCH", "第 ${index + 1} 条考试的周次与校历不一致")
                return@forEachIndexed
            }
            val start = try {
                LocalTime.of(match.groupValues[4].toInt(), match.groupValues[5].toInt())
            } catch (_: DateTimeException) {
                issues += error("INVALID_EXAM_TIME", "第 ${index + 1} 条考试的开始时间无效")
                return@forEachIndexed
            }
            val end = try {
                LocalTime.of(match.groupValues[6].toInt(), match.groupValues[7].toInt())
            } catch (_: DateTimeException) {
                issues += error("INVALID_EXAM_TIME", "第 ${index + 1} 条考试的结束时间无效")
                return@forEachIndexed
            }
            if (!end.isAfter(start)) {
                issues += error("INVALID_EXAM_TIME_RANGE", "第 ${index + 1} 条考试的结束时间必须晚于开始时间")
                return@forEachIndexed
            }
            if (listOf(dto.location, dto.status, dto.note).any { it.length > MAX_FIELD }) {
                issues += error("FIELD_TOO_LONG", "第 ${index + 1} 条考试的字段过长")
                return@forEachIndexed
            }
            val exam = Exam(
                courseCode = code,
                courseName = name,
                startAt = LocalDateTime.of(date, start).toString(),
                endAt = LocalDateTime.of(date, end).toString(),
                location = dto.location.trim(),
                status = dto.status.trim(),
                note = dto.note.clean(),
            )
            val existing = exams[exam.id]
            if (existing != null && existing != exam) {
                issues += error("DUPLICATE_EXAM", "第 ${index + 1} 条考试与已有记录冲突")
            } else {
                exams[exam.id] = exam
            }
        }
        return ParseResult(
            ExamDraft(
                exams = exams.values.toList(),
                skippedUndated = skippedUndated,
                examType = payload.examType.trim(),
            ),
            issues.take(MAX_ISSUES),
        )
    }

    private fun IssueDto.toIssue(): ParseIssue = ParseIssue(
        severity = if (severity.equals("warning", ignoreCase = true)) IssueSeverity.WARNING else IssueSeverity.ERROR,
        code = code.take(60).ifBlank { "SCRIPT_ISSUE" },
        message = message.take(MAX_FIELD).ifBlank { "页面返回了未说明的问题" },
        row = row,
    )

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun error(code: String, message: String) =
        ParseIssue(IssueSeverity.ERROR, code, message)

    private fun warning(code: String, message: String) =
        ParseIssue(IssueSeverity.WARNING, code, message)

    private fun <T> fail(code: String, message: String): ParseResult<T> =
        ParseResult(null, listOf(error(code, message)))
}
