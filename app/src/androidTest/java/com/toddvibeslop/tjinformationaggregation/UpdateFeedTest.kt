package com.toddvibeslop.tjinformationaggregation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateFeedTest {
    private val digest = "sha256:" + "a".repeat(64)

    private fun release(tag: String, hash: String = digest, size: Long = 3000L) =
        JSONObject().put("tag_name", tag).put("prerelease", true)
            .put("body", "更新内容\nAPK SHA-256\n$hash")
            .put("assets", JSONArray().put(JSONObject().put("name", "JuJi-$tag.apk")
                .put("size", size).put("digest", hash)))

    @Test fun selectsHighestUsablePreviewAcrossIncompleteReleases() {
        val feed = JSONArray().put(release("alpha-0.9.3")).put(release("alpha-0.10.0"))
            .put(release("alpha-0.11.0").put("draft", true))
            .put(release("alpha-0.11.1", hash = "")).put(release("alpha-0.11.2", size = 0))
            .put(JSONObject()).put(release("alpha-0.9.9"))
        val best = requireNotNull(selectUpdate("alpha-0.9.2", feed))
        assertEquals("alpha-0.10.0", best.tag)
        assertEquals("更新内容", best.notes)
        assertEquals(digest.removePrefix("sha256:"), best.sha)
        assertNull(selectUpdate(best.tag, feed))
    }

    @Test fun onlyAcceptsExpectedApkAndBoundedSize() {
        val wrongName = release("alpha-0.10.0")
        wrongName.getJSONArray("assets").getJSONObject(0).put("name", "other.apk")
        val feed = JSONArray().put(wrongName).put(release("alpha-0.11.0", size = Long.MAX_VALUE))
        assertNull(selectUpdate("alpha-0.9.2", feed))
    }
}
