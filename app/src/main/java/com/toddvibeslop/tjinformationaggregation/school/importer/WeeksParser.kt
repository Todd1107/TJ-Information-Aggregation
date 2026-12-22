package com.toddvibeslop.tjinformationaggregation.school.importer

/** Parses the human-readable week lists used by both the handoff CSV and the school page. */
object WeeksParser {
    private val range = Regex("""^(\d+)\s*-\s*(\d+)\s*(单|双)?$""")
    private val single = Regex("""^(\d+)\s*(单|双)?$""")

    fun parse(raw: String, maxWeek: Int): List<Int> {
        require(maxWeek > 0) { "maxWeek must be positive" }
        val tokens = raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        require(tokens.isNotEmpty()) { "周次为空" }
        val result = sortedSetOf<Int>()
        tokens.forEach { token ->
            range.matchEntire(token)?.let { match ->
                val start = match.groupValues[1].toIntOrNull() ?: error("周次格式不正确")
                val end = match.groupValues[2].toIntOrNull() ?: error("周次格式不正确")
                require(start in 1..maxWeek && end in 1..maxWeek) { "周次超出 1-$maxWeek" }
                require(start <= end) { "周次范围起点大于终点" }
                val parity = match.groupValues[3]
                (start..end).forEach { week ->
                    when (parity) {
                        "单" -> if (week % 2 == 1) result += week
                        "双" -> if (week % 2 == 0) result += week
                        else -> result += week
                    }
                }
                return@forEach
            }
            single.matchEntire(token)?.let { match ->
                val week = match.groupValues[1].toIntOrNull() ?: error("周次格式不正确")
                require(week in 1..maxWeek) { "周次超出 1-$maxWeek" }
                when (match.groupValues[2]) {
                    "单" -> require(week % 2 == 1) { "周次奇偶与单周不符" }
                    "双" -> require(week % 2 == 0) { "周次奇偶与双周不符" }
                }
                result += week
                return@forEach
            }
            error("无法识别的周次：$token")
        }
        return result.toList()
    }

    fun format(weeks: Collection<Int>): String {
        val sorted = weeks.distinct().sorted()
        if (sorted.isEmpty()) return "无"
        val parts = mutableListOf<String>()
        var start = sorted.first()
        var previous = start
        fun flush() {
            parts += if (start == previous) "$start" else "$start–$previous"
        }
        for (week in sorted.drop(1)) {
            if (week == previous + 1) {
                previous = week
            } else {
                flush()
                start = week
                previous = week
            }
        }
        flush()
        return "第 ${parts.joinToString("、")} 周"
    }
}
