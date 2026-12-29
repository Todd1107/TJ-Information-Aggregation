package com.toddvibeslop.tjinformationaggregation.notices

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Use one in-memory session snapshot for both the identity check and the read-only requests.
internal class CanvasSessionTransport(
    private val cookie: String,
    private val http: CanvasHttpTransport = UrlConnectionCanvasHttpTransport(),
) : CanvasHttpTransport {
    override suspend fun get(url: String, headers: Map<String, String>): CanvasHttpResponse {
        require(CanvasUrlPolicy.isAllowedApiUrl(url))
        val result = http.get(url, mapOf(
            "Accept" to "application/json+canvas-string-ids",
            "X-Requested-With" to "XMLHttpRequest",
            "Cookie" to cookie,
        ))
        return result.copy(body = result.body.trimStart().removePrefix("while(1);"))
    }
}

internal data class AssignmentDetails(
    val items: List<CanvasIncomingAssignment> = emptyList(),
    val warning: String? = null,
)

internal suspend fun assignmentDetails(
    userId: String?,
    session: suspend () -> CanvasApiClient? = {
        withContext(Dispatchers.IO) {
            runCatching { CookieManager.getInstance().getCookie("${CanvasUrlPolicy.ORIGIN}/api/v1/users/self") }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { CanvasApiClient(CanvasSessionTransport(it)) }
        }
    },
): AssignmentDetails {
    if (userId == null) return AssignmentDetails(warning = "请重新检查订阅以绑定 Canvas 账号")
    val api = session() ?: return AssignmentDetails(warning = "请登录 Canvas 网页后刷新作业详情")
    val first = api.fetchIdentity("")
    val verified = if (first is CanvasApiResult.Failure &&
        first.category in setOf(CanvasErrorCategory.NETWORK, CanvasErrorCategory.SERVER)) {
        kotlinx.coroutines.delay(900)
        api.fetchIdentity("")
    } else first
    if (verified is CanvasApiResult.Failure) return AssignmentDetails(warning = when (verified.category) {
        CanvasErrorCategory.AUTH, CanvasErrorCategory.FORBIDDEN -> "请重新登录 Canvas 网页后刷新作业详情"
        else -> "无法核对 Canvas 账号，请稍后刷新"
    })
    require(verified is CanvasApiResult.Success)
    if (verified.value != userId) return AssignmentDetails(warning = "Canvas 账号不一致，未更新作业详情")
    val result = api.fetchCourses("")
    if (result !is CanvasApiResult.Success) return AssignmentDetails(warning = "无法读取 Canvas 作业课程")
    val items = mutableListOf<CanvasIncomingAssignment>()
    var partial = false
    for (course in result.value.filterNot { it.accessRestrictedByDate }.take(100)) {
        when (val page = api.fetchAssignments("", listOf(course))) {
            is CanvasApiResult.Success -> items += page.value
            is CanvasApiResult.Failure -> {
                partial = true
                if (page.category !in setOf(CanvasErrorCategory.FORBIDDEN, CanvasErrorCategory.FORMAT)) break
            }
        }
    }
    return AssignmentDetails(items, if (partial) "部分课程作业详情未更新" else null)
}
