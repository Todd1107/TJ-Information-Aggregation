package com.toddvibeslop.tjinformationaggregation.notices

import java.io.StringReader
import java.net.URI
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.Serializable
import org.w3c.dom.Element
import org.xml.sax.InputSource

@Serializable
data class CanvasRss(val courseId: String, val name: String, val url: String)

@Serializable
data class CanvasFeeds(
    val calendar: String,
    val courses: List<CanvasRss>,
    val total: Int,
    val userId: String? = null,
    val missingNames: List<String> = emptyList(),
) {
    fun validate() {
        require(total in 1..100 && courses.size in 1..total)
        require(missingNames.size <= total && missingNames.all { it.isNotBlank() && it.length <= 160 })
        require(courses.map { it.courseId }.distinct().size == courses.size)
        require(validUrl(calendar, ".ics"))
        require(courses.all { it.courseId.matches(Regex("[0-9]+")) && validUrl(it.url, ".rss") })
        require(userId == null || userId.matches(Regex("[0-9]+")))
    }

    private fun validUrl(raw: String, suffix: String): Boolean {
        val uri = URI(raw)
        return raw.length <= 4096 && uri.scheme == "https" && uri.host == CanvasUrlPolicy.HOST &&
            uri.port in listOf(-1, 443) && uri.rawUserInfo == null && uri.fragment == null &&
            uri.path.startsWith("/feeds/") && uri.normalize().path == uri.path &&
            uri.path.split('/').none { it == "." || it == ".." } &&
            !Regex("%(?:2f|5c|25)", RegexOption.IGNORE_CASE).containsMatchIn(uri.rawPath) &&
            (uri.path.endsWith(suffix, true) || (suffix == ".rss" && uri.path.startsWith("/feeds/announcements/")))
    }
}

internal object CanvasFeedParser {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val dateTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val assignmentPath = Regex("/courses/(\\d+)/assignments/(\\d+)")
    private val noticePath = Regex("/courses/(\\d+)/(?:discussion_topics|announcements)/(\\d+)")

    fun announcements(body: String, course: CanvasRss): List<CanvasIncomingNotice> {
        require(!body.contains("<!DOCTYPE", ignoreCase = true))
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(body))).documentElement
        require(root.localName in setOf("rss", "feed"))
        val entries = root.getElementsByTagNameNS("*", if (root.localName == "rss") "item" else "entry")
        require(entries.length <= 1000)
        return (0 until entries.length).mapNotNull { index ->
            val item = entries.item(index) as Element
            fun field(name: String) = item.getElementsByTagNameNS("*", name).item(0)?.textContent?.trim().orEmpty()
            val title = field("title").take(500)
            val link = item.getElementsByTagNameNS("*", "link").item(0) as? Element
            val raw = link?.getAttribute("href").orEmpty().ifEmpty { field("link") }
            val url = CanvasUrlPolicy.normalizedWebUrl(raw) ?: return@mapNotNull null
            val path = noticePath.matchEntire(URI(url).path) ?: return@mapNotNull null
            if (path.groupValues[1] != course.courseId || title.isBlank()) return@mapNotNull null
            val date = field("pubDate").ifBlank { field("published") }.ifBlank { field("updated") }
            val posted = runCatching { ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
                .recoverCatching { OffsetDateTime.parse(date).toInstant() }.getOrNull()?.toEpochMilli()
                ?: return@mapNotNull null
            val plain = CanvasHtml.toPlainText(field("description").ifBlank { field("content") })
                .take(CanvasSyncPolicy.MAX_BODY_CHARS)
            CanvasIncomingNotice("course_${course.courseId}:${path.groupValues[2]}", course.courseId,
                course.name, title, CanvasHtml.summary(plain), plain, null, url, posted, posted,
                CanvasHtml.sha256("$title\n$plain"))
        }.also { require(entries.length == 0 || it.isNotEmpty()) }
    }

    fun calendar(body: String, courses: List<CanvasRss>): List<CanvasIncomingAssignment> {
        val text = body.trim().replace(Regex("\\r?\\n[ \\t]"), "")
        require(text.startsWith("BEGIN:VCALENDAR") && text.endsWith("END:VCALENDAR"))
        val names = courses.associate { it.courseId to it.name }
        val items = mutableListOf<CanvasIncomingAssignment>()
        val fields = mutableMapOf<String, String>()
        var event = false
        for (line in text.lineSequence()) {
            when (line.trimEnd()) {
                "BEGIN:VEVENT" -> {
                    event = true
                    fields.clear()
                }
                "END:VEVENT" -> {
                    event = false
                    if (fields["STATUS"] != "CANCELLED") {
                        assignment(fields, names)?.let { items.add(it) }
                    }
                }
                else -> if (event && ':' in line) {
                    fields[line.substringBefore(':').substringBefore(';').uppercase(Locale.ROOT)] =
                        line.substringAfter(':').trimEnd()
                }
            }
        }
        return items.sortedBy { it.dateOnly }.distinctBy { it.remoteId }
    }

    private fun assignment(fields: Map<String, String>, names: Map<String, String>): CanvasIncomingAssignment? {
        fun decode(value: String) = value.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";")
        val title = decode(fields["SUMMARY"].orEmpty()).take(500)
        if (title.isBlank()) return null
        val raw = fields["URL"].orEmpty()
        val official = CanvasUrlPolicy.normalizedWebUrl(raw)
        val path = official?.let { assignmentPath.matchEntire(URI(it).path) }
        val assignmentId = path?.groupValues?.get(2)
            ?: Regex("event-assignment-(\\d+)").matchEntire(fields["UID"].orEmpty())?.groupValues?.get(1)
            ?: return null
        val id = path?.groupValues?.get(1) ?: "calendar"
        val url = if (path != null) official else "${CanvasUrlPolicy.ORIGIN}/calendar"
        val date = fields["DTSTART"] ?: return null
        val due = runCatching {
            when {
                date.endsWith("Z") -> LocalDateTime.parse(date.dropLast(1), dateTime).atZone(ZoneId.of("UTC"))
                date.length == 8 -> LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE).atTime(23, 59).atZone(zone)
                else -> LocalDateTime.parse(date, dateTime).atZone(zone)
            }.toInstant().toEpochMilli()
        }.getOrNull() ?: return null
        val description = CanvasHtml.toPlainText(decode(fields["DESCRIPTION"].orEmpty())).take(100_000)
        return CanvasIncomingAssignment("$id:$assignmentId", id, names[id] ?: "Canvas 日历",
            title, description, due, null, null, null, emptyList(), url, false, null, null, null,
            CanvasHtml.sha256("$title\n$description\n$due"), dateOnly = date.length == 8)
    }
}