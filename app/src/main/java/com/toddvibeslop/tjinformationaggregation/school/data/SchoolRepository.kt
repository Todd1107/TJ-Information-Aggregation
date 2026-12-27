package com.toddvibeslop.tjinformationaggregation.school.data

import android.content.Context
import com.toddvibeslop.tjinformationaggregation.school.model.Term
import androidx.room.withTransaction
import com.toddvibeslop.tjinformationaggregation.school.TongjiSchoolConfig
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.ImportKind
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

interface SchoolRepository {
    val activeTerm: StateFlow<Term> get() = MutableStateFlow(TongjiSchoolConfig.term(accountKey.value))
    suspend fun selectTerm(term: Term): Boolean = false
    val accountKey: StateFlow<String>
    val timetable: Flow<TimetableSnapshot?>
    val exams: Flow<ExamSnapshot?>
    val canUndoTimetable: Flow<Boolean>
    val canUndoExams: Flow<Boolean>

    suspend fun currentTimetable(): TimetableSnapshot?
    suspend fun currentExams(): ExamSnapshot?
    suspend fun commitTimetable(snapshot: TimetableSnapshot): Boolean
    suspend fun commitExams(snapshot: ExamSnapshot): Boolean
    suspend fun undoTimetable(): Boolean
    suspend fun undoExams(): Boolean
    fun startNewAccount(): String
}

@OptIn(ExperimentalCoroutinesApi::class)
class RoomSchoolRepository(context: Context) : SchoolRepository {
    private val appContext = context.applicationContext
    private val dao = SchoolDatabase.get(appContext).snapshotDao()
    private val database = SchoolDatabase.get(appContext)
    private val prefs = appContext.getSharedPreferences("school_local_session", Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val writeMutex = Mutex()
    private val _accountKey = MutableStateFlow(loadOrCreateAccountKey())

    override val accountKey: StateFlow<String> = _accountKey
    private fun selected(account: String): Term = TermCatalog(appContext, account).active()
    private val _term = MutableStateFlow(selected(_accountKey.value))
    override val activeTerm: StateFlow<Term> = _term

    override suspend fun selectTerm(term: Term): Boolean = writeMutex.withLock {
        if (term.accountKey != _accountKey.value) return false
        val committed = kotlinx.coroutines.withContext(Dispatchers.IO) {
            TermCatalog(appContext, term.accountKey).select(term)
        }
        if (!committed || term.accountKey != _accountKey.value) return false
        _term.value = term
        true
    }

    override val timetable: Flow<TimetableSnapshot?> = _term.flatMapLatest { term ->
        dao.observe(
            TongjiSchoolConfig.SOURCE_ID,
            term.accountKey,
            term.id,
            ImportKind.TIMETABLE.storageKey,
        ).map { rows -> rows.firstOrNull()?.let(::decodeTimetable) }
    }.flowOn(Dispatchers.Default)
    override val exams: Flow<ExamSnapshot?> = _term.flatMapLatest { term ->
        dao.observe(
            TongjiSchoolConfig.SOURCE_ID,
            term.accountKey,
            term.id,
            ImportKind.EXAM.storageKey,
        ).map { rows -> rows.firstOrNull()?.let(::decodeExams) }
    }.flowOn(Dispatchers.Default)
    override val canUndoTimetable: Flow<Boolean> = history(ImportKind.TIMETABLE)
    override val canUndoExams: Flow<Boolean> = history(ImportKind.EXAM)

    private fun history(kind: ImportKind): Flow<Boolean> = _term.flatMapLatest { term ->
        dao.observe(
            TongjiSchoolConfig.SOURCE_ID,
            term.accountKey,
            term.id,
            kind.storageKey,
        ).map { it.size > 1 }
    }

    override suspend fun currentTimetable(): TimetableSnapshot? = writeMutex.withLock {
        dao.latest(
            TongjiSchoolConfig.SOURCE_ID,
            _accountKey.value,
            _term.value.id,
            ImportKind.TIMETABLE.storageKey,
        )?.let(::decodeTimetable)
    }

    override suspend fun currentExams(): ExamSnapshot? = writeMutex.withLock {
        dao.latest(
            TongjiSchoolConfig.SOURCE_ID,
            _accountKey.value,
            _term.value.id,
            ImportKind.EXAM.storageKey,
        )?.let(::decodeExams)
    }

    override suspend fun commitTimetable(snapshot: TimetableSnapshot): Boolean =
        commit(snapshot.term, ImportKind.TIMETABLE, json.encodeToString(snapshot))

    override suspend fun commitExams(snapshot: ExamSnapshot): Boolean =
        commit(snapshot.term, ImportKind.EXAM, json.encodeToString(snapshot))

    override suspend fun undoTimetable(): Boolean = undo(ImportKind.TIMETABLE)

    override suspend fun undoExams(): Boolean = undo(ImportKind.EXAM)

    override fun startNewAccount(): String {
        val key = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_ACCOUNT, key).apply()
        _term.value = selected(key)
        _accountKey.value = key
        return key
    }

    private suspend fun commit(term: Term, kind: ImportKind, payload: String): Boolean = writeMutex.withLock {
        if (term != _term.value) return false
        val account = _accountKey.value
        database.withTransaction {
            val revision = dao.maxRevision(
                TongjiSchoolConfig.SOURCE_ID,
                account,
                _term.value.id,
                kind.storageKey,
            ) + 1L
            dao.insert(
                SnapshotEntity(
                    sourceId = TongjiSchoolConfig.SOURCE_ID,
                    accountKey = account,
                    termId = _term.value.id,
                    kind = kind.storageKey,
                    revision = revision,
                    payloadJson = payload,
                    savedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
        true
    }

    private suspend fun undo(kind: ImportKind): Boolean = writeMutex.withLock {
        val account = _accountKey.value
        database.withTransaction {
            val latest = dao.latest(
                TongjiSchoolConfig.SOURCE_ID,
                account,
                _term.value.id,
                kind.storageKey,
            ) ?: return@withTransaction false
            if (latest.revision <= 1L) return@withTransaction false
            dao.deleteRevision(
                TongjiSchoolConfig.SOURCE_ID,
                account,
                _term.value.id,
                kind.storageKey,
                latest.revision,
            ) == 1
        }
    }

    private fun decodeTimetable(entity: SnapshotEntity): TimetableSnapshot? =
        runCatching { json.decodeFromString<TimetableSnapshot>(entity.payloadJson) }.getOrNull()

    private fun decodeExams(entity: SnapshotEntity): ExamSnapshot? =
        runCatching { json.decodeFromString<ExamSnapshot>(entity.payloadJson) }.getOrNull()

    private fun loadOrCreateAccountKey(): String {
        prefs.getString(KEY_ACCOUNT, null)?.takeIf { it.isNotBlank() }?.let { return it }
        return UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_ACCOUNT, it).apply()
        }
    }

    private companion object {
        const val KEY_ACCOUNT = "account_key"
    }
}
