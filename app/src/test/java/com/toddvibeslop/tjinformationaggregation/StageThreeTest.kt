package com.toddvibeslop.tjinformationaggregation

import com.toddvibeslop.tjinformationaggregation.notices.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class StageThreeTest {
    @Test fun seriesScopesAndMove() {
        val plan = calendarScheduleDisplay(LocalDate.of(2026,10,12))
        val start = plan.firstMonday
        val pivot = start.plusWeeks(2)
        val source = Change(ChangeKind.Personal, start.toString(), intervalDays = 7,
            until = start.plusWeeks(4).toString())
        val draft = source.copy(pivot = pivot.toString(), draggedTo = pivot.plusDays(1).toString())
        assertEquals(4, plan.datesOf(source.keepBefore(pivot.toString(), 0)!!).size)
        assertEquals(2, plan.datesOf(source.keepBefore(pivot.toString(), 1)!!).size)
        assertEquals(listOf(pivot.plusDays(1)), plan.datesOf(draft.scoped(0)))
        assertEquals(pivot.plusDays(1).toString(), draft.scoped(1).target)
        assertEquals(start.plusDays(1).toString(), draft.scoped(2).target)
        assertNull(draft.scoped(1).pivot)
    }

    @Test fun subjectsUseExactCodeThenMostSpecificNameAndNoAmbiguousFallback() {
        fun subject(code: String, title: String) = ScheduleEntry(code, title, "", "", 1, 1, 2, setOf(1), "", "0", courseCode = code)
        val list = listOf(subject("5001","实验"), subject("5002","物理实验"))
        val rules = RecognitionRules(listOf(FilterRule(FilterType.Alias, "物实", course = "物理实验")))
        assertEquals("5002", subjectMatch(list, rules, "物实一班"))
        assertEquals("5002", subjectMatch(list, rules, "物理实验讲义"))
        assertEquals("5001", subjectMatch(list, rules, "5001 物理实验"))
        assertNull(subjectMatch(list + subject("5003", "物理实验"), rules, "物理实验讲义"))
    }

    @Test fun encryptedEnvelopeRejectsChangesAndWrongPasswords() {
        val key = "test-password".toCharArray()
        val data = "test data".toByteArray()
        val encrypted = BackupCipher.seal(data, key)
        assertArrayEquals(data, BackupCipher.open(encrypted, key))
        assertFalse(encrypted.contentEquals(BackupCipher.seal(data, key)))
        assertTrue(runCatching { BackupCipher.open(encrypted, "incorrect".toCharArray()) }.isFailure)
        encrypted[35] = (encrypted[35].toInt() xor 1).toByte()
        assertTrue(runCatching { BackupCipher.open(encrypted, key) }.isFailure)
    }

    @Test fun automaticExcerptsAreNotPortable() {
        val original = Todo("notice", title = "synthetic snippet", done = true)
        assertEquals("", original.portable().title)
        assertEquals("", original.copy(edited = true, changed = setOf("day")).portable().title)
        assertEquals("custom", original.copy(title = "custom").savedOver(original).portable().title)
    }
}
