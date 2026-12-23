package com.toddvibeslop.tjinformationaggregation.notices

object CanvasLinkHeader {
    private val link = Regex("""<([^>]+)>\s*;\s*rel\s*=\s*"?([^",;]+)"?""", RegexOption.IGNORE_CASE)

    fun next(header: String?): String? = parse(header)["next"]

    fun parse(header: String?): Map<String, String> {
        if (header.isNullOrBlank()) return emptyMap()
        return buildMap {
            link.findAll(header).forEach { match ->
                val relation = match.groupValues[2].trim().lowercase()
                if (relation.isNotEmpty()) put(relation, match.groupValues[1].trim())
            }
        }
    }
}
