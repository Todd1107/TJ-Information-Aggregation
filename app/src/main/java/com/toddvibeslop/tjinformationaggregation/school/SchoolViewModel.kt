package com.toddvibeslop.tjinformationaggregation.school

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.toddvibeslop.tjinformationaggregation.school.data.RoomSchoolRepository
import com.toddvibeslop.tjinformationaggregation.school.data.SchoolRepository
import com.toddvibeslop.tjinformationaggregation.school.importer.ImportComparison
import com.toddvibeslop.tjinformationaggregation.school.importer.SchoolPayloadParser
import com.toddvibeslop.tjinformationaggregation.school.model.ExamComparison
import com.toddvibeslop.tjinformationaggregation.school.model.ExamDraft
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.ImportKind
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableComparison
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableDraft
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PendingImport {
    val kind: ImportKind

    data class Timetable(
        val snapshot: TimetableSnapshot,
        val comparison: TimetableComparison,
    ) : PendingImport {
        override val kind: ImportKind = ImportKind.TIMETABLE
    }

    data class Exam(
        val snapshot: ExamSnapshot,
        val comparison: ExamComparison,
    ) : PendingImport {
        override val kind: ImportKind = ImportKind.EXAM
    }
}

sealed interface ImportState {
    data object Idle : ImportState
    data class Reading(val kind: ImportKind) : ImportState
    data class Preview(val pending: PendingImport) : ImportState
    data class Submitting(val kind: ImportKind) : ImportState
    data class Completed(val kind: ImportKind, val message: String) : ImportState
    data class Failed(val kind: ImportKind?, val message: String) : ImportState
}

data class ScheduleSnapshots(val timetable: TimetableSnapshot?, val exams: ExamSnapshot?)

class SchoolViewModel(
    private val repository: SchoolRepository,
    private val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    val activeTerm = repository.activeTerm
    suspend fun selectTerm(term: com.toddvibeslop.tjinformationaggregation.school.model.Term): Boolean {
        dismissResult()
        return importState.value == ImportState.Idle && repository.selectTerm(term)
    }
    val scheduleSnapshots: StateFlow<ScheduleSnapshots?> = combine(repository.timetable, repository.exams, ::ScheduleSnapshots)
        .flowOn(parseDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val timetable: StateFlow<TimetableSnapshot?> = scheduleSnapshots.map { it?.timetable }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val exams: StateFlow<ExamSnapshot?> = scheduleSnapshots.map { it?.exams }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val canUndoTimetable: StateFlow<Boolean> = repository.canUndoTimetable.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), false,
    )
    val canUndoExams: StateFlow<Boolean> = repository.canUndoExams.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), false,
    )

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    private var nextRequestId = 0L
    private var activeRequestId: Long? = null
    private var activeKind: ImportKind? = null
    private var pending: PendingImport? = null

    fun beginExtraction(kind: ImportKind): Long? {
        if (_importState.value !is ImportState.Idle &&
            _importState.value !is ImportState.Completed &&
            _importState.value !is ImportState.Failed
        ) return null
        if (activeRequestId != null) return null
        val id = ++nextRequestId
        activeRequestId = id
        activeKind = kind
        _importState.value = ImportState.Reading(kind)
        return id
    }

    fun cancelExtraction(requestId: Long? = null) {
        if (requestId != null && requestId != activeRequestId) return
        if (_importState.value is ImportState.Reading) {
            activeRequestId = null
            activeKind = null
            _importState.value = ImportState.Idle
        }
    }

    fun provideExtraction(requestId: Long, kind: ImportKind, raw: String) {
        if (requestId != activeRequestId || kind != activeKind) return
        viewModelScope.launch {
            val term = repository.activeTerm.value
            try {
                when (kind) {
                    ImportKind.TIMETABLE -> {
                        val parsed = withContext(parseDispatcher) {
                            SchoolPayloadParser.parseTimetable(raw, term)
                        }
                        if (requestId != activeRequestId) return@launch
                        activeRequestId = null
                        activeKind = null
                        if (parsed.hasErrors) {
                            failParsing(kind, parsed.errors.firstOrNull()?.message)
                        } else {
                            finishTimetableParsing(parsed.value ?: TimetableDraft(emptyList(), emptyList()), term)
                        }
                    }
                    ImportKind.EXAM -> {
                        val parsed = withContext(parseDispatcher) {
                            SchoolPayloadParser.parseExams(raw, term)
                        }
                        if (requestId != activeRequestId) return@launch
                        activeRequestId = null
                        activeKind = null
                        if (parsed.hasErrors) {
                            failParsing(kind, parsed.errors.firstOrNull()?.message)
                        } else {
                            finishExamParsing(parsed.value ?: ExamDraft(emptyList()), term)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                activeRequestId = null
                activeKind = null
                _importState.value = ImportState.Failed(kind, "导入失败，已保留原数据。")
            }
        }
    }

    private fun failParsing(kind: ImportKind, message: String?) {
        _importState.value = ImportState.Failed(
            kind,
            message?.let { "$it。已保留原数据。" } ?: "导入失败，已保留原数据。",
        )
    }

    private suspend fun finishTimetableParsing(draft: TimetableDraft, term: com.toddvibeslop.tjinformationaggregation.school.model.Term) {
        if (draft.meetings.isEmpty()) {
            _importState.value = ImportState.Failed(
                ImportKind.TIMETABLE,
                "没有可导入的课程安排，已保留原课表。",
            )
            return
        }
        val snapshot = TimetableSnapshot(
            term = term,
            courses = draft.courses.sortedBy { it.code },
            meetings = draft.meetings.sortedWith(
                compareBy<com.toddvibeslop.tjinformationaggregation.school.model.Meeting> { it.day }
                    .thenBy { it.first }
                    .thenBy { it.courseCode },
            ),
            importedAtEpochMs = System.currentTimeMillis(),
        )
        val comparison = ImportComparison.compareTimetable(repository.currentTimetable(), snapshot)
        if (comparison.unchanged) {
            _importState.value = ImportState.Completed(ImportKind.TIMETABLE, "课表没有变化。")
        } else if (!comparison.requiresConfirmation) {
            commitNow(PendingImport.Timetable(snapshot, comparison))
        } else {
            pending = PendingImport.Timetable(snapshot, comparison)
            _importState.value = ImportState.Preview(pending!!)
        }
    }

    private suspend fun finishExamParsing(draft: ExamDraft, term: com.toddvibeslop.tjinformationaggregation.school.model.Term) {
        if (draft.exams.isEmpty()) {
            _importState.value = ImportState.Completed(
                ImportKind.EXAM,
                "没有“考试时间”列带日期的考试，未改动原数据。",
            )
            return
        }
        val snapshot = ExamSnapshot(
            term = term,
            exams = draft.exams.sortedWith(compareBy({ it.startAt }, { it.courseCode }, { it.location })),
            importedAtEpochMs = System.currentTimeMillis(),
            examType = draft.examType,
        )
        val comparison = ImportComparison.compareExams(repository.currentExams(), snapshot)
        if (comparison.unchanged) {
            _importState.value = ImportState.Completed(ImportKind.EXAM, "考试信息没有变化。")
        } else if (!comparison.requiresConfirmation) {
            commitNow(PendingImport.Exam(snapshot, comparison))
        } else {
            pending = PendingImport.Exam(snapshot, comparison)
            _importState.value = ImportState.Preview(pending!!)
        }
    }

    fun confirmPreview() {
        val current = (_importState.value as? ImportState.Preview)?.pending ?: return
        pending = null
        _importState.value = ImportState.Submitting(current.kind)
        viewModelScope.launch {
            commitNow(current)
        }
    }

    fun cancelPreview() {
        if (_importState.value !is ImportState.Preview) return
        pending = null
        _importState.value = ImportState.Idle
    }

    private suspend fun commitNow(item: PendingImport) {
        val result = runCatching {
            when (item) {
                is PendingImport.Timetable -> repository.commitTimetable(item.snapshot)
                is PendingImport.Exam -> repository.commitExams(item.snapshot)
            }
        }.getOrElse { false }
        if (!result) {
            _importState.value = ImportState.Failed(item.kind, "写入失败，已保留原数据。")
            return
        }
        val message = when (item) {
            is PendingImport.Timetable ->
                "已导入 ${item.snapshot.courses.size} 门课程、${item.snapshot.meetings.size} 条安排。"
            is PendingImport.Exam ->
                "已导入 ${item.snapshot.exams.size} 场有日期的考试。"
        }
        _importState.value = ImportState.Completed(item.kind, message)
    }

    fun undo(kind: ImportKind) {
        if (_importState.value !is ImportState.Idle &&
            _importState.value !is ImportState.Completed &&
            _importState.value !is ImportState.Failed
        ) return
        _importState.value = ImportState.Submitting(kind)
        viewModelScope.launch {
            val success = runCatching {
                if (kind == ImportKind.TIMETABLE) repository.undoTimetable() else repository.undoExams()
            }.getOrElse { false }
            _importState.value = if (success) {
                ImportState.Completed(kind, "已撤销上次导入，恢复上一版。")
            } else {
                ImportState.Failed(kind, "没有可撤销的上一版，原数据未改变。")
            }
        }
    }

    fun dismissResult() {
        if (_importState.value is ImportState.Completed || _importState.value is ImportState.Failed) {
            _importState.value = ImportState.Idle
        }
    }

    /**
     * Starts a fresh opaque local partition. Old snapshots remain on disk but are no longer shown.
     * The caller must also clear the dedicated WebView session before opening the login page.
     */
    fun startNewAccount(): Boolean {
        if (_importState.value !is ImportState.Idle &&
            _importState.value !is ImportState.Completed &&
            _importState.value !is ImportState.Failed
        ) return false
        activeRequestId = null
        activeKind = null
        pending = null
        _importState.value = ImportState.Idle
        repository.startNewAccount()
        return true
    }

    class Factory(private val repository: SchoolRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(SchoolViewModel::class.java)) {
                "Unknown ViewModel: ${modelClass.name}"
            }
            return SchoolViewModel(repository) as T
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            Factory(RoomSchoolRepository(context.applicationContext))
    }
}
