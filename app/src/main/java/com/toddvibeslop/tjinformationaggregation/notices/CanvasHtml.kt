package com.toddvibeslop.tjinformationaggregation.notices

import java.security.MessageDigest

object CanvasHtml {
    private val scriptOrStyle = Regex(
        """(?is)<(script|style)\b[^>]*>.*?</\1\s*>""",
    )
    private val breakTag = Regex("""(?i)<br\s*/?>""")
    private val listItem = Regex("""(?i)<li\b[^>]*>""")
    private val blockEnd = Regex(
        """(?i)</(p|div|li|h[1-6]|tr|section|article|blockquote)\s*>""",
    )
    private val anyTag = Regex("""(?s)<[^>]+>""")
    private val numericEntity = Regex("""&#(x?[0-9a-fA-F]+);""")
    private val spaces = Regex("""[\t\u000B\f ]+""")
    private val blankLines = Regex("""\n{3,}""")
    private val namedEntities = linkedMapOf(
        "&nbsp;" to " ",
        "&lt;" to "<",
        "&gt;" to ">",
        "&quot;" to "\"",
        "&apos;" to "'",
        "&ndash;" to "–",
        "&mdash;" to "—",
        "&hellip;" to "…",
        "&lsquo;" to "‘",
        "&rsquo;" to "’",
        "&ldquo;" to "“",
        "&rdquo;" to "”",
        "&middot;" to "·",
        "&bull;" to "•",
        "&amp;" to "&",
    )

    fun toPlainText(html: String): String {
        var text = html.replace(scriptOrStyle, " ")
        text = text.replace(breakTag, "\n")
        text = text.replace(listItem, "\n• ")
        text = text.replace(blockEnd, "\n")
        text = text.replace(anyTag, " ")
        text = decodeEntities(text)
        text = text.replace("\r\n", "\n").replace('\r', '\n')
        text = text.lines().joinToString("\n") { line ->
            line.replace(spaces, " ").trim()
        }
        return text.replace(blankLines, "\n\n").trim()
    }

    fun summary(plainText: String, maxChars: Int = 180): String {
        val collapsed = plainText.replace(Regex("""\s+"""), " ").trim()
        return if (collapsed.length <= maxChars) collapsed else collapsed.take(maxChars).trimEnd() + "…"
    }

    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun decodeEntities(input: String): String {
        var text = numericEntity.replace(input) { match ->
            val raw = match.groupValues[1]
            val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                raw.drop(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull()
            }
            if (codePoint != null && Character.isValidCodePoint(codePoint) &&
                codePoint !in 0xD800..0xDFFF
            ) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        namedEntities.forEach { (entity, value) -> text = text.replace(entity, value, ignoreCase = true) }
        return text
    }
}
