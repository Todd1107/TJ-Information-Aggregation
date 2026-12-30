package com.toddvibeslop.tjinformationaggregation.notices

import java.net.URI

object CanvasUrlPolicy {
    const val HOST = "canvas.tongji.edu.cn"
    const val ORIGIN = "https://$HOST"

    fun isAllowedApiUrl(raw: String): Boolean {
        val uri = parse(raw) ?: return false
        if (uri.rawUserInfo != null) return false
        val path = checkedPath(uri) ?: return false
        return path.startsWith("/api/v1/") && !path.contains("..") && !path.contains('\\')
    }

    fun isAllowedWebUrl(raw: String): Boolean {
        val uri = parse(raw) ?: return false
        if (uri.rawUserInfo != null) return false
        val path = checkedPath(uri) ?: return false
        return path.startsWith("/courses/") && !path.contains("..") && !path.contains('\\')
    }

    fun normalizedWebUrl(raw: String): String? {
        val uri = parse(raw) ?: return null
        if (!isAllowedWebUrl(raw)) return null
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        return "https://${HOST.lowercase()}$port${uri.rawPath}"
    }

    private val escapedSeparator = Regex("%(?:2f|5c|25|00)", RegexOption.IGNORE_CASE)

    private fun checkedPath(uri: URI): String? {
        val raw = uri.rawPath ?: return null
        if (escapedSeparator.containsMatchIn(raw) || uri.path.split('/').any { it == "." || it == ".." }) return null
        return raw
    }

    private fun parse(raw: String): URI? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.host.equals(HOST, ignoreCase = true)) return null
        if (uri.port != -1 && uri.port != 443) return null
        return uri
    }
}
