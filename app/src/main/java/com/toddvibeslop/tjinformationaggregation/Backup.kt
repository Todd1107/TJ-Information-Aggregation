package com.toddvibeslop.tjinformationaggregation

import android.content.Context
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import com.toddvibeslop.tjinformationaggregation.school.data.*
import com.toddvibeslop.tjinformationaggregation.school.model.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.time.LocalDate
import javax.crypto.*
import javax.crypto.spec.*

internal object BackupCipher {
    const val MAX = 16 * 1024 * 1024
    private val header = "JUJI01".toByteArray()

    private fun cipher(password: CharArray, salt: ByteArray, iv: ByteArray, mode: Int): Cipher {
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(header)
            }
        } finally { key.fill(0) }
    }

    fun seal(bytes: ByteArray, password: CharArray): ByteArray {
        require(bytes.size < MAX - 64 && password.size >= 8)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return header + salt + iv + cipher(password, salt, iv, Cipher.ENCRYPT_MODE).doFinal(bytes)
    }

    fun open(bytes: ByteArray, password: CharArray): ByteArray {
        require(bytes.size in 50..MAX && bytes.copyOfRange(0, 6).contentEquals(header))
        return cipher(password, bytes.copyOfRange(6, 22), bytes.copyOfRange(22, 34), Cipher.DECRYPT_MODE)
            .doFinal(bytes, 34, bytes.size - 34)
    }
}

@Serializable
internal data class TermData(val term: Term, val classes: TimetableSnapshot?, val exams: ExamSnapshot?,
    val changes: List<Change>, val edits: List<Todo>, val notes: Map<String,String>, val dots: Boolean)

@Serializable
internal data class Marks(val read: Long? = null, val pinned: Long? = null, val saved: Long? = null,
                          val complete: Boolean = false)

@Serializable
internal data class Backup(val active: String, val terms: List<TermData>, val rules: List<FilterRule>,
    val marks: Map<String, Marks>, val links: List<Pair<String,String>>, val preferences: Map<String, Boolean>,
    val lead: Int, val automatic: Boolean, val keywords: String = "", val priority: Boolean = false) {
    fun validate() {
        require(terms.size in 1..220 && terms.any { it.term.id == active })
        require(terms.distinctBy { it.term.id }.size == terms.size)
        require(lead in 1..120 && rules.size < 5000)
        terms.forEach { data ->
            val t = data.term
            require(t.id.matches(Regex("[a-zA-Z0-9_.-]{1,80}")) && t.totalWeeks in 1..53)
            require(t.firstMondayDate().year in 1990..2110 && t.periods.size in 1..30)
            require(t.periods.all { it.startTime() < it.endTime() })
            require(data.classes?.meetings.orEmpty().all { it.day in 1..7 && it.first in 1..it.last && it.last <= t.periods.size })
            data.exams?.exams?.forEach { it.startsAt(); it.endsAt() }
            require(data.changes.size <= 10000 && data.edits.size <= 20000)
            data.changes.forEach {
                LocalDate.parse(it.date)
                require(LocalDate.parse(it.target).year in 1900..2200)
                it.until?.let(LocalDate::parse)
                it.excluded.forEach(LocalDate::parse)
                require(it.first in 1..it.last && it.last <= t.periods.size && it.intervalDays in 0..366)
                it.startTime?.let(::clockMinute)
                it.endTime?.let(::clockMinute)
            }
            data.edits.forEach {
                it.day?.let(LocalDate::parse)
                it.time?.let(::clockMinute)
                it.end?.let(::clockMinute)
                require(it.leads.orEmpty().all { n -> n in 1..10080 })
            }
            require(data.notes.keys.all { it.startsWith("course:") || it.startsWith("tint:") })
        }
    }
}

private val switches = listOf("enabled", "quiet", "lead1", "lead2", "lead24", ONE_SOURCE_ID, CANVAS_SOURCE_ID)
private const val PENDING = "pending_marks"
private suspend fun Context.sources() = listOfNotNull(
    DEVICE_SOURCE to DEVICE_ACCOUNT,
    onePrefs(this).getString("account", null)?.let { ONE_SOURCE_ID to it },
    CanvasCredentialStore(this).load()?.accountKey?.let { CANVAS_SOURCE_ID to it }
)

private fun assignmentMark(a: AssignmentEntity) = CanvasHtml.sha256("assignment:${a.accountKey}:${a.remoteId}")

// Automatic titles and excerpts must never turn the archive into a chat transcript.
internal fun Todo.portable() = if (local) this else copy(
    title = title.takeIf { edited && (changed == null || "title" in changed) }.orEmpty(),
    changed = changed ?: if (edited) null else emptySet()
)

internal suspend fun Context.snapshot(owner: String): Backup {
    val catalog = TermCatalog(this, owner)
    val dao = SchoolDatabase.get(this).snapshotDao()
    val json = Json { ignoreUnknownKeys = true }
    val terms = catalog.terms().map { t ->
        val safe = t.copy(accountKey = "")
        val prefs = planStore(this, owner, t.id)
        suspend fun payload(kind: ImportKind) = dao.latest(t.sourceId, owner, t.id, kind.storageKey)?.payloadJson
        TermData(safe,
            payload(ImportKind.TIMETABLE)?.let { json.decodeFromString<TimetableSnapshot>(it).copy(term = safe) },
            payload(ImportKind.EXAM)?.let { json.decodeFromString<ExamSnapshot>(it).copy(term = safe) },
            prefs.changes(), prefs.todoEdits().map { it.portable() },
            prefs.all.filterKeys { it.startsWith("course:") || it.startsWith("tint:") }.mapValues { it.value.toString() },
            prefs.getBoolean("dueDots", true))
    }
    val notices = NoticesDatabase.get(this).noticeDao()
    val flags = notices.currentFlags().associateBy { Triple(it.sourceId, it.accountKey, it.remoteId) }
    val marks = pendingMarks().toMutableMap()
    for ((source, key) in sources()) {
        for (n in notices.listNotices(source, key)) {
            val f = flags[n.identity]
            marks[n.taskId()] = Marks(if (n.isRead) n.readAtEpochMs ?: 1L else null, f?.pinnedAt, f?.savedAt)
        }
        if (source == CANVAS_SOURCE_ID) notices.listAssignments(source, key).forEach {
            marks[assignmentMark(it)] = Marks(complete = it.locallyCompleted)
        }
    }
    val prefs = Reminders.settings(this)
    return Backup(catalog.active().id, terms, recognitionRules(this).entries, marks,
        CampusFavorites(this).links.map { it.title to it.url },
        switches.associateWith { prefs.getBoolean(it, it != "enabled" && it != "lead1") } +
            ("events" to coursePrefs(this).getBoolean("enabled", false)),
        coursePrefs(this).getInt("lead", 15), getSharedPreferences("github_updates", 0).getBoolean("automatic", true),
        rulePrefs(this).getString("words", "").orEmpty(), rulePrefs(this).getBoolean("enabled", false))
}

private fun Context.pendingMarks(): Map<String, Marks> =
    Json.decodeFromString(getSharedPreferences(PENDING, 0).getString("rows", null) ?: "{}")

internal suspend fun Context.attachMarks() {
    val prefs = getSharedPreferences(PENDING, 0)
    if (!prefs.contains("rows")) return
    val db = NoticesDatabase.get(this)
    val dao = db.noticeDao()
    val overwrite = prefs.getBoolean("overwrite", false)
    val remaining = pendingMarks().toMutableMap()
    val sources = sources()
    db.withTransaction {
        val flags = dao.currentFlags().associateBy { Triple(it.sourceId, it.accountKey, it.remoteId) }
        for ((source, key) in sources) {
            for (n in dao.listNotices(source, key)) {
                val m = remaining.remove(n.taskId()) ?: continue
                val old = flags[n.identity].takeUnless { overwrite }
                if (overwrite || !n.isRead && m.read != null)
                    dao.setRead(source, key, n.remoteId, m.read != null, m.read)
                if (m.pinned != null || m.saved != null || overwrite && flags.containsKey(n.identity))
                    dao.saveFlags(NoticeFlags(source, key, n.remoteId, old?.pinnedAt ?: m.pinned, old?.savedAt ?: m.saved))
            }
            if (source == CANVAS_SOURCE_ID) for (a in dao.listAssignments(source, key)) {
                val m = remaining.remove(assignmentMark(a)) ?: continue
                if (overwrite || m.complete) dao.setAssignmentCompletion(source, key, a.remoteId, m.complete)
            }
        }
    }
    if (remaining.isEmpty()) prefs.edit().clear().apply()
    else if (remaining.size != pendingMarks().size) prefs.edit().putString("rows", Json.encodeToString(remaining)).apply()
}

internal suspend fun Context.restore(owner: String, data: Backup, replace: Boolean) {
    data.validate()
    val catalog = TermCatalog(this, owner)
    val current = catalog.active()
    val existing = catalog.terms().associateBy { it.id }
    val db = SchoolDatabase.get(this)
    val dao = db.snapshotDao()
    val terms = data.terms.map { d ->
        val t = d.term.copy(accountKey = owner)
        require(t.sourceId == current.sourceId && t.periods == current.periods)
        require(existing[t.id] == null || existing[t.id] == t)
        t
    }
    db.withTransaction {
        for ((d,t) in data.terms.zip(terms)) {
            suspend fun insert(kind: ImportKind, payload: String) {
                val revision = dao.maxRevision(t.sourceId, owner, t.id, kind.storageKey)
                if (revision > 0 && !replace) return
                dao.insert(SnapshotEntity(t.sourceId, owner, t.id, kind.storageKey, revision + 1, payload, System.currentTimeMillis()))
            }
            d.classes?.let { insert(ImportKind.TIMETABLE, Json.encodeToString(it.copy(term = t))) }
            d.exams?.let { insert(ImportKind.EXAM, Json.encodeToString(it.copy(term = t))) }
        }
    }
    for ((d,t) in data.terms.zip(terms)) {
        check(catalog.select(t))
        val plan = planStore(this, owner, t.id)
        val editor = plan.edit()
        if (replace) plan.all.keys.filter { it.startsWith("course:") || it.startsWith("tint:") }.forEach(editor::remove)
        for ((k,v) in d.notes) if (replace || !plan.contains(k)) editor.putString(k,v)
        if (replace || !plan.contains("dueDots")) editor.putBoolean("dueDots", d.dots)
        val changes = if (replace) d.changes else (plan.changes() + d.changes).distinctBy { it.id }
        val todos = if (replace) d.edits else (plan.todoEdits() + d.edits).distinctBy { it.id }
        check(editor.putString("changes", Json.encodeToString(changes)).putString("todo", Json.encodeToString(todos)).commit())
    }
    check(catalog.select(if (replace) terms.first { it.id == data.active } else current))
    saveRules(this, if (replace) data.rules else (data.rules + recognitionRules(this).entries).distinct())
    val words = rulePrefs(this)
    if (replace || !words.contains("words")) words.edit().putString("words", data.keywords)
        .putBoolean("enabled", data.priority).apply()
    val favorites = CampusFavorites(this)
    if (replace) favorites.save(emptyList())
    data.links.forEach { (name,url) ->
        val builtin = favorites.defaults.firstOrNull { it.url == url }
        if (builtin == null) favorites.update(null, name, url)
        else if (builtin !in favorites.links) favorites.toggle(builtin)
    }
    val prefs = Reminders.settings(this)
    val alerts = prefs.edit()
    switches.forEach { k -> if (replace || !prefs.contains(k)) data.preferences[k]?.let { alerts.putBoolean(k, it) } }
    alerts.apply()
    val events = coursePrefs(this)
    if (replace || !events.contains("lead")) events.edit().putInt("lead", data.lead).apply()
    if (replace || !events.contains("enabled")) events.edit().putBoolean("enabled", data.preferences["events"] == true).apply()
    val updates = getSharedPreferences("github_updates", 0)
    if (replace || !updates.contains("automatic")) updates.edit().putBoolean("automatic", data.automatic).apply()
    getSharedPreferences(PENDING, 0).edit().putBoolean("overwrite", replace)
        .putString("rows", Json.encodeToString(if (replace) data.marks else data.marks + pendingMarks())).apply()
    attachMarks()
    Reminders.refresh(this, suppressPast = true)
    AgendaReceiver.refresh(this)
}
