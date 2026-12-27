package com.toddvibeslop.tjinformationaggregation.notices.data

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.notices.CanvasFeeds
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

@Serializable
data class CanvasCredential(
    val accountKey: String,
    val userId: String? = null,
    val feeds: CanvasFeeds? = null,
)

/** Encrypted subscriptions retain the original key alias across upgrades. */
class CanvasCredentialStore(context: Context) {
    private val store = EncryptedFileStore(context, "canvas_credential.v1", "juji_canvas_access_token")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): CanvasCredential? {
        val plain = store.load() ?: return null
        val saved = runCatching { json.decodeFromString<CanvasCredential>(plain) }.getOrNull() ?: return null
        if (json.parseToJsonElement(plain).jsonObject.containsKey("token")) save(saved)
        return saved
    }

    suspend fun save(credential: CanvasCredential) = store.save(json.encodeToString(credential))
    suspend fun clear() = store.clear()
}
