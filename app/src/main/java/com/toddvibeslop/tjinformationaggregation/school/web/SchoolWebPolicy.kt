package com.toddvibeslop.tjinformationaggregation.school.web

import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import java.net.URI

object SchoolWebPolicy {
    fun isAllowedNavigation(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        if (host !in TongjiSchoolConfig.allowedNavigationHosts) return false
        return uri.port == -1 || uri.port == 443
    }

    fun upgradeSchoolRedirect(raw: String): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) ||
            host !in TongjiSchoolConfig.allowedNavigationHosts ||
            uri.rawUserInfo != null || uri.port !in listOf(-1, 80)
        ) return null
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
        return "https://$host" + path + query + fragment
    }

    fun normalizedUrl(raw: String): String {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase() ?: return ""
        val host = uri.host?.lowercase() ?: return ""
        val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        return "$scheme://$host$port${uri.rawPath.orEmpty()}"
    }

    fun isAllowedExtraction(raw: String): Boolean =
        isAllowedNavigation(raw) && normalizedUrl(raw) in TongjiSchoolConfig.allowedExtractionUrls
}
