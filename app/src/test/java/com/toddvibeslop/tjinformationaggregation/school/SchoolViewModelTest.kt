package com.toddvibeslop.tjinformationaggregation.school

import com.toddvibeslop.tjinformationaggregation.school.data.SchoolRepository
import com.toddvibeslop.tjinformationaggregation.school.importer.SchoolPayloadParser
import com.toddvibeslop.tjinformationaggregation.school.model.ExamSnapshot
import com.toddvibeslop.tjinformationaggregation.school.model.ImportKind
import com.toddvibeslop.tjinformationaggregation.school.model.TimetableSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SchoolViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private class FakeRepository(
        initialTimetable: TimetableSnapshot? = null,
        initialExams: ExamSnapshot? = null,
    ) : SchoolRepository {
        override val accountKey = MutableStateFlow("test-account")
        override val timetable: MutableStateFlow<TimetableSnapshot?> = MutableStateFlow(initialTimetable)
        override val exams: MutableStateFlow<ExamSnapshot?> = MutableStateFlow(initialExams)
        override val canUndoTimetable: MutableStateFlow<Boolean> = MutableStateFlow(false)
        override val canUndoExams: MutableStateFlow<Boolean> = MutableStateFlow(false)
        var timetableCommits = 0
        var examCommits = 0
        var undoTimetableCalls = 0

        override suspend fun currentTimetable(): TimetableSnapshot? = timetable.value
        override suspend fun currentExams(): ExamSnapshot? = exams.value
        override suspend fun commitTimetable(snapshot: TimetableSnapshot): Boolean {
            timetable.value = snapshot
            canUndoTimetable.value = true
            timetableCommits += 1
            return true
        }
        override suspend fun commitExams(snapshot: ExamSnapshot): Boolean {
            exams.value = snapshot
            canUndoExams.value = true
            examCommits += 1
            return true
        }
        override suspend fun undoTimetable(): Boolean {
            undoTimetableCalls += 1
            val couldUndo = canUndoTimetable.value
            canUndoTimetable.value = false
            return couldUndo
        }
        override suspend fun undoExams(): Boolean = false
        override fun startNewAccount(): String = "new-account"
    }

    private fun snapshot(codes: List<String>): TimetableSnapshot {
        val draft = SchoolPayloadParser.parseTimetable(
            SchoolTestFixtures.timetableJson(courseCodes = codes),
        ).value!!
        return TimetableSnapshot(SchoolTestFixtures.term, draft.courses, draft.meetings, 1L)
    }

    @Test fun scheduleStaysLoadingUntilBothLocalQueriesReturn() = runTest(mainDispatcher.dispatcher) {
        val savedTimetable = snapshot(listOf("123456789"))
        val courseQuery = MutableSharedFlow<TimetableSnapshot?>(replay = 1)
        val examQuery = MutableSharedFlow<ExamSnapshot?>(replay = 1)
        val repo = object : SchoolRepository by FakeRepository() {
            override val timetable = courseQuery
            override val exams = examQuery
        }
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        courseQuery.emit(savedTimetable)
        advanceUntilIdle()
        assertNull(vm.scheduleSnapshots.value)

        examQuery.emit(null)
        advanceUntilIdle()
        assertEquals(ScheduleSnapshots(savedTimetable, null), vm.scheduleSnapshots.value)
    }

    @Test fun firstTimetableImportAutoCommitsAndDuplicateClickIsIgnored() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.TIMETABLE)
        assertNotNull(token)
        assertNull(vm.beginExtraction(ImportKind.TIMETABLE))
        vm.provideExtraction(token!!, ImportKind.TIMETABLE, SchoolTestFixtures.timetableJson())
        advanceUntilIdle()
        assertEquals(1, repo.timetableCommits)
        assertEquals(2, repo.timetable.value!!.courses.size)
        assertEquals(3, repo.timetable.value!!.meetings.size)
        assertTrue(vm.importState.value is ImportState.Completed)
    }

    @Test fun invalidPayloadFailsWithoutWriting() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.provideExtraction(token, ImportKind.TIMETABLE, "{\"schema\":1}")
        advanceUntilIdle()
        assertEquals(0, repo.timetableCommits)
        assertNull(repo.timetable.value)
        assertTrue(vm.importState.value is ImportState.Failed)
    }

    @Test fun cancelledExtractionDiscardsLateCallback() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.cancelExtraction(token)
        vm.provideExtraction(token, ImportKind.TIMETABLE, SchoolTestFixtures.timetableJson())
        advanceUntilIdle()
        assertEquals(ImportState.Idle, vm.importState.value)
        assertEquals(0, repo.timetableCommits)
        assertNull(repo.timetable.value)
    }

    @Test fun examImportKeepsOnlyRowsWithStructuredDate() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.EXAM)!!
        vm.provideExtraction(token, ImportKind.EXAM, SchoolTestFixtures.examJson())
        advanceUntilIdle()
        assertEquals(1, repo.examCommits)
        assertEquals(2, repo.exams.value!!.exams.size)
        assertEquals("期末考试", repo.exams.value!!.examType)
        assertTrue(vm.importState.value is ImportState.Completed)
    }

    @Test fun removalRequiresPreviewAndCancelLeavesOldTimetable() = runTest(mainDispatcher.dispatcher) {
        val old = snapshot(listOf(SchoolTestFixtures.FIRST, SchoolTestFixtures.SECOND))
        val repo = FakeRepository(initialTimetable = old)
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.provideExtraction(
            token,
            ImportKind.TIMETABLE,
            SchoolTestFixtures.timetableJson(courseCodes = listOf(SchoolTestFixtures.FIRST)),
        )
        advanceUntilIdle()
        assertTrue(vm.importState.value is ImportState.Preview)
        assertEquals(0, repo.timetableCommits)
        vm.cancelPreview()
        assertEquals(ImportState.Idle, vm.importState.value)
        assertEquals(old, repo.timetable.value)
        assertEquals(0, repo.timetableCommits)
    }

    @Test fun confirmingPreviewCommitsTheNewSnapshot() = runTest(mainDispatcher.dispatcher) {
        val old = snapshot(listOf(SchoolTestFixtures.FIRST, SchoolTestFixtures.SECOND))
        val repo = FakeRepository(initialTimetable = old)
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        val token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.provideExtraction(
            token,
            ImportKind.TIMETABLE,
            SchoolTestFixtures.timetableJson(courseCodes = listOf(SchoolTestFixtures.FIRST)),
        )
        advanceUntilIdle()
        assertTrue(vm.importState.value is ImportState.Preview)
        vm.confirmPreview()
        advanceUntilIdle()
        assertEquals(1, repo.timetableCommits)
        assertEquals(listOf(SchoolTestFixtures.FIRST), repo.timetable.value!!.courses.map { it.code })
        assertTrue(vm.importState.value is ImportState.Completed)
    }

    @Test fun onlyAdditionAutoCommitsAndUnchangedDataDoesNotWrite() = runTest(mainDispatcher.dispatcher) {
        val one = snapshot(listOf(SchoolTestFixtures.FIRST))
        val repo = FakeRepository(initialTimetable = one)
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        var token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.provideExtraction(token, ImportKind.TIMETABLE, SchoolTestFixtures.timetableJson())
        advanceUntilIdle()
        assertEquals(1, repo.timetableCommits)
        assertEquals(2, repo.timetable.value!!.courses.size)
        vm.dismissResult()

        token = vm.beginExtraction(ImportKind.TIMETABLE)!!
        vm.provideExtraction(token, ImportKind.TIMETABLE, SchoolTestFixtures.timetableJson())
        advanceUntilIdle()
        assertEquals(1, repo.timetableCommits)
        val state = vm.importState.value as ImportState.Completed
        assertTrue(state.message.contains("没有变化"))
    }

    @Test fun undoCallsRepositoryAndReportsResult() = runTest(mainDispatcher.dispatcher) {
        val repo = FakeRepository()
        repo.canUndoTimetable.value = true
        val vm = SchoolViewModel(repo, mainDispatcher.dispatcher)
        vm.undo(ImportKind.TIMETABLE)
        advanceUntilIdle()
        assertEquals(1, repo.undoTimetableCalls)
        assertTrue(vm.importState.value is ImportState.Completed)
    }
}
