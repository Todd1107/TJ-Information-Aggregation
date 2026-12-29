package com.toddvibeslop.tjinformationaggregation.notices

import android.app.Notification
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.toddvibeslop.tjinformationaggregation.notices.data.EncryptedFileStore
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class CaptureGroup(val source: PushSource, val name: String) {
    init { require(source.chat && name.isNotBlank() && name.length <= 256) }
}

@Serializable
internal data class ChatLine(val time: Long, val sender: String?, val text: String?)

@Serializable
internal data class RawGroupNotice(
    val application: String, val group: String, val postedAt: Long, val notificationId: Int,
    val title: String?, val conversationTitle: String?, val text: String?, val bigText: String?,
    val lines: List<String>, val messages: List<ChatLine>,
)

// Capture only the text fields of this notification. Never serialize extras, intents, links to
// attachments, user profiles, another app's notification group summary, or historical messages.
@Suppress("DEPRECATION")
internal fun captureNotice(source: PushSource, n: Notification, posted: Long, id: Int,
                          groups: List<CaptureGroup>): RawGroupNotice? {
    if (!source.chat || n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return null
    val extras = n.extras
    fun field(key: String) = extras.getCharSequence(key)?.toString()
    val title = field(Notification.EXTRA_TITLE)
    val conversation = field(Notification.EXTRA_CONVERSATION_TITLE)
    if (extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION) &&
        !extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) return null
    if (conversation == null && extras.containsKey(Notification.EXTRA_MESSAGES)) return null
    // No case folding, prefix stripping, substring, fuzzy or content-based fallback.
    val name = conversation ?: title ?: return null
    if (groups.none { it.source == source && it.name == name }) return null
    val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.let {
        Notification.MessagingStyle.Message.getMessagesFromBundleArray(it)
    }.orEmpty().map { ChatLine(it.timestamp, it.senderPerson?.name?.toString(), it.text?.toString()) }
    return RawGroupNotice(source.packageName, name, posted, id, title, conversation,
        field(Notification.EXTRA_TEXT), field(Notification.EXTRA_BIG_TEXT),
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty(), messages)
}

internal data class CaptureState(
    val groups: List<CaptureGroup> = emptyList(), val startedAt: Long = 0, val count: Int = 0,
    val loaded: Boolean = false, val failed: Boolean = false,
) {
    val enabled get() = startedAt > 0
}

internal const val CAPTURE_LIMIT = 2000
internal data class LocalExport(val name: String, val uri: android.net.Uri)

// Separate from the inbox DB. Each snapshot is independently encrypted and atomic so adding a
// message never rewrites the history. Configuration and data use different Keystore aliases.
internal class GroupCapture(context: Context, private val folder: String = "group_capture") {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(folder, Context.MODE_PRIVATE)
    private val config = EncryptedFileStore(app, "$folder/groups", "juji_${folder}_config")
    private val lock = Mutex()
    private val current = MutableStateFlow(CaptureState())
    val state = current.asStateFlow()
    val startedAt get() = prefs.getLong("started", 0)
    private fun record(name: String) = EncryptedFileStore(app, "$folder/$name", "juji_${folder}_data")
    private fun files() = File(app.noBackupFilesDir, folder).listFiles().orEmpty()
        .filter { it.name.endsWith(".record") }.sortedBy { it.name }

    private suspend fun loadLocked(): CaptureState {
        if (!current.value.loaded) {
            val groups = if (config.exists()) Json.decodeFromString<List<CaptureGroup>>(requireNotNull(config.load()))
                else emptyList()
            current.value = CaptureState(groups, startedAt, files().size, loaded = true)
        }
        return current.value
    }

    suspend fun load() = withContext(Dispatchers.IO) { lock.withLock { loadLocked() } }

    suspend fun configure(groups: List<CaptureGroup>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val old = loadLocked()
            check(!old.enabled && groups.distinct().size == groups.size)
            config.save(Json.encodeToString(groups))
            current.value = old.copy(groups = groups.toList(), failed = false)
        }
    }

    private fun setStart(value: Long) {
        check(prefs.edit().putLong("started", value).commit())
        current.value = current.value.copy(startedAt = value)
    }

    suspend fun enable(enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (enabled) {
                val old = loadLocked()
                check(old.groups.isNotEmpty() && old.count < CAPTURE_LIMIT)
            }
            setStart(if (enabled) System.currentTimeMillis() else 0L)
        }
    }

    suspend fun capture(source: PushSource, notification: Notification, posted: Long, id: Int, session: Long) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (session == 0L || session != startedAt || posted < session) return@withLock
                val old = loadLocked()
                if (old.count >= CAPTURE_LIMIT) return@withLock
                val raw = captureNotice(source, notification, posted, id, old.groups) ?: return@withLock
                val json = Json.encodeToString(raw)
                val entry = record("$posted-${CanvasHtml.sha256(json)}.record")
                if (entry.exists()) return@withLock
                entry.save(json)
                val count = old.count + 1
                current.value = old.copy(count = count, failed = false)
                if (count == CAPTURE_LIMIT) setStart(0L)
            }
        }

    fun reportFailure() { current.value = current.value.copy(failed = true) }

    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            setStart(0L)
            // Only the capture data key and records are removed. The group list remains available.
            val entries = files()
            entries.drop(1).forEach { check(it.delete()) }
            entries.firstOrNull()?.let { record(it.name).clear() }
            current.value = current.value.copy(count = 0, failed = false)
        }
    }

    // Stream directly to the local primary Downloads collection. No network, generic document
    // picker, chooser, upload API, or cleartext staging file. Roll back incomplete downloads.
    suspend fun export(): LocalExport = withContext(Dispatchers.IO) {
        lock.withLock {
            val entries = files()
            check(entries.isNotEmpty())
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
            val filename = "JuJi-groups-$stamp.json"
            val resolver = app.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/JuJi")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
            try {
                checkNotNull(resolver.openOutputStream(uri)).bufferedWriter().use { out ->
                    out.write("[\n")
                    entries.forEachIndexed { i, file ->
                        if (i > 0) out.write(",\n")
                        out.write(checkNotNull(record(file.name).load()))
                    }
                    out.write("\n]\n")
                }
                check(resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) == 1)
                LocalExport(filename, uri)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
    }

    companion object {
        @Volatile private var instance: GroupCapture? = null
        fun get(context: Context): GroupCapture = instance ?: synchronized(this) {
            instance ?: GroupCapture(context).also { instance = it }
        }
    }
}
