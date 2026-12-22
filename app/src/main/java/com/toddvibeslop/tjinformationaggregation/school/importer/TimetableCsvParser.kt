package com.toddvibeslop.tjinformationaggregation.school.importer

import com.toddvibeslop.tjinformationaggregation.school.model.Course
import com.toddvibeslop.tjinformationaggregation.school.model.IssueSeverity
import com.toddvibeslop.tjinformationaggregation.school.model.Meeting
import com.toddvibeslop.tjinformationaggregation.school.model.ParseIssue
import com.toddvibeslop.tjinformationaggregation.school.model.ParseResult
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableDraft

/**
 * Pure-Kotlin parser for the internal, synthetic handoff format in docs/school-import.md.
 * This is not a parser for an official Tongji export.
 */
object TimetableCsvParser {
    private val requiredColumns = listOf(
        "课程号", "课程名", "教师", "星期", "起节", "止节", "周次", "地点",
    )
    private const val MAX_CHARS = 1_000_000
    private const val MAX_RECORDS = 5_000

    private data class CsvRecord(val line: Int, val fields: List<String>)
    private class CsvFormatException(message: String) : IllegalArgumentException(message)

    fun parse(
        text: String,
        totalWeeks: Int = 16,
        periodCount: Int = 11,
    ): ParseResult<TimetableDraft> {
        if (text.length > MAX_CHARS) return failure("FILE_TOO_LARGE", "文件内容超过大小限制")
        val body = text.removePrefix("\uFEFF")
        if (body.isBlank()) return failure("EMPTY_FILE", "文件为空")
        if (body.trimStart().startsWith("<")) {
            return failure("NOT_CSV", "内容是网页而不是 CSV，可能仍停留在登录页")
        }

        val records = try {
            parseRecords(body)
        } catch (error: CsvFormatException) {
            return failure("INVALID_CSV", error.message ?: "CSV 引号或换行格式不正确")
        }
        if (records.isEmpty()) return failure("EMPTY_FILE", "文件为空")
        if (records.size > MAX_RECORDS) return failure("TOO_MANY_ROWS", "记录数超过限制")

        val header = records.first().fields.map { it.trim() }
        val missingColumns = requiredColumns.filter { it !in header }
        if (missingColumns.isNotEmpty()) {
            return failure(
                "MISSING_COLUMNS",
                "缺少必要列：${missingColumns.joinToString("、")}",
            )
        }
        val column = requiredColumns.associateWith { header.indexOf(it) }
        val issues = mutableListOf<ParseIssue>()
        val courses = linkedMapOf<String, Course>()
        val meetings = mutableListOf<Meeting>()
        val seenMeetings = hashSetOf<String>()

        records.drop(1).forEach { record ->
            if (record.fields.all { it.isBlank() }) return@forEach
            fun value(name: String): String = column.getValue(name).let { index ->
                record.fields.getOrNull(index)?.trim().orEmpty()
            }

            val missingValues = requiredColumns.filter { value(it).isEmpty() }
            if (missingValues.isNotEmpty()) {
                issues += error(
                    "MISSING_VALUE",
                    "该行缺少字段：${missingValues.joinToString("、")}",
                    record.line,
                )
                return@forEach
            }

            val code = value("课程号")
            val name = value("课程名")
            val teacher = value("教师")
            val room = value("地点")
            val day = value("星期").toIntOrNull()
            val first = value("起节").toIntOrNull()
            val last = value("止节").toIntOrNull()
            if (day == null || day !in 1..7) {
                issues += error("INVALID_DAY", "星期必须在 1 到 7 之间", record.line)
                return@forEach
            }
            if (first == null || last == null || first !in 1..periodCount || last !in 1..periodCount) {
                issues += error("INVALID_PERIOD", "节次必须在 1 到 $periodCount 之间", record.line)
                return@forEach
            }
            if (first > last) {
                issues += error("INVALID_PERIOD_RANGE", "起节不能大于止节", record.line)
                return@forEach
            }
            val weeks = try {
                WeeksParser.parse(value("周次"), totalWeeks)
            } catch (error: IllegalArgumentException) {
                issues += error("INVALID_WEEKS", error.message ?: "周次无法识别", record.line)
                return@forEach
            }

            val existing = courses[code]
            if (existing != null && existing.name != name) {
                issues += error("COURSE_NAME_CONFLICT", "同一课程号对应了不同课程名", record.line)
                return@forEach
            }
            val meeting = Meeting(
                courseCode = code,
                courseName = name,
                teacher = teacher,
                room = room,
                day = day,
                first = first,
                last = last,
                weeks = weeks,
            )
            if (!seenMeetings.add(meeting.signature)) return@forEach
            courses.putIfAbsent(code, Course(code = code, name = name, teachers = teacher))
            meetings += meeting
        }

        ImportComparison.findConflicts(meetings).forEach { conflict ->
            issues += ParseIssue(
                severity = IssueSeverity.WARNING,
                code = "TIME_CONFLICT",
                message = "时间冲突：${conflict.first.courseName} 与 ${conflict.second.courseName}，" +
                    WeeksParser.format(conflict.weeks),
            )
        }
        if (courses.isEmpty()) {
            if (issues.none { it.severity == IssueSeverity.ERROR }) {
                issues += error("NO_ROWS", "没有可导入的课程")
            }
            return ParseResult(null, issues)
        }
        return ParseResult(
            TimetableDraft(courses = courses.values.toList(), meetings = meetings),
            issues,
        )
    }

    private fun failure(code: String, message: String): ParseResult<TimetableDraft> =
        ParseResult(null, listOf(ParseIssue(IssueSeverity.ERROR, code, message)))

    private fun error(code: String, message: String, line: Int? = null): ParseIssue =
        ParseIssue(IssueSeverity.ERROR, code, message, line)

    private fun parseRecords(input: String): List<CsvRecord> {
        val records = mutableListOf<CsvRecord>()
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldTouched = false
        var line = 1
        var recordLine = 1
        var i = 0

        fun finishRecord() {
            fields += field.toString()
            field.clear()
            fieldTouched = false
            if (fields.any { it.isNotBlank() }) records += CsvRecord(recordLine, fields.toList())
            fields.clear()
        }

        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i += 1
                    }
                } else {
                    if (ch == '\n') line += 1
                    field.append(ch)
                    i += 1
                }
                continue
            }
            when (ch) {
                '"' -> {
                    if (fieldTouched) throw CsvFormatException("第 $line 行引号位置不正确")
                    inQuotes = true
                    fieldTouched = true
                    i += 1
                }
                ',' -> {
                    fields += field.toString()
                    field.clear()
                    fieldTouched = false
                    i += 1
                }
                '\r', '\n' -> {
                    if (ch == '\r' && i + 1 < input.length && input[i + 1] == '\n') i += 1
                    finishRecord()
                    line += 1
                    recordLine = line
                    i += 1
                }
                else -> {
                    field.append(ch)
                    fieldTouched = true
                    i += 1
                }
            }
        }
        if (inQuotes) throw CsvFormatException("存在未闭合的引号")
        if (fieldTouched || field.isNotEmpty() || fields.isNotEmpty()) finishRecord()
        return records
    }
}
